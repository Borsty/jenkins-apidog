package io.jenkins.plugins.apidog;

import hudson.EnvVars;
import hudson.Extension;
import hudson.FilePath;
import hudson.Launcher;
import hudson.Util;
import hudson.model.Run;
import hudson.model.TaskListener;
import hudson.util.ListBoxModel;
import java.io.Serializable;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import org.jenkinsci.plugins.workflow.graph.FlowNode;
import org.jenkinsci.plugins.workflow.steps.Step;
import org.jenkinsci.plugins.workflow.steps.StepContext;
import org.jenkinsci.plugins.workflow.steps.StepDescriptor;
import org.jenkinsci.plugins.workflow.steps.StepExecution;
import org.kohsuke.stapler.DataBoundConstructor;
import org.kohsuke.stapler.DataBoundSetter;

/** {@code apidogRun}: runs Apidog tests with the Apidog CLI and publishes the results. */
public class ApidogStep extends Step implements Serializable {
    private static final long serialVersionUID = 1L;
    private static final List<String> TARGETS = List.of("scenario", "folder", "suite", "testCase", "collection");

    private String scenario;
    private String folder;
    private String suite;
    private String testCase;
    private String collection;
    private String project;
    private String branch;
    private String environment;
    private LinkedHashMap<String, String> envVars = new LinkedHashMap<>();
    private LinkedHashMap<String, String> globalVars = new LinkedHashMap<>();
    private LinkedHashMap<String, String> secretVars = new LinkedHashMap<>();
    private String iterationData;
    private int iterations;
    private boolean uploadReport;
    private boolean htmlReport;
    private String onFailure = FailurePolicy.FAILURE.lowerCaseName();
    private String credentialsId;
    private String apiBaseUrl;
    private String executable;
    private ArrayList<String> extraArgs = new ArrayList<>();

    @DataBoundConstructor
    public ApidogStep() {}

    public String getScenario() {
        return scenario;
    }

    @DataBoundSetter
    public void setScenario(String scenario) {
        this.scenario = Util.fixEmptyAndTrim(scenario);
    }

    public String getFolder() {
        return folder;
    }

    @DataBoundSetter
    public void setFolder(String folder) {
        this.folder = Util.fixEmptyAndTrim(folder);
    }

    public String getSuite() {
        return suite;
    }

    @DataBoundSetter
    public void setSuite(String suite) {
        this.suite = Util.fixEmptyAndTrim(suite);
    }

    public String getTestCase() {
        return testCase;
    }

    @DataBoundSetter
    public void setTestCase(String testCase) {
        this.testCase = Util.fixEmptyAndTrim(testCase);
    }

    public String getCollection() {
        return collection;
    }

    /** An exported {@code *.apidog-cli.json} in the workspace; runs without an Apidog account. */
    @DataBoundSetter
    public void setCollection(String collection) {
        this.collection = Util.fixEmptyAndTrim(collection);
    }

    public String getProject() {
        return project;
    }

    @DataBoundSetter
    public void setProject(String project) {
        this.project = Util.fixEmptyAndTrim(project);
    }

    public String getBranch() {
        return branch;
    }

    @DataBoundSetter
    public void setBranch(String branch) {
        this.branch = Util.fixEmptyAndTrim(branch);
    }

    public String getEnvironment() {
        return environment;
    }

    @DataBoundSetter
    public void setEnvironment(String environment) {
        this.environment = Util.fixEmptyAndTrim(environment);
    }

    public Map<String, String> getEnvVars() {
        return envVars;
    }

    @DataBoundSetter
    public void setEnvVars(Map<String, ?> envVars) {
        this.envVars = toStrings(envVars);
    }

    public Map<String, String> getGlobalVars() {
        return globalVars;
    }

    @DataBoundSetter
    public void setGlobalVars(Map<String, ?> globalVars) {
        this.globalVars = toStrings(globalVars);
    }

    public Map<String, String> getSecretVars() {
        return secretVars;
    }

    /** Apidog environment variable to the ID of secret text credentials. */
    @DataBoundSetter
    public void setSecretVars(Map<String, ?> secretVars) {
        this.secretVars = toStrings(secretVars);
    }

    public String getIterationData() {
        return iterationData;
    }

    @DataBoundSetter
    public void setIterationData(String iterationData) {
        this.iterationData = Util.fixEmptyAndTrim(iterationData);
    }

    public int getIterations() {
        return iterations;
    }

    @DataBoundSetter
    public void setIterations(int iterations) {
        this.iterations = iterations;
    }

    public boolean isUploadReport() {
        return uploadReport;
    }

    @DataBoundSetter
    public void setUploadReport(boolean uploadReport) {
        this.uploadReport = uploadReport;
    }

    public boolean isHtmlReport() {
        return htmlReport;
    }

    @DataBoundSetter
    public void setHtmlReport(boolean htmlReport) {
        this.htmlReport = htmlReport;
    }

    public String getOnFailure() {
        return onFailure;
    }

    @DataBoundSetter
    public void setOnFailure(String onFailure) {
        this.onFailure = onFailure;
    }

    public String getCredentialsId() {
        return credentialsId;
    }

    @DataBoundSetter
    public void setCredentialsId(String credentialsId) {
        this.credentialsId = Util.fixEmptyAndTrim(credentialsId);
    }

    public String getApiBaseUrl() {
        return apiBaseUrl;
    }

    @DataBoundSetter
    public void setApiBaseUrl(String apiBaseUrl) {
        this.apiBaseUrl = Util.fixEmptyAndTrim(apiBaseUrl);
    }

    public String getExecutable() {
        return executable;
    }

    /** An installed CLI instead of {@code npx apidog-cli}. */
    @DataBoundSetter
    public void setExecutable(String executable) {
        this.executable = Util.fixEmptyAndTrim(executable);
    }

    public List<String> getExtraArgs() {
        return extraArgs;
    }

    @DataBoundSetter
    public void setExtraArgs(List<String> extraArgs) {
        this.extraArgs = extraArgs == null ? new ArrayList<>() : new ArrayList<>(extraArgs);
    }

    /** Groovy strings and numbers as plain serializable strings. */
    private static LinkedHashMap<String, String> toStrings(Map<String, ?> values) {
        LinkedHashMap<String, String> strings = new LinkedHashMap<>();
        if (values != null) {
            values.forEach((name, value) -> strings.put(name, String.valueOf((Object) value)));
        }
        return strings;
    }

    @Override
    public StepExecution start(StepContext context) {
        return new ApidogExecution(this, context);
    }

    @Extension
    public static class DescriptorImpl extends StepDescriptor {
        @Override
        public String getFunctionName() {
            return "apidogRun";
        }

        @Override
        public String getDisplayName() {
            return "Apidog: run API tests";
        }

        /** Shown next to the step name, for example in the Pipeline Graph View. */
        @Override
        public String argumentsToString(Map<String, Object> arguments) {
            return TARGETS.stream()
                    .filter(target -> arguments.get(target) != null)
                    .map(target -> target + " " + arguments.get(target))
                    .collect(Collectors.joining(", "));
        }

        @Override
        public Set<? extends Class<?>> getRequiredContext() {
            return Set.of(Run.class, FilePath.class, Launcher.class, TaskListener.class, EnvVars.class, FlowNode.class);
        }

        /** Constant values: nothing to protect. */
        @SuppressWarnings({"lgtm[jenkins/csrf]", "lgtm[jenkins/no-permission-check]"})
        public ListBoxModel doFillOnFailureItems() {
            ListBoxModel items = new ListBoxModel();
            for (FailurePolicy policy : FailurePolicy.values()) {
                items.add(policy.lowerCaseName());
            }
            return items;
        }
    }
}
