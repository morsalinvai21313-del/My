package com.example.ide.model;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/**
 * Log entry displayed in the Build Output, Terminal, and Logcat viewer.
 */
public class LogEntry {
    public enum Level { VERBOSE, DEBUG, INFO, WARN, ERROR }
    public enum Source { BUILD, LOGCAT, TERMINAL, IDE }

    public final long timestamp;
    public final Level level;
    public final Source source;
    public final String tag;
    public final String message;

    public LogEntry(Level level, Source source, String tag, String message) {
        this.timestamp = System.currentTimeMillis();
        this.level = level;
        this.source = source;
        this.tag = tag;
        this.message = message;
    }

    public String formatLine() {
        String time = new SimpleDateFormat("HH:mm:ss.SSS", Locale.US).format(new Date(timestamp));
        String lvlChar = level.name().substring(0, 1);
        return time + " " + lvlChar + "/" + tag + ": " + message;
    }
}
