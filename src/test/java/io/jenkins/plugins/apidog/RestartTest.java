package io.jenkins.plugins.apidog;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeFalse;

import com.cloudbees.plugins.credentials.CredentialsScope;
import com.cloudbees.plugins.credentials.SystemCredentialsProvider;
import hudson.Functions;
import hudson.tasks.junit.TestResultAction;
import hudson.util.Secret;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.stream.Collectors;
import org.jenkinsci.plugins.plaincredentials.impl.StringCredentialsImpl;
import org.jenkinsci.plugins.workflow.cps.CpsFlowDefinition;
import org.jenkinsci.plugins.workflow.job.WorkflowJob;
import org.jenkinsci.plugins.workflow.job.WorkflowRun;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.junit.jupiter.api.io.TempDir;
import org.jvnet.hudson.test.junit.jupiter.JenkinsSessionExtension;

class RestartTest {
    @RegisterExtension
    private final JenkinsSessionExtension sessions = new JenkinsSessionExtension();

    @TempDir
    private Path bin;

    /** The names of the requests come from the output before the restart. */
    @Test
    void testsGoOnWhileJenkinsRestarts() throws Throwable {
        assumeFalse(Functions.isWindows(), "the fake CLI is a shell script");
        Files.writeString(bin.resolve("suite.log"), ReportParserTest.resource("suite.log"));
        Files.writeString(bin.resolve("report.xml"), ReportParserTest.resource("suite.xml"));
        Files.writeString(bin.resolve("npx"), """
                #!/bin/sh
                echo "token $6"
                cat "%1$s/suite.log"
                echo first part
                while [ ! -f "%1$s/go" ]; do sleep 0.2; done
                while [ $# -gt 0 ]; do [ "$1" = --out-dir ] && dir=$2; shift; done
                cp "%1$s/report.xml" "$dir"
                echo second part
                """.formatted(bin));
        assertTrue(bin.resolve("npx").toFile().setExecutable(true));

        sessions.then(j -> {
            SystemCredentialsProvider.getInstance()
                    .getCredentials()
                    .add(new StringCredentialsImpl(
                            CredentialsScope.GLOBAL, "apidog", "", Secret.fromString("token-123")));
            SystemCredentialsProvider.getInstance().save();
            ApidogConfiguration.get().setCredentialsId("apidog");
            WorkflowJob job = j.createProject(WorkflowJob.class, "p");
            job.setDefinition(new CpsFlowDefinition(
                    "node { withEnv(['PATH+FAKE=" + bin
                            + "']) { echo \"total=${apidogRun(suite: '7', onFailure: 'ignore').totalCount}\" } }",
                    true));
            j.waitForMessage("first part", job.scheduleBuild2(0).waitForStart());
        });
        Files.writeString(bin.resolve("go"), "");
        sessions.then(j -> {
            WorkflowRun build =
                    j.jenkins.getItemByFullName("p", WorkflowJob.class).getBuildByNumber(1);
            j.assertBuildStatusSuccess(j.waitForCompletion(build));
            j.assertLogContains("following the tests again", build);
            j.assertLogContains("second part", build);
            j.assertLogContains("token ****", build);
            j.assertLogNotContains("token-123", build);
            assertEquals(1, build.getLog().split("first part", -1).length - 1, "no output twice");
            String classes = build.getAction(TestResultAction.class).getResult().getSuites().stream()
                    .flatMap(suite -> suite.getCases().stream())
                    .map(test -> test.getClassName() + " " + test.getDisplayName())
                    .collect(Collectors.joining("\n"));
            assertFalse(classes.contains("Request 1"), classes);
            assertTrue(classes.contains("Payment service down"), classes);
        });
    }
}
