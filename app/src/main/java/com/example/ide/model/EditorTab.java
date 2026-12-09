package com.example.ide.model;

import java.io.File;

/**
 * Represents an open file tab inside the IDE workspace.
 */
public class EditorTab {
    public enum FileType {
        JAVA,
        XML_LAYOUT,
        XML_MANIFEST,
        XML_OTHER,
        GRADLE,
        OTHER
    }

    private final File file;
    private String content;
    private String savedContent;
    private int cursorPosition;
    private final FileType fileType;

    public EditorTab(File file, String content, FileType fileType) {
        this.file = file;
        this.content = content;
        this.savedContent = content;
        this.fileType = fileType;
        this.cursorPosition = 0;
    }

    public File getFile() { return file; }
    public String getTitle() { return file.getName(); }
    public String getPath() { return file.getAbsolutePath(); }
    public FileType getFileType() { return fileType; }

    public String getContent() { return content; }
    public void setContent(String content) { this.content = content; }

    public void markSaved() { this.savedContent = this.content; }
    public boolean isDirty() { return !content.equals(savedContent); }

    public int getCursorPosition() { return cursorPosition; }
    public void setCursorPosition(int cursorPosition) { this.cursorPosition = cursorPosition; }

    public static FileType detectType(File file) {
        String name = file.getName().toLowerCase();
        String path = file.getAbsolutePath().replace('\\', '/').toLowerCase();
        if (name.endsWith(".java")) return FileType.JAVA;
        if (name.equals("androidmanifest.xml")) return FileType.XML_MANIFEST;
        if (name.endsWith(".xml") && path.contains("/res/layout")) return FileType.XML_LAYOUT;
        if (name.endsWith(".xml")) return FileType.XML_OTHER;
        if (name.endsWith(".gradle") || name.endsWith(".properties")) return FileType.GRADLE;
        return FileType.OTHER;
    }
}
