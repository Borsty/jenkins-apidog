package io.jenkins.plugins.apidog;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.Optional;
import org.junit.jupiter.api.Test;

class ApidogLinksTest {
    private static Optional<String> link(String website, ApidogStep step) throws Exception {
        String collection = """
                {"projectId":7,"reportUrlTemplate":"%s/link/project/{{projectId}}/api-test/test-report/{{id}}",
                 "reportExtra":{"testScenario":{"id":5,"name":"Shop"}}}""".formatted(website);
        return ApidogLinks.of(new ObjectMapper().readTree(collection)).toTestsOf(step);
    }

    private static ApidogStep scenario() {
        ApidogStep step = new ApidogStep();
        step.setScenario("5");
        return step;
    }

    @Test
    void scenarioInEurope() throws Exception {
        assertEquals(
                Optional.of("https://app.eu.apidog.com/link/project/7/api-test/scenario-5"),
                link("https://app.eu.apidog.com", scenario()));
    }

    @Test
    void suite() throws Exception {
        ApidogStep step = new ApidogStep();
        step.setSuite("9");
        assertEquals(
                Optional.of("https://app.apidog.com/link/project/7/api-test/suite-9"),
                link("https://app.apidog.com", step));
    }

    @Test
    void noLinkForOtherSchemes() throws Exception {
        assertEquals(Optional.empty(), link("javascript:alert(1)//", scenario()));
    }
}
