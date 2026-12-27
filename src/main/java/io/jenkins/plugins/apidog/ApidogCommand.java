package io.jenkins.plugins.apidog;

import com.cloudbees.plugins.credentials.CredentialsProvider;
import hudson.AbortException;
import hudson.model.Run;
import hudson.util.ArgumentListBuilder;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import org.jenkinsci.plugins.plaincredentials.StringCredentials;

/** The command line of {@code apidog run} for a step. */
class ApidogCommand {
    static final String REPORT_NAME = "report";

    private final ApidogStep step;
    private final Run<?, ?> run;
    private final List<String> secrets = new ArrayList<>();
    private final ArgumentListBuilder arguments = new ArgumentListBuilder();

    ApidogCommand(ApidogStep step, Run<?, ?> run, String reportDirectory) throws AbortException {
        this.step = step;
        this.run = run;
        addExecutable();
        addTarget();
        addVariables();
        addRunOptions();
        addReporters(reportDirectory);
        arguments.add(step.getExtraArgs());
    }

    /** Values that must not show up anywhere. */
    List<String> getSecrets() {
        return secrets;
    }

    /** With secrets replaced. */
    @Override
    public String toString() {
        return arguments.toString();
    }

    /**
     * Wrapped in a shell: only that finds the command in the PATH of the pipeline, for example one from
     * {@code tools { nodejs … }}.
     */
    ArgumentListBuilder inShell(boolean unix) {
        ArgumentListBuilder shell = unix
                ? new ArgumentListBuilder("sh", "-c", "exec \"$0\" \"$@\"")
                : new ArgumentListBuilder("cmd.exe", "/C");
        List<String> values = arguments.toList();
        boolean[] masks = arguments.toMaskArray();
        for (int i = 0; i < values.size(); i++) {
            shell.add(values.get(i), masks[i]);
        }
        return shell;
    }

    private void addExecutable() {
        if (step.getExecutable() == null) {
            arguments.add("npx", "-y", "apidog-cli@" + ApidogConfiguration.get().getCliVersion());
        } else {
            arguments.add(step.getExecutable());
        }
        arguments.add("run");
    }

    private void addTarget() throws AbortException {
        Map<String, String> targets = new LinkedHashMap<>();
        targets.put("--test-scenario", step.getScenario());
        targets.put("--test-scenario-folder", step.getFolder());
        targets.put("--test-suite", step.getSuite());
        targets.put("--test-case", step.getTestCase());
        targets.values().removeIf(Objects::isNull);
        boolean offline = step.getCollection() != null;
        if (targets.size() + (offline ? 1 : 0) != 1) {
            throw new AbortException("Pass exactly one of scenario, folder, suite, testCase or collection");
        }
        if (offline) {
            arguments.add(step.getCollection());
            return;
        }
        addOptions(targets);
        addAccount();
    }

    private void addAccount() throws AbortException {
        ApidogConfiguration defaults = ApidogConfiguration.get();
        String credentialsId = step.getCredentialsId() == null ? defaults.getCredentialsId() : step.getCredentialsId();
        if (credentialsId == null) {
            throw new AbortException("No Apidog access token: pass credentialsId or set it in Manage Jenkins » System");
        }
        arguments.add("--access-token").addMasked(readSecret(credentialsId));
        addOption("--api-base-url", step.getApiBaseUrl() == null ? defaults.getApiBaseUrl() : step.getApiBaseUrl());
        addOption("--project", step.getProject());
        addOption("--branch", step.getBranch());
    }

    private void addVariables() throws AbortException {
        addOption("--environment", step.getEnvironment());
        step.getEnvVars().forEach((name, value) -> arguments.add("--env-var", name + "=" + value));
        step.getGlobalVars().forEach((name, value) -> arguments.add("--global-var", name + "=" + value));
        for (Map.Entry<String, String> variable : step.getSecretVars().entrySet()) {
            arguments.add("--env-var").addMasked(variable.getKey() + "=" + readSecret(variable.getValue()));
        }
    }

    private void addRunOptions() {
        addOption("--iteration-data", step.getIterationData());
        if (step.getIterations() > 0) {
            arguments.add("--iteration-count", String.valueOf(step.getIterations()));
        }
        if (step.isUploadReport()) {
            arguments.add("--upload-report");
        }
        arguments.add("--color", "off", "--lang", "en");
    }

    private void addReporters(String reportDirectory) {
        arguments.add("--reporters", "cli,junit,json" + (step.isHtmlReport() ? ",html" : ""));
        arguments.add("--out-dir", reportDirectory, "--out-file", REPORT_NAME);
    }

    private void addOptions(Map<String, String> options) {
        options.forEach(this::addOption);
    }

    private void addOption(String name, String value) {
        if (value != null) {
            arguments.add(name, value);
        }
    }

    private String readSecret(String credentialsId) throws AbortException {
        StringCredentials credentials =
                CredentialsProvider.findCredentialById(credentialsId, StringCredentials.class, run, List.of());
        if (credentials == null) {
            throw new AbortException("No secret text credentials \"" + credentialsId + "\" available to this job");
        }
        CredentialsProvider.track(run, credentials);
        String secret = credentials.getSecret().getPlainText().strip(); // a pasted token often ends in a newline
        secrets.add(secret);
        return secret;
    }
}
