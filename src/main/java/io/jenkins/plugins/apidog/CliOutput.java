package io.jenkins.plugins.apidog;

import hudson.console.LineTransformationOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;

/** Passes the output of the CLI to the build log without secrets. */
class CliOutput extends LineTransformationOutputStream.Delegating {
    private final List<String> secrets;
    private final CliFindings findings;

    CliOutput(OutputStream log, List<String> secrets, CliFindings findings) {
        super(log);
        this.secrets = secrets;
        this.findings = findings;
    }

    @Override
    protected void eol(byte[] bytes, int length) throws IOException {
        String line = Secrets.mask(new String(bytes, 0, length, StandardCharsets.UTF_8), secrets);
        findings.add(line);
        out.write(line.getBytes(StandardCharsets.UTF_8));
    }
}
