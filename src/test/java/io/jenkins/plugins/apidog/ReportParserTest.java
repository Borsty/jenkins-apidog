package io.jenkins.plugins.apidog;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import org.junit.jupiter.api.Test;

/** The report files are real output of apidog-cli 2.2.12. */
class ReportParserTest {
    static String resource(String name) throws IOException {
        try (InputStream in = ReportParserTest.class.getResourceAsStream(name)) {
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    private static List<TestRequest> parse() throws IOException {
        return ReportParser.parse(resource("report.xml"), JsonReport.parse(resource("report.json")), new RequestLog());
    }

    @Test
    void namesComeFromTheJsonReport() throws Exception {
        assertEquals(
                List.of("Health", "Missing", "Down"),
                parse().stream().map(TestRequest::getName).toList());
        assertEquals("Shop smoke", parse().get(0).getScenario());
    }

    @Test
    void refusedConnectionIsAFailedCheck() throws Exception {
        TestCheck check = parse().get(2).getChecks().get(0);
        assertEquals("connect ECONNREFUSED 127.0.0.1:9", check.getError());
    }

    @Test
    void refusedConnectionFailsWithoutJsonReportToo() throws Exception {
        List<TestRequest> requests = ReportParser.parse(resource("report.xml"), JsonReport.empty(), new RequestLog());
        assertTrue(requests.get(2).getChecks().get(0).isFailed());
        assertEquals("Request 3", requests.get(2).getName());
    }

    @Test
    void iterationsGetUniqueNames() throws Exception {
        assertEquals(
                List.of("status 200", "body has up", "status 200 #2", "body has up #2"),
                parse().get(0).getChecks().stream().map(TestCheck::getName).toList());
    }

    @Test
    void scenariosOfAFolderAreToldApart() throws Exception {
        String xml = """
                <testsuites name="All tests">
                  <testsuite id="1" name="Login"><testcase name="ok" classname="Users"/></testsuite>
                  <testsuite id="2" name="Buy"><testcase name="ok" classname="Orders"/></testsuite>
                </testsuites>""";
        assertEquals(
                List.of("Users", "Orders"),
                ReportParser.parse(xml, JsonReport.empty(), new RequestLog()).stream()
                        .map(TestRequest::getScenario)
                        .toList());
    }

    @Test
    void externalEntitiesAreRejected() {
        String xml = "<!DOCTYPE x [<!ENTITY e SYSTEM \"file:///etc/passwd\">]><testsuites name=\"&e;\"/>";
        assertThrows(IOException.class, () -> ReportParser.parse(xml, JsonReport.empty(), new RequestLog()));
    }

    @Test
    void writtenReportHasScenarioRequestAndCheck() throws Exception {
        String xml = JUnitReportWriter.write(List.of(new TestRequest(
                "Shop", "GET /v1.0", List.of(TestCheck.failed("status <200>", 0.5, "was \u0000 \"404\"")))));
        assertTrue(xml.contains("classname=\"Shop.GET /v1_0\" name=\"status &lt;200>\""), xml);
        assertTrue(xml.contains("was ? "), xml);
    }

    /** Suite of two scenarios, run on Apidog Europe with two iterations. */
    @Test
    void suiteGetsNamesAndErrorsFromTheLog() throws Exception {
        RequestLog log = new RequestLog();
        resource("suite.log").lines().forEach(log::add);
        List<TestRequest> requests = ReportParser.parse(resource("suite.xml"), JsonReport.empty(), log);
        assertEquals(
                List.of(
                        "Shop smoke/Health",
                        "Shop broken/Health",
                        "Shop broken/Unknown order",
                        "Shop broken/Payment service down"),
                requests.stream().map(r -> r.getScenario() + "/" + r.getName()).toList());
        assertEquals(
                "connect ECONNREFUSED 127.0.0.1:9",
                requests.get(3).getChecks().get(0).getError());
    }

    @Test
    void logThatDoesNotMatchTheReportIsIgnored() throws Exception {
        RequestLog log = new RequestLog();
        log.add("❏ Other");
        log.add("↳ Something else");
        assertEquals(
                "Shop smoke",
                ReportParser.parse(resource("report.xml"), JsonReport.empty(), log)
                        .get(0)
                        .getScenario());
    }
}
