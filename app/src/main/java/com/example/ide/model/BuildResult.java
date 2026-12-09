package com.example.ide.model;

import java.io.File;
import java.io.Serializable;
import java.util.ArrayList;
import java.util.List;

/**
 * Captures the outcome of an APK build or Clean operation including artifacts, logs, verification, and diagnostics.
 */
public class BuildResult implements Serializable {
    private boolean success;
    private boolean cancelled;
    private boolean timedOut;
    private boolean verified;
    private int cachedStagesCount;
    private String buildType; // DEBUG or RELEASE or CLEAN
    private File apkFile;
    private long durationMs;
    private long timestamp;
    private List<BuildIssue> issues = new ArrayList<>();
    private List<String> logs = new ArrayList<>();
    private String summaryMessage;

    public BuildResult() {
        this.timestamp = System.currentTimeMillis();
    }

    public boolean isSuccess() { return success; }
    public void setSuccess(boolean success) { this.success = success; }

    public boolean isCancelled() { return cancelled; }
    public void setCancelled(boolean cancelled) { this.cancelled = cancelled; }

    public boolean isTimedOut() { return timedOut; }
    public void setTimedOut(boolean timedOut) { this.timedOut = timedOut; }

    public boolean isVerified() { return verified; }
    public void setVerified(boolean verified) { this.verified = verified; }

    public int getCachedStagesCount() { return cachedStagesCount; }
    public void setCachedStagesCount(int cachedStagesCount) { this.cachedStagesCount = cachedStagesCount; }

    public String getBuildType() { return buildType; }
    public void setBuildType(String buildType) { this.buildType = buildType; }

    public File getApkFile() { return apkFile; }
    public void setApkFile(File apkFile) { this.apkFile = apkFile; }

    public long getDurationMs() { return durationMs; }
    public void setDurationMs(long durationMs) { this.durationMs = durationMs; }

    public long getTimestamp() { return timestamp; }
    public void setTimestamp(long timestamp) { this.timestamp = timestamp; }

    public List<BuildIssue> getIssues() { return issues; }
    public void setIssues(List<BuildIssue> issues) { this.issues = issues; }

    public List<String> getLogs() { return logs; }
    public void setLogs(List<String> logs) { this.logs = logs; }

    public String getSummaryMessage() { return summaryMessage; }
    public void setSummaryMessage(String summaryMessage) { this.summaryMessage = summaryMessage; }

    public int getErrorCount() {
        int c = 0;
        for (BuildIssue i : issues) {
            if (i.getSeverity() == BuildIssue.Severity.ERROR) c++;
        }
        return c;
    }

    public int getWarningCount() {
        int c = 0;
        for (BuildIssue i : issues) {
            if (i.getSeverity() == BuildIssue.Severity.WARNING) c++;
        }
        return c;
    }
}
