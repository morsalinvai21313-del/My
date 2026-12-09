package com.example.ide.editor;

import com.example.ide.model.BuildIssue;
import com.example.ide.model.EditorTab;

import org.xml.sax.InputSource;
import org.xml.sax.SAXParseException;
import org.xml.sax.helpers.DefaultHandler;

import java.io.File;
import java.io.StringReader;
import java.util.ArrayList;
import java.util.Deque;
import java.util.ArrayDeque;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import javax.xml.parsers.DocumentBuilder;
import javax.xml.parsers.DocumentBuilderFactory;

/**
 * Fast real-time validator for Java and XML editor buffers so syntax errors
 * are underlined and surfaced immediately while editing.
 */
public final class LiveSyntaxValidator {

    private LiveSyntaxValidator() {}

    public static List<BuildIssue> validate(File file, EditorTab.FileType type, String text, File projectDir) {
        List<BuildIssue> issues = new ArrayList<>();
        if (text == null || text.trim().isEmpty()) return issues;
        String fileName = file != null ? file.getName() : "Editor";
        String filePath = file != null ? file.getAbsolutePath() : "";

        if (type == EditorTab.FileType.XML_LAYOUT
                || type == EditorTab.FileType.XML_MANIFEST
                || type == EditorTab.FileType.XML_OTHER) {
            validateXml(fileName, filePath, text, type == EditorTab.FileType.XML_LAYOUT, projectDir, issues);
        } else if (type == EditorTab.FileType.JAVA) {
            validateJava(fileName, filePath, text, issues);
        }
        return issues;
    }

    private static void validateXml(String fileName, String filePath, String xml,
                                    boolean isLayout, File projectDir, List<BuildIssue> issues) {
        try {
            DocumentBuilderFactory dbf = DocumentBuilderFactory.newInstance();
            dbf.setNamespaceAware(true);
            DocumentBuilder db = dbf.newDocumentBuilder();
            db.setErrorHandler(new DefaultHandler() {
                @Override
                public void error(SAXParseException e) { addXmlErr(e); }
                @Override
                public void fatalError(SAXParseException e) { addXmlErr(e); }

                private void addXmlErr(SAXParseException e) {
                    issues.add(new BuildIssue(
                            BuildIssue.Severity.ERROR,
                            BuildIssue.Category.XML,
                            fileName, filePath,
                            Math.max(1, e.getLineNumber()), Math.max(1, e.getColumnNumber()),
                            e.getMessage(),
                            "Fix malformed XML tags, quotes, or attribute syntax."
                    ));
                }
            });
            db.parse(new InputSource(new StringReader(xml)));
        } catch (SAXParseException spe) {
            if (issues.isEmpty()) {
                issues.add(new BuildIssue(
                        BuildIssue.Severity.ERROR, BuildIssue.Category.XML,
                        fileName, filePath,
                        Math.max(1, spe.getLineNumber()), Math.max(1, spe.getColumnNumber()),
                        spe.getMessage(),
                        "Check unclosed XML tags or invalid characters."
                ));
            }
        } catch (Exception e) {
            issues.add(new BuildIssue(
                    BuildIssue.Severity.ERROR, BuildIssue.Category.XML,
                    fileName, filePath, 1, 1,
                    "XML error: " + e.getMessage(),
                    "Ensure valid XML formatting."
            ));
        }

        // Semantic checks for layout XML
        if (isLayout && projectDir != null) {
            ProjectSourceIndex.ResourceIndex resIdx = ProjectSourceIndex.scanResources(projectDir);
            String[] lines = xml.split("\n", -1);
            Pattern refPat = Pattern.compile("@(drawable|string|color|dimen|layout)/([A-Za-z0-9_]+)");
            for (int i = 0; i < lines.length; i++) {
                Matcher m = refPat.matcher(lines[i]);
                while (m.find()) {
                    String kind = m.group(1);
                    String name = m.group(2);
                    boolean exists = true;
                    if ("drawable".equals(kind)) exists = resIdx.drawables.contains(name);
                    else if ("string".equals(kind)) exists = resIdx.strings.contains(name);
                    else if ("color".equals(kind)) exists = resIdx.colors.contains(name);
                    else if ("dimen".equals(kind)) exists = resIdx.dimens.contains(name);
                    else if ("layout".equals(kind)) exists = resIdx.layouts.contains(name);
                    if (!exists) {
                        issues.add(new BuildIssue(
                                BuildIssue.Severity.WARNING, BuildIssue.Category.RESOURCE,
                                fileName, filePath, i + 1, m.start() + 1,
                                "Unresolved resource @" + kind + "/" + name,
                                "Define @" + kind + "/" + name + " in app/src/main/res/ or import the asset."
                        ));
                    }
                }
            }
        }
    }

    private static void validateJava(String fileName, String filePath, String code, List<BuildIssue> issues) {
        Deque<int[]> braceStack = new ArrayDeque<>(); // {char, line}
        boolean inLineComment = false;
        boolean inBlockComment = false;
        boolean inString = false;
        boolean inChar = false;
        int line = 1;

        for (int i = 0; i < code.length(); i++) {
            char c = code.charAt(i);
            char next = i + 1 < code.length() ? code.charAt(i + 1) : '\0';

            if (c == '\n') {
                if (inString) {
                    issues.add(new BuildIssue(BuildIssue.Severity.ERROR, BuildIssue.Category.JAVA,
                            fileName, filePath, line, 1, "Unclosed string literal", "Add closing \" quote."));
                    inString = false;
                }
                inLineComment = false;
                line++;
                continue;
            }
            if (inLineComment) continue;
            if (inBlockComment) {
                if (c == '*' && next == '/') { inBlockComment = false; i++; }
                continue;
            }
            if (inString) {
                if (c == '\\') { i++; continue; }
                if (c == '"') inString = false;
                continue;
            }
            if (inChar) {
                if (c == '\\') { i++; continue; }
                if (c == '\'') inChar = false;
                continue;
            }

            if (c == '/' && next == '/') { inLineComment = true; i++; continue; }
            if (c == '/' && next == '*') { inBlockComment = true; i++; continue; }
            if (c == '"') { inString = true; continue; }
            if (c == '\'') { inChar = true; continue; }

            if (c == '{' || c == '(' || c == '[') {
                braceStack.push(new int[]{c, line});
            } else if (c == '}' || c == ')' || c == ']') {
                char expectedOpen = c == '}' ? '{' : (c == ')' ? '(' : '[');
                if (braceStack.isEmpty() || braceStack.peek()[0] != expectedOpen) {
                    issues.add(new BuildIssue(BuildIssue.Severity.ERROR, BuildIssue.Category.JAVA,
                            fileName, filePath, line, 1, "Unexpected '" + c + "'",
                            "Remove extra closing delimiter or add matching opening '" + expectedOpen + "'."));
                } else {
                    braceStack.pop();
                }
            }
        }

        if (inBlockComment) {
            issues.add(new BuildIssue(BuildIssue.Severity.ERROR, BuildIssue.Category.JAVA,
                    fileName, filePath, line, 1, "Unclosed block comment /*", "Add closing */."));
        }
        while (!braceStack.isEmpty()) {
            int[] unclosed = braceStack.pop();
            issues.add(new BuildIssue(BuildIssue.Severity.ERROR, BuildIssue.Category.JAVA,
                    fileName, filePath, unclosed[1], 1,
                    "Unclosed '" + (char) unclosed[0] + "' opened at line " + unclosed[1],
                    "Add matching closing brace or parenthesis."));
        }

        // Check obvious missing semicolons on standalone Java statements
        String[] lines = code.split("\n", -1);
        for (int i = 0; i < lines.length; i++) {
            String t = lines[i].trim();
            if (t.isEmpty() || t.startsWith("//") || t.startsWith("/*") || t.startsWith("*") || t.startsWith("@")) continue;
            if ((t.startsWith("import ") || t.startsWith("package ") || t.startsWith("return "))
                    && !t.endsWith(";") && !t.endsWith("{")) {
                issues.add(new BuildIssue(BuildIssue.Severity.ERROR, BuildIssue.Category.JAVA,
                        fileName, filePath, i + 1, t.length(),
                        "Missing ';' at end of statement", "Insert ';' at end of line " + (i + 1) + "."));
            }
        }
    }
}
