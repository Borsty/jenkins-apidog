package io.jenkins.plugins.apidog;

import java.util.List;
import org.kohsuke.accmod.Restricted;
import org.kohsuke.accmod.restrictions.NoExternalUse;

/** One request of a test scenario with its checks. */
@Restricted(NoExternalUse.class)
public class TestRequest {
    private final String scenario;
    private final String name;
    private final List<TestCheck> checks;

    TestRequest(String scenario, String name, List<TestCheck> checks) {
        this.scenario = scenario;
        this.name = name;
        this.checks = List.copyOf(checks);
    }

    public String getScenario() {
        return scenario;
    }

    public String getName() {
        return name;
    }

    public List<TestCheck> getChecks() {
        return checks;
    }

    public List<TestCheck> getFailedChecks() {
        return checks.stream().filter(TestCheck::isFailed).toList();
    }
}
