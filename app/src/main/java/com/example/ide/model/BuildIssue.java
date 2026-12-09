package com.example.ide.model;

import java.io.Serializable;

/**
 * Structured compiler, XML parser, manifest, resource, dependency, or build-system diagnostic issue.
 */
public class BuildIssue implements Serializable {
    public enum Severity { ERROR, WARNING, INFO }
    public enum Category { JAVA, XML, MANIFEST, RESOURCE, DEPENDENCY, GRADLE, SDK, PACKAGING, BUILD_SYSTEM }

    private final Severity severity;
    private final Category category;
    private final String fileName;
    private final String filePath;
    private final int lineNumber;
    private final int columnNumber;
    private final String message;
    private final String explanation;
    private final String compilerInfo;

    public BuildIssue(Severity severity, Category category, String fileName, String filePath,
                      int lineNumber, int columnNumber, String message, String explanation) {
        this(severity, category, fileName, filePath, lineNumber, columnNumber,
                message, explanation, defaultCompilerInfo(category));
    }

    public BuildIssue(Severity severity, Category category, String fileName, String filePath,
                      int lineNumber, int columnNumber, String message, String explanation,
                      String compilerInfo) {
        this.severity = severity;
        this.category = category;
        this.fileName = fileName;
        this.filePath = filePath;
        this.lineNumber = lineNumber;
        this.columnNumber = columnNumber;
        this.message = message;
        this.explanation = explanation;
        this.compilerInfo = compilerInfo != null ? compilerInfo : defaultCompilerInfo(category);
    }

    private static String defaultCompilerInfo(Category cat) {
        switch (cat) {
            case JAVA: return "ECJ 3.12.3 (ART-Compatible Batch Compiler)";
            case XML: return "DOM/SAX & BinaryXmlEncoder";
            case RESOURCE: return "ResourceCompiler & ARSC Linker";
            case MANIFEST: return "AndroidManifest Processor & AXML";
            case DEPENDENCY:
            case GRADLE: return "Dependency & Gradle Resolver";
            case SDK: return "Android SDK Validator";
            case PACKAGING: return "Dalvik DX 16.0.1 / apksig 8.7.3";
            case BUILD_SYSTEM:
            default: return "DroidForge BuildPipeline V3";
        }
    }

    public String getErrorTypeLabel() {
        switch (category) {
            case JAVA: return "Java Error";
            case XML: return "XML Error";
            case RESOURCE: return "Resource Error";
            case MANIFEST: return "Manifest Error";
            case DEPENDENCY:
            case GRADLE: return "Dependency Error";
            case SDK:
            case PACKAGING:
            case BUILD_SYSTEM:
            default: return "Build System Error";
        }
    }

    public Severity getSeverity() { return severity; }
    public Category getCategory() { return category; }
    public String getFileName() { return fileName; }
    public String getFilePath() { return filePath; }
    public int getLineNumber() { return lineNumber; }
    public int getColumnNumber() { return columnNumber; }
    public String getMessage() { return message; }
    public String getExplanation() { return explanation; }
    public String getCompilerInfo() { return compilerInfo; }
}
