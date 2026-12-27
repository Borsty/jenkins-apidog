package io.jenkins.plugins.apidog;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeFalse;

import com.cloudbees.plugins.credentials.CredentialsScope;
import com.cloudbees.plugins.credentials.SystemCredentialsProvider;
import hudson.FilePath;
import hudson.Functions;
import hudson.model.Result;
import hudson.tasks.junit.TestResultAction;
import hudson.util.Secret;
import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import org.jenkinsci.plugins.plaincredentials.impl.StringCredentialsImpl;
import org.jenkinsci.plugins.workflow.cps.CpsFlowDefinition;
import org.jenkinsci.plugins.workflow.job.WorkflowJob;
import org.jenkinsci.plugins.workflow.job.WorkflowRun;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.jvnet.hudson.test.JenkinsRule;
import org.jvnet.hudson.test.junit.jupiter.WithJenkins;

/** Runs a fake {@code npx} that prints its arguments and writes recorded reports. */
@WithJenkins
class ApidogStepTest {
    private static final String PASSED_XML =
            "<testsuites name=\"Smoke\"><testsuite id=\"1\" name=\"Health\"><testcase name=\"up\" classname=\"Smoke\"/></testsuite></testsuites>";

    @TempDir
    Path bin;

    private JenkinsRule j;

    @BeforeEach
    void setUp(JenkinsRule rule) throws Exception {
        assumeFalse(Functions.isWindows(), "the fake CLI is a shell script");
        j = rule;
        addSecret("apidog", "token-123\n");
        addSecret("key", "key-456");
        ApidogConfiguration.get().setCredentialsId("apidog");
    }

    private static void addSecret(String id, String secret) throws Exception {
        SystemCredentialsProvider.getInstance()
                .getCredentials()
                .add(new StringCredentialsImpl(CredentialsScope.GLOBAL, id, "", Secret.fromString(secret)));
        SystemCredentialsProvider.getInstance().save();
    }

    private void fakeCli(String xml, String json, int exitCode) throws Exception {
        Files.writeString(bin.resolve("report.xml"), xml);
        Files.writeString(bin.resolve("report.json"), json);
        File npx = bin.resolve("npx").toFile();
        new FilePath(npx).write("""
                #!/bin/sh
                echo "ARGS $*"
                echo "npm log files: $npm_config_logs_max"
                echo "Report: https://app.apidog.com/link/project/1/api-test/test-report/77"
                while [ $# -gt 0 ]; do [ "$1" = --out-dir ] && dir=$2; shift; done
                cp "%1$s/report.xml" "%1$s/report.json" "$dir"
                echo "$dir" > "%1$s/dir"
                exit %2$d
                """.formatted(bin, exitCode), "UTF-8");
        assertTrue(npx.setExecutable(true));
    }

    private WorkflowRun run(Result expected, String step) throws Exception {
        WorkflowJob job = j.createProject(WorkflowJob.class);
        job.setDefinition(new CpsFlowDefinition(
                "node { stage('API') { withEnv(['PATH+FAKE=" + bin + "']) {\n" + step + "\n} } }", true));
        return j.buildAndAssertStatus(expected, job);
    }

    @Test
    void passedRunReturnsCounts() throws Exception {
        fakeCli(PASSED_XML, "{}", 0);
        WorkflowRun b = run(Result.SUCCESS, """
                def r = apidogRun suite: '7', environment: '8', envVars: [baseUrl: "http://app:${8000 + 80}"], secretVars: [apiKey: 'key']
                echo "passed=${r.passed} ${r.passCount}/${r.totalCount} ${r.reportUrl}"
                """);
        j.assertLogContains("passed=true 1/1 https://app.apidog.com/link/project/1/api-test/test-report/77", b);
        j.assertLogContains(
                "ARGS -y apidog-cli@2 run --test-suite 7 --access-token **** --environment 8 --env-var baseUrl=http://app:8080 --env-var apiKey=****",
                b);
        j.assertLogContains("npm log files: 0", b);
        j.assertLogNotContains("token-123", b);
        j.assertLogNotContains("key-456", b);
    }

    @Test
    void failedRunPublishesResultsAndFails() throws Exception {
        fakeCli(ReportParserTest.resource("report.xml"), ReportParserTest.resource("report.json"), 1);
        WorkflowRun b = run(Result.FAILURE, "apidogRun scenario: '5'");
        TestResultAction tests = b.getAction(TestResultAction.class);
        assertEquals(8, tests.getTotalCount());
        assertEquals(4, tests.getFailCount());
        assertEquals(
                "Shop smoke.Missing",
                tests.getFailedTests().get(0).getClassName().replace("Down", "Missing"));
        j.assertLogContains("ERROR: Apidog tests failed: Shop smoke: 4 of 8 checks passed", b);
        String page = j.createWebClient().getPage(b, "apidog").getWebResponse().getContentAsString();
        assertTrue(page.contains("connect ECONNREFUSED 127.0.0.1:9"), page);
    }

    @Test
    void reportFilesAreDeletedBecauseTheyContainTheToken() throws Exception {
        fakeCli(PASSED_XML, "{}", 0);
        run(Result.SUCCESS, "apidogRun scenario: '5'");
        assertFalse(new File(Files.readString(bin.resolve("dir")).strip()).exists());
    }

    @Test
    void secretsAreInNoScriptFile() throws Exception {
        fakeCli(PASSED_XML, "{}", 0);
        String cli = Files.readString(bin.resolve("npx"));
        Files.writeString(
                bin.resolve("npx"),
                cli.replace(
                        "exit 0",
                        "echo \"leaks: $(grep -rlE --exclude=jenkins-log.txt 'token-123|key-456' \"$PWD@tmp\" | wc -l)\"\nexit 0"));
        j.assertLogContains("leaks: 0", run(Result.SUCCESS, "apidogRun scenario: '5', secretVars: [apiKey: 'key']"));
    }

    @Test
    void valuesCannotInjectCommands() throws Exception {
        fakeCli(PASSED_XML, "{}", 0);
        WorkflowRun b = run(Result.SUCCESS, "apidogRun scenario: '5', envVars: [a: '\\'; echo \"$HOME\" `id`']");
        j.assertLogContains("--env-var a='; echo \"$HOME\" `id` --color", b);
    }

    @Test
    void abortStopsTheCli() throws Exception {
        Files.writeString(bin.resolve("npx"), "#!/bin/sh\necho started\nexec sleep 98765\n");
        assertTrue(bin.resolve("npx").toFile().setExecutable(true));
        WorkflowJob job = j.createProject(WorkflowJob.class);
        job.setDefinition(
                new CpsFlowDefinition("node { withEnv(['PATH+FAKE=" + bin + "']) { apidogRun scenario: '5' } }", true));
        WorkflowRun b = job.scheduleBuild2(0).waitForStart();
        j.waitForMessage("started", b);
        b.getExecutor().interrupt();
        j.assertBuildStatus(Result.ABORTED, j.waitForCompletion(b));
        assertFalse(ProcessHandle.allProcesses()
                .anyMatch(p -> p.info().commandLine().orElse("").contains("sleep 98765")));
    }

    @Test
    void unstableGoesOn() throws Exception {
        fakeCli(ReportParserTest.resource("report.xml"), ReportParserTest.resource("report.json"), 1);
        WorkflowRun b = run(Result.UNSTABLE, "apidogRun scenario: '5', onFailure: 'unstable'\necho 'still here'");
        j.assertLogContains("still here", b);
    }

    @Test
    void cliErrorFailsEvenIfFailuresAreIgnored() throws Exception {
        Files.writeString(bin.resolve("npx"), "#!/bin/sh\necho 'Error: Invalid access token.'\nexit 1\n");
        assertTrue(bin.resolve("npx").toFile().setExecutable(true));
        WorkflowRun b = run(Result.FAILURE, "apidogRun scenario: '5', onFailure: 'ignore'");
        j.assertLogContains("Invalid access token", b);
        j.assertLogContains("exit code 1 and without a report", b);
    }

    @Test
    void stepViewsShowTheMainArgument() {
        assertEquals(
                "suite 7", new ApidogStep.DescriptorImpl().argumentsToString(Map.of("suite", "7", "environment", "8")));
    }

    @Test
    void exactlyOneTargetIsNeeded() throws Exception {
        j.assertLogContains("Pass exactly one of", run(Result.FAILURE, "apidogRun scenario: '5', suite: '6'"));
        j.assertLogContains("Pass exactly one of", run(Result.FAILURE, "apidogRun()"));
    }

    @Test
    void europeanAccountInTheStepWinsOverTheDefault() throws Exception {
        fakeCli(PASSED_XML, "{}", 0);
        ApidogConfiguration.get().setApiBaseUrl("https://apidog.example.com");
        WorkflowRun b = run(Result.SUCCESS, "apidogRun scenario: '5', apiBaseUrl: 'https://api.eu.apidog.com'");
        j.assertLogContains("--api-base-url https://api.eu.apidog.com", b);
        j.assertLogNotContains("apidog.example.com", b);
    }

    @Test
    void configurationRoundTrip() throws Exception {
        ApidogConfiguration.get().setApiBaseUrl("https://api.eu.apidog.com");
        j.configRoundtrip();
        assertEquals("apidog", ApidogConfiguration.get().getCredentialsId());
        assertEquals("https://api.eu.apidog.com", ApidogConfiguration.get().getApiBaseUrl());
    }
}
