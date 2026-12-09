package com.example.ide.model;

/**
 * Real-time build pipeline progress snapshot across the 9 Android APK build stages.
 */
public class BuildProgress {
    public static final int TOTAL_STAGES = 9;

    public final int stageIndex;
    public final String stageName;
    public final int percent;
    public final String currentFile;
    public final long elapsedMs;
    public final int errorCount;
    public final int warningCount;
    public final String detail;

    public BuildProgress(int stageIndex, String stageName, int percent,
                         String currentFile, long elapsedMs,
                         int errorCount, int warningCount, String detail) {
        this.stageIndex = stageIndex;
        this.stageName = stageName;
        this.percent = Math.max(0, Math.min(100, percent));
        this.currentFile = currentFile != null ? currentFile : "";
        this.elapsedMs = elapsedMs;
        this.errorCount = errorCount;
        this.warningCount = warningCount;
        this.detail = detail != null ? detail : "";
    }
}
