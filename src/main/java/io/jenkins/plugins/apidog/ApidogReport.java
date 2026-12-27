package io.jenkins.plugins.apidog;

import java.util.ArrayList;
import java.util.List;
import org.kohsuke.accmod.Restricted;
import org.kohsuke.accmod.restrictions.NoExternalUse;

/** The result of one {@code apidogRun}. */
@Restricted(NoExternalUse.class)
public class ApidogReport {
    private final String name;
    private final RunStatistics statistics;
    private String testUrl;
    private String reportUrl;
    private final int total;
    private final ArrayList<TestRequest> failedRequests;
    private final int failed;

    ApidogReport(String name, List<TestRequest> requests, RunStatistics statistics) {
        this.name = name;
        this.statistics = statistics;
        total = requests.stream().mapToInt(r -> r.getChecks().size()).sum();
        failed = requests.stream().mapToInt(r -> r.getFailedChecks().size()).sum();
        failedRequests = new ArrayList<>(
                requests.stream().filter(r -> !r.getFailedChecks().isEmpty()).toList());
    }

    public String getName() {
        return name;
    }

    public RunStatistics getStatistics() {
        return statistics;
    }

    /** The scenario or suite in Apidog, {@code null} if unknown. */
    public String getTestUrl() {
        return testUrl;
    }

    void setTestUrl(String testUrl) {
        this.testUrl = testUrl;
    }

    /** The uploaded report in Apidog, {@code null} without upload. */
    public String getReportUrl() {
        return reportUrl;
    }

    void setReportUrl(String reportUrl) {
        this.reportUrl = reportUrl;
    }

    public int getTotal() {
        return total;
    }

    public int getFailed() {
        return failed;
    }

    public int getPassed() {
        return total - failed;
    }

    public List<TestRequest> getFailedRequests() {
        return failedRequests;
    }

    /** Also believes the totals of the CLI, in case it counts something this plugin does not know. */
    public boolean isPassed() {
        return failed == 0 && !statistics.hasFailures();
    }

    public String getIcon() {
        return isPassed() ? "symbol-status-blue" : "symbol-status-red";
    }

    @Override
    public String toString() {
        return name + ": " + getPassed() + " of " + total + " checks passed, " + statistics.getRequests()
                + " request(s)";
    }
}
