package io.jenkins.plugins.apidog;

import hudson.AbortException;
import hudson.EnvVars;
import hudson.FilePath;
import hudson.Launcher;
import hudson.model.Result;
import hudson.model.Run;
import hudson.model.TaskListener;
import hudson.slaves.WorkspaceList;
import hudson.tasks.junit.JUnitResultArchiver;
import hudson.tasks.junit.pipeline.JUnitResultsStepExecution;
import hudson.tasks.test.PipelineTestDetails;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import jenkins.util.BuildListenerAdapter;
import org.jenkinsci.plugins.workflow.actions.WarningAction;
import org.jenkinsci.plugins.workflow.graph.FlowNode;
import org.jenkinsci.plugins.workflow.steps.StepContext;
import org.jenkinsci.plugins.workflow.steps.SynchronousNonBlockingStepExecution;

/** Runs the CLI on the agent, publishes its results and removes its report files. */
class ApidogExecution extends SynchronousNonBlockingStepExecution<Map<String, Object>> {
    private static final long serialVersionUID = 1L;
    private static final String NPM_CACHE = "npm_config_cache";
    private static final String NPM_LOG_FILES = "npm_config_logs_max";
    private static final String NPM_LOG_LEVEL = "npm_config_loglevel";
    private static final String RESULTS_FILE = "jenkins-junit.xml";

    private final ApidogStep step;

    ApidogExecution(ApidogStep step, StepContext context) {
        super(context);
        this.step = step;
    }

    @Override
    protected Map<String, Object> run() throws Exception {
        FailurePolicy policy = FailurePolicy.parse(step.getOnFailure());
        FilePath workspace = getContext().get(FilePath.class);
        workspace.mkdirs(); // does not exist yet if nothing was checked out
        FilePath temp = WorkspaceList.tempDir(workspace);
        if (temp == null) {
            throw new AbortException("No temporary directory next to the workspace " + workspace);
        }
        FilePath reports = temp.child("apidog-" + UUID.randomUUID());
        reports.mkdirs();
        try {
            ApidogReport report = runTests(reports, temp);
            applyResult(report, policy);
            return toMap(report);
        } finally {
            reports.deleteRecursive(); // the JSON report contains the access token
        }
    }

    private ApidogReport runTests(FilePath reports, FilePath temp) throws Exception {
        ApidogCommand command = new ApidogCommand(step, getContext().get(Run.class), reports.getRemote());
        TaskListener listener = getContext().get(TaskListener.class);
        listener.getLogger().println("[Apidog] " + command);
        CliOutput output = new CliOutput(listener.getLogger(), command.getSecrets());
        int exitCode = launch(command, output, temp);
        output.forceEol();

        FilePath junit = reports.child(ApidogCommand.REPORT_NAME + ".xml");
        if (!junit.exists()) {
            throw new AbortException("The Apidog CLI ended with exit code " + exitCode + " and without a report");
        }
        JsonReport json = readJson(reports.child(ApidogCommand.REPORT_NAME + ".json"));
        String xml = Secrets.mask(junit.readToString(), command.getSecrets());
        List<TestRequest> requests = ReportParser.parse(xml, json, output.getRequestLog());
        ApidogReport report = new ApidogReport(ReportParser.parseName(xml), requests, json.getStatistics());
        report.setTestUrl(json.getLinks().toTestsOf(step).orElse(null));
        report.setReportUrl(output.getReportUrl());
        publish(reports, requests, report);
        listener.getLogger().println("[Apidog] " + report);
        return report;
    }

    private int launch(ApidogCommand command, CliOutput output, FilePath temp) throws Exception {
        EnvVars environment = new EnvVars(getContext().get(EnvVars.class));
        // in a container the user often has no home directory npm could write to
        environment.putIfAbsent(NPM_CACHE, temp.child("apidog-npm-cache").getRemote());
        environment.putIfAbsent(NPM_LOG_LEVEL, "error");
        environment.put(NPM_LOG_FILES, "0"); // npm would write the command line with the token to a file
        Launcher launcher = getContext().get(Launcher.class);
        return launcher.launch()
                .cmds(command.inShell(launcher.isUnix()))
                .envs(environment)
                .pwd(getContext().get(FilePath.class))
                .stdout(output)
                .quiet(true)
                .join();
    }

    private static JsonReport readJson(FilePath file) throws IOException, InterruptedException {
        return file.exists() ? JsonReport.parse(file.readToString()) : JsonReport.empty();
    }

    private void publish(FilePath reports, List<TestRequest> requests, ApidogReport report) throws Exception {
        Run<?, ?> run = getContext().get(Run.class);
        ApidogAction.add(run, report);
        if (step.isHtmlReport()) {
            archiveHtml(reports);
        }
        if (requests.isEmpty()) {
            throw new AbortException("The Apidog run contained no requests");
        }
        reports.child(RESULTS_FILE).write(JUnitReportWriter.write(requests), StandardCharsets.UTF_8.name());
        JUnitResultArchiver.parseAndSummarize(
                new JUnitResultArchiver(RESULTS_FILE),
                pipelineDetails(getContext().get(FlowNode.class)),
                run,
                reports,
                getContext().get(Launcher.class),
                getContext().get(TaskListener.class));
    }

    /** Lets Jenkins show the results at the stage and branch they belong to. */
    private static PipelineTestDetails pipelineDetails(FlowNode node) {
        List<FlowNode> enclosing = JUnitResultsStepExecution.getEnclosingStagesAndParallels(node);
        PipelineTestDetails details = new PipelineTestDetails();
        details.setNodeId(node.getId());
        details.setEnclosingBlocks(JUnitResultsStepExecution.getEnclosingBlockIds(enclosing));
        details.setEnclosingBlockNames(JUnitResultsStepExecution.getEnclosingBlockNames(enclosing));
        return details;
    }

    private void archiveHtml(FilePath reports) throws Exception {
        String source = ApidogCommand.REPORT_NAME + ".html";
        if (reports.child(source).exists()) {
            String target = "apidog/report-" + getContext().get(FlowNode.class).getId() + ".html";
            getContext()
                    .get(Run.class)
                    .getArtifactManager()
                    .archive(
                            reports,
                            getContext().get(Launcher.class),
                            BuildListenerAdapter.wrap(getContext().get(TaskListener.class)),
                            Map.of(target, source));
        }
    }

    private void applyResult(ApidogReport report, FailurePolicy policy) throws Exception {
        if (report.isPassed() || policy == FailurePolicy.IGNORE) {
            return;
        }
        String message = "Apidog tests failed: " + report;
        if (policy == FailurePolicy.FAILURE) {
            throw new AbortException(message);
        }
        getContext().get(TaskListener.class).getLogger().println("[Apidog] " + message);
        getContext().get(Run.class).setResult(Result.UNSTABLE);
        getContext().get(FlowNode.class).addOrReplaceAction(new WarningAction(Result.UNSTABLE).withMessage(message));
    }

    /** What the pipeline gets as the return value of the step. */
    private static Map<String, Object> toMap(ApidogReport report) {
        Map<String, Object> result = new HashMap<>();
        result.put("passed", report.isPassed());
        result.put("totalCount", report.getTotal());
        result.put("passCount", report.getPassed());
        result.put("failCount", report.getFailed());
        result.put("requests", report.getStatistics().getRequests());
        result.put("testUrl", report.getTestUrl());
        result.put("reportUrl", report.getReportUrl());
        return result;
    }
}
