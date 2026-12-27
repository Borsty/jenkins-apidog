package io.jenkins.plugins.apidog;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.MissingNode;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * The parts of the CLI's JSON report that its JUnit report lacks: request names, connection errors and totals.
 * The file also contains the access token and all variables, so it must never be kept.
 */
class JsonReport {
    private static final ObjectMapper JSON = new ObjectMapper();

    private final RunStatistics statistics;
    private final ApidogLinks links;
    private final Map<String, String> requestNames = new HashMap<>();
    private final Map<String, List<String>> requestErrors = new HashMap<>();

    private JsonReport(JsonNode root) {
        statistics = RunStatistics.of(root.path("result"));
        links = ApidogLinks.of(root.path("collection"));
        collectNames(root.path("collection").path("item"));
        root.path("run").path("failures").forEach(this::collectError);
    }

    static JsonReport parse(String json) throws IOException {
        return new JsonReport(JSON.readTree(json));
    }

    static JsonReport empty() {
        return new JsonReport(MissingNode.getInstance());
    }

    RunStatistics getStatistics() {
        return statistics;
    }

    ApidogLinks getLinks() {
        return links;
    }

    String getRequestName(String requestId) {
        return requestNames.getOrDefault(requestId, "");
    }

    /** Errors without an assertion, such as a refused connection. */
    List<String> getRequestErrors(String requestId) {
        return requestErrors.getOrDefault(requestId, List.of());
    }

    private void collectNames(JsonNode items) {
        for (JsonNode item : items) {
            requestNames.put(item.path("id").asText(), item.path("name").asText());
            collectNames(item.path("item"));
        }
    }

    private void collectError(JsonNode failure) {
        if (!failure.path("at").asText().startsWith("assertion")) {
            requestErrors
                    .computeIfAbsent(failure.path("source").path("id").asText(), id -> new ArrayList<>())
                    .add(failure.path("error").path("message").asText());
        }
    }
}
