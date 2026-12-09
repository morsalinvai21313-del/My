package com.example.ide.builder;

import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Thread-safe cancellation and heartbeat token for long-running APK builds.
 */
public class BuildCancellationToken {

    private final AtomicBoolean cancelled = new AtomicBoolean(false);
    private final AtomicBoolean timedOut = new AtomicBoolean(false);
    private final AtomicReference<String> reason = new AtomicReference<>("");
    private final AtomicReference<Thread> workerThread = new AtomicReference<>();
    private final AtomicLong lastHeartbeatMs = new AtomicLong(System.currentTimeMillis());

    public void attachWorkerThread(Thread thread) {
        workerThread.set(thread);
        beat();
    }

    public void beat() {
        lastHeartbeatMs.set(System.currentTimeMillis());
    }

    public long millisSinceLastBeat() {
        return System.currentTimeMillis() - lastHeartbeatMs.get();
    }

    public void cancel(String cancelReason) {
        reason.set(cancelReason != null ? cancelReason : "Build cancelled by user");
        cancelled.set(true);
        Thread t = workerThread.get();
        if (t != null) {
            t.interrupt();
        }
    }

    public void timeout(String timeoutReason) {
        timedOut.set(true);
        cancel(timeoutReason != null ? timeoutReason : "Build watchdog timeout exceeded");
    }

    public boolean isCancelled() {
        return cancelled.get() || Thread.currentThread().isInterrupted();
    }

    public boolean isTimedOut() {
        return timedOut.get();
    }

    public String getReason() {
        return reason.get();
    }
}
