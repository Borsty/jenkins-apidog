package io.jenkins.plugins.apidog;

import hudson.EnvVars;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.jenkinsci.plugins.durabletask.BourneShellScript;
import org.jenkinsci.plugins.durabletask.DurableTask;
import org.jenkinsci.plugins.durabletask.WindowsBatchScript;

/**
 * Arguments with secrets. A process that outlives a restart of Jenkins is started by a script file, so secrets are
 * environment variables there.
 */
class CommandLine {
    private static final String MASK = "****";
    private static final String VARIABLE_PREFIX = "JENKINS_APIDOG_SECRET_";

    /** @param secret name of the environment variable with the rest of the argument, {@code null} without a secret */
    private record Argument(String text, String secret) {}

    private final List<Argument> arguments = new ArrayList<>();
    private final List<String> secrets = new ArrayList<>();

    void add(String... values) {
        for (String value : values) {
            arguments.add(new Argument(value, null));
        }
    }

    void addSecret(String prefix, String secret) {
        secrets.add(secret);
        arguments.add(new Argument(prefix, VARIABLE_PREFIX + secrets.size()));
    }

    List<String> getSecrets() {
        return secrets;
    }

    void exportSecrets(EnvVars environment) {
        for (int i = 0; i < secrets.size(); i++) {
            environment.put(VARIABLE_PREFIX + (i + 1), secrets.get(i));
        }
    }

    DurableTask toTask(boolean unix) {
        if (unix) {
            return new BourneShellScript("#!/bin/sh\nexec " + join(CommandLine::quoteForShell) + "\n");
        }
        return new WindowsBatchScript("@echo off\r\n" + join(CommandLine::quoteForBatch) + "\r\n");
    }

    private String join(Function<Argument, String> quote) {
        return arguments.stream().map(quote).collect(Collectors.joining(" "));
    }

    private static String quoteForShell(Argument argument) {
        String text = "'" + argument.text().replace("'", "'\\''") + "'";
        return argument.secret() == null ? text : text + "\"$" + argument.secret() + "\"";
    }

    private static String quoteForBatch(Argument argument) {
        String text = argument.text().replace("%", "%%").replace("\"", "\"\"");
        return '"' + text + (argument.secret() == null ? "" : "%" + argument.secret() + "%") + '"';
    }

    /** With secrets replaced. */
    @Override
    public String toString() {
        return arguments.stream()
                .map(argument -> argument.secret() == null ? argument.text() : argument.text() + MASK)
                .collect(Collectors.joining(" "));
    }
}
