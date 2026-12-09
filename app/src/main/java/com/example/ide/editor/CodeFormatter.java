package com.example.ide.editor;

import java.io.StringReader;
import java.io.StringWriter;

import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.transform.OutputKeys;
import javax.xml.transform.Transformer;
import javax.xml.transform.TransformerFactory;
import javax.xml.transform.dom.DOMSource;
import javax.xml.transform.stream.StreamResult;

import org.w3c.dom.Document;
import org.xml.sax.InputSource;

/**
 * Code formatting utilities for Java source code and Android XML files.
 */
public final class CodeFormatter {

    private CodeFormatter() {}

    public static String formatJava(String source, int indentSpaces) {
        if (source == null || source.trim().isEmpty()) return "";
        String indentUnit = indentSpaces == 2 ? "  " : "    ";
        String normalized = source.replace("\r\n", "\n")
                .replaceAll("\\{\\s*(?!\\n)", "{\n")
                .replaceAll(";\\s*(?=[a-zA-Z0-9_@}])", ";\n")
                .replaceAll("(?<!\\n)\\}", "\n}");
        StringBuilder out = new StringBuilder();
        String[] lines = normalized.split("\n", -1);
        int depth = 0;
        boolean inBlockComment = false;

        for (int i = 0; i < lines.length; i++) {
            String trimmed = lines[i].trim();
            if (trimmed.isEmpty()) {
                if (out.length() > 0 && !out.toString().endsWith("\n\n")) {
                    out.append('\n');
                }
                continue;
            }
            if (trimmed.startsWith("}") || trimmed.startsWith("]")) {
                depth = Math.max(0, depth - 1);
            }
            for (int d = 0; d < depth; d++) {
                out.append(indentUnit);
            }
            out.append(trimmed).append('\n');

            if (!inBlockComment && !trimmed.startsWith("//")) {
                String stripped = stripStringsAndComments(trimmed);
                for (int c = 0; c < stripped.length(); c++) {
                    char ch = stripped.charAt(c);
                    if (ch == '{') depth++;
                    else if (ch == '}' && !trimmed.startsWith("}")) depth = Math.max(0, depth - 1);
                }
            }
            if (trimmed.contains("/*") && !trimmed.contains("*/")) {
                inBlockComment = true;
            }
            if (inBlockComment && trimmed.contains("*/")) {
                inBlockComment = false;
            }
        }
        return out.toString().trim() + "\n";
    }

    private static String stripStringsAndComments(String line) {
        StringBuilder sb = new StringBuilder();
        boolean inStr = false;
        char quote = 0;
        for (int i = 0; i < line.length(); i++) {
            char c = line.charAt(i);
            if (!inStr && c == '/' && i + 1 < line.length() && line.charAt(i + 1) == '/') {
                break;
            }
            if (!inStr && (c == '"' || c == '\'')) {
                inStr = true;
                quote = c;
            } else if (inStr && c == quote && (i == 0 || line.charAt(i - 1) != '\\')) {
                inStr = false;
            } else if (!inStr) {
                sb.append(c);
            }
        }
        return sb.toString();
    }

    public static String formatXml(String xml, int indentSpaces) {
        if (xml == null || xml.trim().isEmpty()) return "";
        try {
            DocumentBuilderFactory dbf = DocumentBuilderFactory.newInstance();
            dbf.setNamespaceAware(true);
            Document doc = dbf.newDocumentBuilder().parse(new InputSource(new StringReader(xml)));
            TransformerFactory tf = TransformerFactory.newInstance();
            Transformer transformer = tf.newTransformer();
            transformer.setOutputProperty(OutputKeys.INDENT, "yes");
            transformer.setOutputProperty(OutputKeys.ENCODING, "UTF-8");
            transformer.setOutputProperty("{http://xml.apache.org/xslt}indent-amount", String.valueOf(indentSpaces));
            StringWriter sw = new StringWriter();
            transformer.transform(new DOMSource(doc), new StreamResult(sw));
            return sw.toString();
        } catch (Exception e) {
            return formatXmlFallback(xml, indentSpaces);
        }
    }

    private static String formatXmlFallback(String xml, int indentSpaces) {
        String unit = indentSpaces == 2 ? "  " : "    ";
        String[] lines = xml.replace("\r\n", "\n").split("\n");
        StringBuilder out = new StringBuilder();
        int depth = 0;
        for (String raw : lines) {
            String t = raw.trim();
            if (t.isEmpty()) continue;
            if (t.startsWith("</")) depth = Math.max(0, depth - 1);
            for (int i = 0; i < depth; i++) out.append(unit);
            out.append(t).append('\n');
            if (t.startsWith("<") && !t.startsWith("</") && !t.startsWith("<?")
                    && !t.startsWith("<!") && !t.endsWith("/>") && !t.contains("</")) {
                depth++;
            }
        }
        return out.toString();
    }
}
