package io.jenkins.plugins.apidog;

import org.kohsuke.accmod.Restricted;
import org.kohsuke.accmod.restrictions.NoExternalUse;

/** One assertion of a request, or the request itself. */
@Restricted(NoExternalUse.class)
public class TestCheck {
    private final String name;
    private final double seconds;
    private final String error;

    private TestCheck(String name, double seconds, String error) {
        this.name = name;
        this.seconds = seconds;
        this.error = error;
    }

    static TestCheck passed(String name, double seconds) {
        return new TestCheck(name, seconds, "");
    }

    static TestCheck failed(String name, double seconds, String error) {
        return new TestCheck(name, seconds, error.isEmpty() ? "failed" : error);
    }

    TestCheck withName(String otherName) {
        return new TestCheck(otherName, seconds, error);
    }

    public String getName() {
        return name;
    }

    public double getSeconds() {
        return seconds;
    }

    /** Empty if passed. */
    public String getError() {
        return error;
    }

    public boolean isFailed() {
        return !error.isEmpty();
    }
}
