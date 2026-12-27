package io.jenkins.plugins.apidog;

import hudson.console.LineTransformationOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Passes the output of the CLI to the build log without secrets, and finds the link to the uploaded report. */
class CliOutput extends LineTransformationOutputStream.Delegating {
    private static final Pattern REPORT_URL = Pattern.compile("https://\\S*/test-report/\\d+");

    private final List<String> secrets;
    private final RequestLog requestLog = new RequestLog();
    private String reportUrl;

    CliOutput(OutputStream log, List<String> secrets) {
        super(log);
        this.secrets = secrets;
    }

    /** @return {@code null} if nothing was uploaded */
    String getReportUrl() {
        return reportUrl;
    }

    RequestLog getRequestLog() {
        return requestLog;
    }

    @Override
    protected void eol(byte[] bytes, int length) throws IOException {
        String line = Secrets.mask(new String(bytes, 0, length, StandardCharsets.UTF_8), secrets);
        requestLog.add(line);
        Matcher url = REPORT_URL.matcher(line);
        if (url.find()) {
            reportUrl = url.group();
        }
        out.write(line.getBytes(StandardCharsets.UTF_8));
    }
}
