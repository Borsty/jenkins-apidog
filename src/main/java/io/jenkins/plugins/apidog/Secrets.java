package io.jenkins.plugins.apidog;

import java.util.List;

final class Secrets {
    private Secrets() {}

    static String mask(String text, List<String> secrets) {
        String masked = text;
        for (String secret : secrets) {
            if (!secret.isEmpty()) {
                masked = masked.replace(secret, "****");
            }
        }
        return masked;
    }
}
