package io.jenkins.plugins.apidog;

import java.io.IOException;
import java.io.StringReader;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import java.util.stream.Stream;
import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.parsers.ParserConfigurationException;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;
import org.xml.sax.InputSource;
import org.xml.sax.SAXException;

/**
 * Combines the CLI's JUnit report, JSON report and log. The JUnit report alone is misleading: a request that got no answer has
 * no {@code testcase} there, so a test run against a dead server would look green.
 */
class ReportParser {
    private static final String REQUEST_CHECK = "Request sent";
    private static final String UNDEFINED = "undefined";

    private final Element root;
    private final JsonReport json;
    private final RequestLog log;
    private final List<Element> suites;

    private ReportParser(Element root, JsonReport json, RequestLog log) {
        this.root = root;
        this.json = json;
        this.log = log;
        suites = children(root, "testsuite");
    }

    static List<TestRequest> parse(String junitXml, JsonReport json, RequestLog log) throws IOException {
        ReportParser parser = new ReportParser(readXml(junitXml), json, log);
        return IntStream.range(0, parser.suites.size())
                .mapToObj(parser::parseRequest)
                .toList();
    }

    /** Name of the scenario, suite or folder. */
    static String parseName(String junitXml) throws IOException {
        return readXml(junitXml).getAttribute("name");
    }

    private static Element readXml(String xml) throws IOException {
        try {
            DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
            factory.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true);
            factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
            return factory.newDocumentBuilder()
                    .parse(new InputSource(new StringReader(xml)))
                    .getDocumentElement();
        } catch (SAXException | ParserConfigurationException e) {
            throw new IOException("Cannot read the JUnit report of the Apidog CLI: " + e.getMessage(), e);
        }
    }

    private TestRequest parseRequest(int position) {
        Element suite = suites.get(position);
        Optional<RequestLog.Entry> logged = log.find(position, suites.size());
        List<TestCheck> checks = new ArrayList<>();
        List<String> errors = requestErrors(suite, logged);
        List<Element> cases = children(suite, "testcase");
        if (errors.isEmpty() && cases.isEmpty()) {
            checks.add(TestCheck.passed(REQUEST_CHECK, seconds(suite)));
        }
        errors.forEach(error -> checks.add(TestCheck.failed(REQUEST_CHECK, 0, error)));
        cases.forEach(testCase -> checks.add(parseCheck(testCase)));
        return new TestRequest(scenarioName(suite, logged), requestName(position, logged), numberRepetitions(checks));
    }

    private static TestCheck parseCheck(Element testCase) {
        String name = testCase.getAttribute("name");
        List<Element> failures = children(testCase, "failure");
        return failures.isEmpty()
                ? TestCheck.passed(name, seconds(testCase))
                : TestCheck.failed(name, seconds(testCase), failures.get(0).getAttribute("message"));
    }

    private List<String> requestErrors(Element suite, Optional<RequestLog.Entry> logged) {
        if (suite.getAttribute("errors").matches("0*")) {
            return List.of();
        }
        List<String> errors = json.getRequestErrors(suite.getAttribute("id"));
        return errors.isEmpty()
                ? List.of(logged.map(RequestLog.Entry::error)
                        .filter(error -> !error.isEmpty())
                        .orElse("The request or one of its scripts failed, see the build log"))
                : errors;
    }

    /** Iterations repeat a check; Jenkins needs a stable, unique name for the history of each. */
    private static List<TestCheck> numberRepetitions(List<TestCheck> checks) {
        Map<String, Integer> seen = new HashMap<>();
        return checks.stream()
                .map(check -> {
                    int count = seen.merge(check.getName(), 1, Integer::sum);
                    return count == 1 ? check : check.withName(check.getName() + " #" + count);
                })
                .toList();
    }

    /** The name in the report is that of the suite or folder if there are several scenarios. */
    private String scenarioName(Element suite, Optional<RequestLog.Entry> logged) {
        String className = className(suite);
        long scenarios = suites.stream()
                .map(ReportParser::className)
                .filter(name -> !name.isEmpty())
                .distinct()
                .count();
        String fallback = scenarios > 1 && !className.isEmpty() ? className : root.getAttribute("name");
        return logged.map(RequestLog.Entry::scenario)
                .filter(name -> !name.isEmpty())
                .orElse(fallback);
    }

    private static String className(Element suite) {
        return children(suite, "testcase").stream()
                .map(testCase -> testCase.getAttribute("classname"))
                .findFirst()
                .orElse("");
    }

    /** The ID is no fallback: Apidog changes it from run to run, which would break the test history. */
    private String requestName(int position, Optional<RequestLog.Entry> logged) {
        Element suite = suites.get(position);
        return Stream.of(
                        suite.getAttribute("name"),
                        json.getRequestName(suite.getAttribute("id")),
                        logged.map(RequestLog.Entry::request).orElse(""))
                .filter(name -> !name.isEmpty() && !name.equals(UNDEFINED))
                .findFirst()
                .orElse("Request " + (position + 1));
    }

    private static double seconds(Element element) {
        try {
            return Double.parseDouble(element.getAttribute("time"));
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    private static List<Element> children(Element parent, String tag) {
        NodeList nodes = parent.getChildNodes();
        return IntStream.range(0, nodes.getLength())
                .mapToObj(nodes::item)
                .filter(node -> node instanceof Element && node.getNodeName().equals(tag))
                .map(Element.class::cast)
                .collect(Collectors.toList());
    }
}
