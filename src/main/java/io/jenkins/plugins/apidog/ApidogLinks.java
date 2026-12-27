package io.jenkins.plugins.apidog;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Links that open a test in the Apidog app or, without it, on the website. The address comes from the report, so it
 * is right for every region and for on-premises installations.
 */
class ApidogLinks {
    private static final Pattern WEBSITE = Pattern.compile("^(https?://[^/]+)/link/project/");

    private final String website;
    private final String projectId;
    private final String scenarioId;

    private ApidogLinks(String website, String projectId, String scenarioId) {
        this.website = website;
        this.projectId = projectId;
        this.scenarioId = scenarioId;
    }

    static ApidogLinks of(JsonNode collection) {
        Matcher template = WEBSITE.matcher(collection.path("reportUrlTemplate").asText());
        return new ApidogLinks(
                template.find() ? template.group(1) : "",
                collection.path("projectId").asText(),
                collection.path("reportExtra").path("testScenario").path("id").asText());
    }

    Optional<String> toTestsOf(ApidogStep step) {
        if (step.getScenario() != null) {
            return link("scenario-" + scenarioId);
        }
        return step.getSuite() == null ? Optional.empty() : link("suite-" + step.getSuite());
    }

    private Optional<String> link(String test) {
        boolean complete = !website.isEmpty() && !projectId.isEmpty() && test.matches("[a-z]+-\\d+");
        return complete ? Optional.of(website + "/link/project/" + projectId + "/api-test/" + test) : Optional.empty();
    }
}
