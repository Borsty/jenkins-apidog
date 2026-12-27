package io.jenkins.plugins.apidog;

import java.io.Serializable;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** What only the output of the CLI says. Saved with the build, because after a restart the first part is not read again. */
class CliFindings implements Serializable {
    private static final long serialVersionUID = 1L;
    private static final Pattern REPORT_URL = Pattern.compile("https://\\S*/test-report/\\d+");

    private final RequestLog requestLog = new RequestLog();
    private String reportUrl;

    void add(String line) {
        requestLog.add(line);
        Matcher url = REPORT_URL.matcher(line);
        if (url.find()) {
            reportUrl = url.group();
        }
    }

    RequestLog getRequestLog() {
        return requestLog;
    }

    /** The uploaded report, {@code null} if nothing was uploaded. */
    String getReportUrl() {
        return reportUrl;
    }
}
