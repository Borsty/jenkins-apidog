package io.jenkins.plugins.apidog;

import java.io.Serializable;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The requests as the CLI prints them. In a run of several scenarios this is the only place with all their names:
 * the JUnit report has none, the JSON report only those of the first scenario.
 */
class RequestLog implements Serializable {
    private static final long serialVersionUID = 1L;

    record Entry(String scenario, String request, String error) implements Serializable {}

    private static final Pattern SCENARIO = Pattern.compile("^❏ (.+)");
    private static final Pattern ITERATION = Pattern.compile("^Iteration (\\d+)/\\d+");
    private static final Pattern REQUEST = Pattern.compile("^↳ (.+)");
    private static final Pattern REQUEST_WITHOUT_ANSWER = Pattern.compile("^\\s+\\S+ \\S+ \\[errored]");

    /** Jenkins can save the build at any time, also while a request is added. */
    private final List<Entry> entries = new CopyOnWriteArrayList<>();

    private String scenario = "";
    private boolean repeating;
    private boolean errorFollows;

    void add(String rawLine) {
        String line = rawLine.stripTrailing();
        Matcher iteration = ITERATION.matcher(line);
        Matcher scenarioStart = SCENARIO.matcher(line);
        Matcher request = REQUEST.matcher(line);
        if (iteration.find()) {
            repeating = !iteration.group(1).equals("1");
        } else if (scenarioStart.find()) {
            scenario = scenarioStart.group(1);
            repeating = false;
        } else if (request.find() && !repeating) {
            entries.add(new Entry(scenario, request.group(1), ""));
        } else if (errorFollows && !repeating && !entries.isEmpty()) {
            Entry last = entries.get(entries.size() - 1);
            entries.set(entries.size() - 1, new Entry(last.scenario(), last.request(), line.strip()));
        }
        errorFollows = REQUEST_WITHOUT_ANSWER.matcher(line).find();
    }

    /** The entry of a request in the reports, if log and reports agree on the number of requests. */
    Optional<Entry> find(int position, int requestsInReport) {
        return entries.size() == requestsInReport ? Optional.of(entries.get(position)) : Optional.empty();
    }
}
