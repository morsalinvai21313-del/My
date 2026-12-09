package com.example.ide.console;

import android.os.Handler;
import android.os.Looper;

import com.example.ide.model.LogEntry;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Central log and terminal stream manager supporting Build Output, Terminal commands, and Logcat capture.
 */
public class LogManager {
    private static final int MAX_ENTRIES = 1500;
    private static LogManager instance;

    private final List<LogEntry> entries = new ArrayList<>();
    private final CopyOnWriteArrayList<Listener> listeners = new CopyOnWriteArrayList<>();
    private final Handler mainHandler = new Handler(Looper.getMainLooper());

    public interface Listener {
        void onLogAdded(LogEntry entry);
        void onLogsCleared();
    }

    private LogManager() {}

    public static synchronized LogManager getInstance() {
        if (instance == null) {
            instance = new LogManager();
        }
        return instance;
    }

    public void addListener(Listener listener) {
        if (!listeners.contains(listener)) {
            listeners.add(listener);
        }
    }

    public void removeListener(Listener listener) {
        listeners.remove(listener);
    }

    public synchronized void log(LogEntry.Level level, LogEntry.Source source, String tag, String message) {
        LogEntry entry = new LogEntry(level, source, tag, message);
        entries.add(entry);
        if (entries.size() > MAX_ENTRIES) {
            entries.remove(0);
        }
        mainHandler.post(() -> {
            for (Listener l : listeners) {
                l.onLogAdded(entry);
            }
        });
    }

    public void info(LogEntry.Source source, String tag, String msg) {
        log(LogEntry.Level.INFO, source, tag, msg);
    }

    public void warn(LogEntry.Source source, String tag, String msg) {
        log(LogEntry.Level.WARN, source, tag, msg);
    }

    public void error(LogEntry.Source source, String tag, String msg) {
        log(LogEntry.Level.ERROR, source, tag, msg);
    }

    public void debug(LogEntry.Source source, String tag, String msg) {
        log(LogEntry.Level.DEBUG, source, tag, msg);
    }

    public synchronized List<LogEntry> getEntries() {
        return new ArrayList<>(entries);
    }

    public synchronized List<LogEntry> filter(LogEntry.Source sourceFilter, LogEntry.Level minLevel, String query) {
        List<LogEntry> result = new ArrayList<>();
        String q = query == null ? "" : query.trim().toLowerCase();
        for (LogEntry e : entries) {
            if (sourceFilter != null && e.source != sourceFilter) continue;
            if (minLevel != null && e.level.ordinal() < minLevel.ordinal()) continue;
            if (!q.isEmpty()) {
                String hay = (e.tag + " " + e.message).toLowerCase();
                if (!hay.contains(q)) continue;
            }
            result.add(e);
        }
        return result;
    }

    public synchronized void clear() {
        entries.clear();
        mainHandler.post(() -> {
            for (Listener l : listeners) {
                l.onLogsCleared();
            }
        });
    }

    public synchronized String exportText(LogEntry.Source sourceFilter) {
        StringBuilder sb = new StringBuilder();
        for (LogEntry e : entries) {
            if (sourceFilter == null || e.source == sourceFilter) {
                sb.append(e.formatLine()).append('\n');
            }
        }
        return sb.toString();
    }

    /**
     * Captures live Android process logcat lines for the Logcat viewer.
     */
    public List<LogEntry> captureDeviceLogcat(int maxLines) {
        List<LogEntry> out = new ArrayList<>();
        try {
            Process p = Runtime.getRuntime().exec(new String[]{"logcat", "-d", "-v", "time", "-t", String.valueOf(maxLines)});
            try (BufferedReader br = new BufferedReader(new InputStreamReader(p.getInputStream()))) {
                String line;
                while ((line = br.readLine()) != null) {
                    LogEntry.Level lvl = LogEntry.Level.INFO;
                    if (line.contains(" E/") || line.contains(" E ")) lvl = LogEntry.Level.ERROR;
                    else if (line.contains(" W/") || line.contains(" W ")) lvl = LogEntry.Level.WARN;
                    else if (line.contains(" D/") || line.contains(" D ")) lvl = LogEntry.Level.DEBUG;
                    else if (line.contains(" V/") || line.contains(" V ")) lvl = LogEntry.Level.VERBOSE;
                    out.add(new LogEntry(lvl, LogEntry.Source.LOGCAT, "Logcat", line));
                }
            }
        } catch (Exception e) {
            out.add(new LogEntry(LogEntry.Level.WARN, LogEntry.Source.LOGCAT, "Logcat",
                    "Unable to query system logcat: " + e.getMessage()));
        }
        return out;
    }
}
