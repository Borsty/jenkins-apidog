package io.jenkins.plugins.apidog;

import hudson.AbortException;
import hudson.FilePath;
import hudson.Launcher;
import hudson.model.Result;
import hudson.model.Run;
import hudson.model.TaskListener;
import hudson.tasks.junit.JUnitResultArchiver;
import hudson.tasks.junit.pipeline.JUnitResultsStepExecution;
import hudson.tasks.test.PipelineTestDetails;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import jenkins.util.BuildListenerAdapter;
import org.jenkinsci.plugins.workflow.actions.WarningAction;
import org.jenkinsci.plugins.workflow.graph.FlowNode;
import org.jenkinsci.plugins.workflow.steps.StepContext;

/** Turns the report files of the CLI into the result of the step. */
class RunResult {
    private static final String RESULTS_FILE = "jenkins-junit.xml";

    private final ApidogStep step;
    private final StepContext context;
    private final FilePath reports;

    RunResult(ApidogStep step, StepContext context, FilePath reports) {
        this.step = step;
        this.context = context;
        this.reports = reports;
    }

    /**
     * Adds everything to the build.
     *
     * @return what the pipeline gets as the return value of the step
     * @throws AbortException if tests failed or the CLI wrote no report
     */
    Map<String, Object> publish(int exitCode, CliFindings findings, List<String> secrets) throws Exception {
        FilePath junit = reports.child(ApidogCommand.REPORT_NAME + ".xml");
        if (!junit.exists()) {
            throw new AbortException("The Apidog CLI ended with exit code " + exitCode + " and without a report");
        }
        JsonReport json = readJson(reports.child(ApidogCommand.REPORT_NAME + ".json"));
        String xml = Secrets.mask(junit.readToString(), secrets);
        List<TestRequest> requests = ReportParser.parse(xml, json, findings.getRequestLog());
        ApidogReport report = new ApidogReport(ReportParser.parseName(xml), requests, json.getStatistics());
        report.setTestUrl(json.getLinks().toTestsOf(step).orElse(null));
        report.setReportUrl(findings.getReportUrl());
        publish(requests, report);
        context.get(TaskListener.class).getLogger().println("[Apidog] " + report);
        applyResult(report, FailurePolicy.parse(step.getOnFailure()));
        return toMap(report);
    }

    private static JsonReport readJson(FilePath file) throws IOException, InterruptedException {
        return file.exists() ? JsonReport.parse(file.readToString()) : JsonReport.empty();
    }

    private void publish(List<TestRequest> requests, ApidogReport report) throws Exception {
        Run<?, ?> run = context.get(Run.class);
        ApidogAction.add(run, report);
        if (step.isHtmlReport()) {
            archiveHtml();
        }
        if (requests.isEmpty()) {
            throw new AbortException("The Apidog run contained no requests");
        }
        reports.child(RESULTS_FILE).write(JUnitReportWriter.write(requests), StandardCharsets.UTF_8.name());
        JUnitResultArchiver.parseAndSummarize(
                new JUnitResultArchiver(RESULTS_FILE),
                pipelineDetails(context.get(FlowNode.class)),
                run,
                reports,
                context.get(Launcher.class),
                context.get(TaskListener.class));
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

    private void archiveHtml() throws Exception {
        String source = ApidogCommand.REPORT_NAME + ".html";
        if (reports.child(source).exists()) {
            String target = "apidog/report-" + context.get(FlowNode.class).getId() + ".html";
            context.get(Run.class)
                    .getArtifactManager()
                    .archive(
                            reports,
                            context.get(Launcher.class),
                            BuildListenerAdapter.wrap(context.get(TaskListener.class)),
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
        context.get(TaskListener.class).getLogger().println("[Apidog] " + message);
        context.get(Run.class).setResult(Result.UNSTABLE);
        context.get(FlowNode.class).addOrReplaceAction(new WarningAction(Result.UNSTABLE).withMessage(message));
    }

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
