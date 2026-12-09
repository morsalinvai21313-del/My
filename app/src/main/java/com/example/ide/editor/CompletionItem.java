package com.example.ide.editor;

/**
 * Structured context-aware completion suggestion for Java and XML editors.
 */
public class CompletionItem {
    public enum Kind {
        CLASS, METHOD, FIELD, VARIABLE, KEYWORD, PACKAGE, RESOURCE, XML_TAG, XML_ATTR, XML_VALUE
    }

    public final Kind kind;
    public final String label;
    public final String insertText;
    public final String detail;
    public final String requiredImport;
    public final int cursorOffsetFromEnd;

    public CompletionItem(Kind kind, String label, String insertText, String detail,
                          String requiredImport, int cursorOffsetFromEnd) {
        this.kind = kind;
        this.label = label;
        this.insertText = insertText;
        this.detail = detail != null ? detail : "";
        this.requiredImport = requiredImport;
        this.cursorOffsetFromEnd = cursorOffsetFromEnd;
    }

    public String chipDisplayText() {
        switch (kind) {
            case CLASS:
                return requiredImport != null ? label + " (" + detail + ")" : label;
            case PACKAGE:
                return label + ".*";
            default:
                return label;
        }
    }
}
