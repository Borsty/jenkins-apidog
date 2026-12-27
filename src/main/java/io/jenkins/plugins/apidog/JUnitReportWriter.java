package io.jenkins.plugins.apidog;

import java.io.IOException;
import java.io.StringWriter;
import java.util.List;
import javax.xml.stream.XMLOutputFactory;
import javax.xml.stream.XMLStreamException;
import javax.xml.stream.XMLStreamWriter;

/** Writes the results so that the JUnit plugin shows them as scenario » request » check. */
final class JUnitReportWriter {
    private JUnitReportWriter() {}

    static String write(List<TestRequest> requests) throws IOException {
        StringWriter out = new StringWriter();
        try {
            XMLStreamWriter xml = XMLOutputFactory.newInstance().createXMLStreamWriter(out);
            xml.writeStartDocument("UTF-8", "1.0");
            xml.writeStartElement("testsuites");
            for (TestRequest request : requests) {
                writeSuite(xml, request);
            }
            xml.writeEndElement();
            xml.writeEndDocument();
            xml.close();
        } catch (XMLStreamException e) {
            throw new IOException("Cannot write the test results", e);
        }
        return out.toString();
    }

    private static void writeSuite(XMLStreamWriter xml, TestRequest request) throws XMLStreamException {
        String className = withoutDots(request.getScenario()) + "." + withoutDots(request.getName());
        xml.writeStartElement("testsuite");
        writeAttribute(xml, "name", className);
        for (TestCheck check : request.getChecks()) {
            xml.writeStartElement("testcase");
            writeAttribute(xml, "classname", className);
            writeAttribute(xml, "name", check.getName());
            writeAttribute(xml, "time", String.valueOf(check.getSeconds()));
            if (check.isFailed()) {
                xml.writeStartElement("failure");
                writeAttribute(xml, "message", check.getError());
                xml.writeCharacters(xmlSafe(check.getError()));
                xml.writeEndElement();
            }
            xml.writeEndElement();
        }
        xml.writeEndElement();
    }

    /** Jenkins takes everything before the last dot for the package. */
    private static String withoutDots(String name) {
        return name.isBlank() ? "Apidog" : name.replace('.', '_');
    }

    private static void writeAttribute(XMLStreamWriter xml, String name, String value) throws XMLStreamException {
        xml.writeAttribute(name, xmlSafe(value));
    }

    /** Responses in messages may contain control characters XML does not allow. */
    private static String xmlSafe(String text) {
        return text.replaceAll("[^\\t\\n\\r\\x20-\\uD7FF\\uE000-\\uFFFD\\x{10000}-\\x{10FFFF}]", "?");
    }
}
