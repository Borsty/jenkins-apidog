package io.jenkins.plugins.apidog;

import com.fasterxml.jackson.databind.JsonNode;
import org.kohsuke.accmod.Restricted;
import org.kohsuke.accmod.restrictions.NoExternalUse;

/** Totals the Apidog CLI counted itself. */
@Restricted(NoExternalUse.class)
public class RunStatistics {
    private int requests;
    private int failedRequests;
    private int failedAssertions;
    private int iterations;
    private long averageResponseMillis;

    static RunStatistics of(JsonNode result) {
        JsonNode stats = result.path("stats");
        RunStatistics statistics = new RunStatistics();
        statistics.requests = stats.path("requests").path("total").asInt();
        statistics.failedRequests = stats.path("requests").path("failed").asInt();
        statistics.failedAssertions = stats.path("assertions").path("failed").asInt();
        statistics.iterations = stats.path("iterations").path("total").asInt();
        statistics.averageResponseMillis =
                Math.round(result.path("timings").path("responseAverage").asDouble());
        return statistics;
    }

    public int getRequests() {
        return requests;
    }

    public int getFailedRequests() {
        return failedRequests;
    }

    public int getIterations() {
        return iterations;
    }

    public long getAverageResponseMillis() {
        return averageResponseMillis;
    }

    boolean hasFailures() {
        return failedRequests > 0 || failedAssertions > 0;
    }
}
