package io.jenkins.plugins.apidog;

import hudson.AbortException;
import java.util.Arrays;
import java.util.Locale;
import java.util.stream.Collectors;

/** What failed tests do to the build. */
enum FailurePolicy {
    FAILURE,
    UNSTABLE,
    IGNORE;

    static FailurePolicy parse(String name) throws AbortException {
        try {
            return valueOf(name.toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            throw new AbortException("onFailure must be one of "
                    + Arrays.stream(values()).map(FailurePolicy::lowerCaseName).collect(Collectors.joining(", ")));
        }
    }

    String lowerCaseName() {
        return name().toLowerCase(Locale.ROOT);
    }
}
