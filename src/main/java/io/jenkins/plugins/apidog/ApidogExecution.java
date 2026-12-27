package io.jenkins.plugins.apidog;

import hudson.AbortException;
import hudson.EnvVars;
import hudson.FilePath;
import hudson.Launcher;
import hudson.init.Terminator;
import hudson.model.Run;
import hudson.model.TaskListener;
import hudson.slaves.WorkspaceList;
import hudson.util.DaemonThreadFactory;
import hudson.util.NamingThreadFactory;
import java.io.IOException;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.logging.Level;
import java.util.logging.Logger;
import org.jenkinsci.plugins.durabletask.Controller;
import org.jenkinsci.plugins.workflow.steps.StepContext;
import org.jenkinsci.plugins.workflow.steps.StepExecution;
import org.kohsuke.accmod.Restricted;
import org.kohsuke.accmod.restrictions.NoExternalUse;

/**
 * Starts the CLI detached from Jenkins and follows it, also across a restart of Jenkins or the agent connection.
 * Public because Jenkins calls the terminator by reflection.
 */
@Restricted(NoExternalUse.class)
public class ApidogExecution extends StepExecution {
    private static final long serialVersionUID = 1L;
    private static final Logger LOGGER = Logger.getLogger(ApidogExecution.class.getName());
    private static final Set<ApidogExecution> ACTIVE = ConcurrentHashMap.newKeySet();
    private static final ExecutorService POOL = Executors.newCachedThreadPool(
            new NamingThreadFactory(new DaemonThreadFactory(), ApidogExecution.class.getName()));

    private static final long MIN_PAUSE_MILLIS = 250;
    private static final long MAX_PAUSE_MILLIS = 2000;
    private static final long MAX_OUTAGE_MILLIS = TimeUnit.MINUTES.toMillis(30);
    private static final long MAX_STOP_MILLIS = TimeUnit.SECONDS.toMillis(15);
    private static final String NPM_CACHE = "npm_config_cache";
    private static final String NPM_LOG_FILES = "npm_config_logs_max";
    private static final String NPM_LOG_LEVEL = "npm_config_loglevel";

    private final ApidogStep step;
    private final CliFindings findings = new CliFindings();
    private String directory;
    private Controller process;
    private transient volatile boolean stopped;
    private transient volatile Future<?> worker;
    private transient CliOutput output;

    ApidogExecution(ApidogStep step, StepContext context) {
        super(context);
        this.step = step;
    }

    @Override
    public boolean start() {
        startWorker();
        return false;
    }

    @Override
    public void onResume() {
        startWorker();
    }

    @Override
    public void stop(Throwable cause) {
        stopWorker();
        POOL.submit(() -> {
            try {
                killCli();
            } catch (Exception e) {
                LOGGER.log(Level.WARNING, "Cannot stop the Apidog CLI", e);
            } finally {
                getContext().onFailure(cause);
            }
        });
    }

    /** The tests go on; the step follows it again after the next start. */
    @Terminator
    public static void stopAllWorkers() {
        ACTIVE.forEach(ApidogExecution::stopWorker);
    }

    private void startWorker() {
        ACTIVE.add(this);
        worker = POOL.submit(this::work);
    }

    private void stopWorker() {
        stopped = true;
        worker.cancel(true);
        ACTIVE.remove(this);
    }

    private void work() {
        try {
            Object result = runStep();
            if (!stopped) {
                getContext().onSuccess(result);
            }
        } catch (Exception e) {
            if (stopped) {
                LOGGER.log(Level.FINE, "After the step was stopped", e);
            } else {
                getContext().onFailure(e);
            }
        } finally {
            ACTIVE.remove(this);
        }
    }

    private Object runStep() throws Exception {
        FailurePolicy.parse(step.getOnFailure()); // fail before the tests run
        if (directory == null) {
            directory = createDirectory().getRemote();
        }
        try {
            ApidogCommand command = new ApidogCommand(step, getContext().get(Run.class), directory);
            List<String> secrets = command.getCommandLine().getSecrets();
            output = new CliOutput(getContext().get(TaskListener.class).getLogger(), secrets, findings);
            if (process == null) {
                launch(command.getCommandLine());
            } else {
                log("Jenkins restarted, following the tests again");
            }
            int exitCode = awaitExit();
            output.forceEol();
            return new RunResult(step, getContext(), reports()).publish(exitCode, findings, secrets);
        } finally {
            if (!stopped) {
                cleanUp();
            }
        }
    }

    private FilePath createDirectory() throws IOException, InterruptedException {
        FilePath workspace = getContext().get(FilePath.class);
        workspace.mkdirs(); // does not exist yet if nothing was checked out
        FilePath temp = WorkspaceList.tempDir(workspace);
        if (temp == null) {
            throw new AbortException("No temporary directory next to the workspace " + workspace);
        }
        FilePath created = temp.child("apidog-" + UUID.randomUUID());
        created.mkdirs();
        created.chmod(0700); // the JSON report contains the access token
        return created;
    }

    private void launch(CommandLine command) throws Exception {
        EnvVars environment = new EnvVars(getContext().get(EnvVars.class));
        // in a container the user often has no home directory npm could write to
        FilePath workspace = getContext().get(FilePath.class);
        environment.putIfAbsent(
                NPM_CACHE, workspace.child(directory + "/../apidog-npm-cache").getRemote());
        environment.putIfAbsent(NPM_LOG_LEVEL, "error");
        environment.put(NPM_LOG_FILES, "0"); // npm would write the command line with the token to a file
        command.exportSecrets(environment);
        log(command.toString());
        Launcher launcher = getContext().get(Launcher.class);
        process = command.toTask(launcher.isUnix())
                .launch(environment, workspace, launcher, getContext().get(TaskListener.class));
        getContext().saveState();
    }

    private int awaitExit() throws Exception {
        long pause = MIN_PAUSE_MILLIS;
        long lastAnswer = System.currentTimeMillis();
        while (true) {
            try {
                Integer exitCode = poll();
                lastAnswer = System.currentTimeMillis();
                if (exitCode != null) {
                    return exitCode;
                }
            } catch (IOException e) {
                if (System.currentTimeMillis() - lastAnswer > MAX_OUTAGE_MILLIS) {
                    throw e;
                }
                LOGGER.log(Level.FINE, "The agent does not answer, trying again", e);
            }
            Thread.sleep(pause);
            pause = Math.min(pause * 5 / 4, MAX_PAUSE_MILLIS);
        }
    }

    /** Copies new output to the log. Returns the exit code once the CLI is done. */
    private Integer poll() throws IOException, InterruptedException {
        FilePath workspace = getContext().get(FilePath.class);
        if (workspace == null) {
            throw new IOException("The agent is not connected");
        }
        // The exit code first: what the CLI wrote before it is then in the log for sure
        Integer exitCode = process.exitStatus(
                workspace, getContext().get(Launcher.class), getContext().get(TaskListener.class));
        if (process.writeLog(workspace, output)) {
            getContext().saveState(); // remembers how much of the output is in the log
        }
        return exitCode;
    }

    private void killCli() throws Exception {
        FilePath workspace = getContext().get(FilePath.class);
        if (process == null || workspace == null) {
            return;
        }
        try {
            process.stop(workspace, getContext().get(Launcher.class));
            long deadline = System.currentTimeMillis() + MAX_STOP_MILLIS;
            while (poll() == null && System.currentTimeMillis() < deadline) {
                Thread.sleep(MIN_PAUSE_MILLIS);
            }
            output.forceEol();
        } finally {
            cleanUp(); // the JSON report contains the access token
        }
    }

    private FilePath reports() throws IOException, InterruptedException {
        return getContext().get(FilePath.class).child(directory);
    }

    /** A failure here must not hide the result of the build. */
    private void cleanUp() {
        try {
            FilePath workspace = getContext().get(FilePath.class);
            if (workspace == null) {
                LOGGER.log(Level.WARNING, "The agent is gone, cannot delete {0}", directory);
                return;
            }
            if (process != null) {
                process.cleanup(workspace);
            }
            if (directory != null) {
                workspace.child(directory).deleteRecursive();
            }
        } catch (IOException e) {
            LOGGER.log(Level.WARNING, "Cannot delete " + directory, e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    private void log(String line) throws IOException, InterruptedException {
        getContext().get(TaskListener.class).getLogger().println("[Apidog] " + line);
    }
}
