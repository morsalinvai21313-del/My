package com.example.ide.builder;

import android.content.Context;

import com.example.ide.model.BuildIssue;
import com.example.ide.project.FileUtils;

import org.eclipse.jdt.core.compiler.CompilationProgress;
import org.eclipse.jdt.internal.compiler.batch.Main;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.PrintWriter;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.ZipFile;

/**
 * Compiles Java source files (including generated R.java) into .class bytecode
 * using the Eclipse Compiler for Java (ECJ) against the bundled Android SDK classpath,
 * with live progress reporting, atomic SDK extraction, and cancellation support.
 */
public class JavaCompilerEngine {

    public interface CompileProgressListener {
        void onFileProgress(int completed, int total, String taskName);
    }

    private static final Pattern ECJ_HEADER = Pattern.compile(
            "^\\d+\\.\\s+(ERROR|WARNING)\\s+in\\s+(.+?)\\s+\\(at line\\s+(\\d+)\\)");

    public File ensureAndroidSdkJar(Context context) throws IOException {
        File sdkDir = new File(context.getFilesDir(), "sdk");
        if (!sdkDir.exists()) sdkDir.mkdirs();
        File sdkJar = new File(sdkDir, "android-36.jar");
        boolean needsExtract = !sdkJar.exists() || sdkJar.length() < 1_000_000;
        if (!needsExtract) {
            try (ZipFile zf = new ZipFile(sdkJar)) {
                if (zf.size() < 100) needsExtract = true;
            } catch (Exception e) {
                needsExtract = true;
            }
        }
        if (needsExtract) {
            File tmpJar = new File(sdkDir, "android-36.jar.tmp");
            if (tmpJar.exists()) tmpJar.delete();
            try (InputStream in = context.getAssets().open("sdk/android-36.jar");
                 FileOutputStream out = new FileOutputStream(tmpJar)) {
                FileUtils.copyStream(in, out);
                out.getFD().sync();
            }
            if (sdkJar.exists()) sdkJar.delete();
            if (!tmpJar.renameTo(sdkJar)) {
                try (FileOutputStream out = new FileOutputStream(sdkJar);
                     InputStream in = context.getAssets().open("sdk/android-36.jar")) {
                    FileUtils.copyStream(in, out);
                }
                tmpJar.delete();
            }
        }
        return sdkJar;
    }

    public boolean compile(Context context, List<File> javaSources, File outputClassesDir,
                           String javaTarget, List<BuildIssue> issues, List<String> logs) throws IOException {
        return compile(context, javaSources, outputClassesDir, javaTarget, null, issues, logs, null, null);
    }

    public boolean compile(Context context, List<File> javaSources, File outputClassesDir,
                           String javaTarget, List<BuildIssue> issues, List<String> logs,
                           BuildCancellationToken token, CompileProgressListener progressListener) throws IOException {
        return compile(context, javaSources, outputClassesDir, javaTarget, null, issues, logs, token, progressListener);
    }

    public boolean compile(Context context, List<File> javaSources, File outputClassesDir,
                           String javaTarget, List<File> extraJars, List<BuildIssue> issues, List<String> logs,
                           BuildCancellationToken token, CompileProgressListener progressListener) throws IOException {
        if (token != null && token.isCancelled()) {
            logs.add("[ECJ] Cancelled before Java compilation.");
            return false;
        }

        File sdkJar = ensureAndroidSdkJar(context);
        if (!outputClassesDir.exists()) outputClassesDir.mkdirs();
        if (token != null) token.beat();

        if (javaSources.isEmpty()) {
            issues.add(new BuildIssue(
                    BuildIssue.Severity.ERROR,
                    BuildIssue.Category.JAVA,
                    "Project",
                    outputClassesDir.getAbsolutePath(),
                    1, 1,
                    "No Java source files found",
                    "Create at least one Activity class under app/src/main/java/."
            ));
            return false;
        }

        String requestedTarget = (javaTarget != null && !javaTarget.trim().isEmpty()) ? javaTarget.trim() : "1.8";
        String normalizedTarget;
        if ("1.7".equals(requestedTarget) || "7".equals(requestedTarget)) {
            normalizedTarget = "1.7";
        } else if ("1.6".equals(requestedTarget) || "6".equals(requestedTarget)) {
            normalizedTarget = "1.6";
        } else {
            if (!"1.8".equals(requestedTarget) && !"8".equals(requestedTarget)) {
                issues.add(new BuildIssue(
                        BuildIssue.Severity.WARNING,
                        BuildIssue.Category.JAVA,
                        "Compiler Target",
                        outputClassesDir.getAbsolutePath(),
                        1, 1,
                        "Java target '" + requestedTarget + "' normalized to 1.8 for Android DX & ECJ 3.12.3 compatibility",
                        "Use Java 8 (1.8) or Java 7 (1.7) in Project Configuration or IDE Settings."
                ));
            }
            normalizedTarget = "1.8";
        }

        StringBuilder cp = new StringBuilder(sdkJar.getAbsolutePath());
        if (extraJars != null) {
            for (File jar : extraJars) {
                if (jar != null && jar.exists() && jar.isFile()) {
                    cp.append(File.pathSeparator).append(jar.getAbsolutePath());
                }
            }
        }

        List<String> args = new ArrayList<>();
        args.add("-bootclasspath");
        args.add(sdkJar.getAbsolutePath());
        args.add("-classpath");
        args.add(cp.toString());
        args.add("-d");
        args.add(outputClassesDir.getAbsolutePath());
        args.add("-source");
        args.add(normalizedTarget);
        args.add("-target");
        args.add(normalizedTarget);
        args.add("-encoding");
        args.add("UTF-8");
        args.add("-proc:none");
        args.add("-noExit");

        for (File src : javaSources) {
            args.add(src.getAbsolutePath());
        }

        ByteArrayOutputStream outBuf = new ByteArrayOutputStream();
        ByteArrayOutputStream errBuf = new ByteArrayOutputStream();
        PrintWriter pwOut = new PrintWriter(outBuf, true);
        PrintWriter pwErr = new PrintWriter(errBuf, true);

        final int totalFiles = javaSources.size();
        CompilationProgress ecjProgress = new CompilationProgress() {
            private int totalWork = Math.max(1, totalFiles);
            private int doneWork = 0;

            @Override
            public void begin(int remainingWork) {
                totalWork = Math.max(1, remainingWork);
                doneWork = 0;
                if (token != null) token.beat();
                if (progressListener != null) progressListener.onFileProgress(0, totalWork, "Starting ECJ");
            }

            @Override
            public void done() {
                if (token != null) token.beat();
                if (progressListener != null) progressListener.onFileProgress(totalWork, totalWork, "ECJ finished");
            }

            @Override
            public boolean isCanceled() {
                return token != null && token.isCancelled();
            }

            @Override
            public void setTaskName(String name) {
                if (token != null) token.beat();
                if (progressListener != null && name != null) {
                    progressListener.onFileProgress(doneWork, totalWork, simplifyTaskName(name));
                }
            }

            @Override
            public void worked(int work, int remainingWork) {
                if (token != null) token.beat();
                doneWork += work;
                if (progressListener != null) {
                    progressListener.onFileProgress(Math.min(doneWork, totalWork), totalWork, "Compiling bytecode");
                }
            }
        };

        boolean success = false;
        try {
            logs.add("[ECJ] Compiling " + javaSources.size() + " Java file(s) with Java " + normalizedTarget + " target...");
            Main ecj = new Main(pwOut, pwErr, false, null, ecjProgress);
            success = ecj.compile(args.toArray(new String[0]));
        } catch (Throwable t) {
            if (token != null && token.isCancelled()) {
                logs.add("[ECJ] Compilation aborted: " + token.getReason());
                return false;
            }
            String msg = t.getMessage() != null ? t.getMessage() : t.getClass().getSimpleName();
            issues.add(new BuildIssue(
                    BuildIssue.Severity.ERROR,
                    BuildIssue.Category.JAVA,
                    "ECJ Compiler",
                    outputClassesDir.getAbsolutePath(),
                    1, 1,
                    "Java compiler failure: " + msg,
                    "Check Java syntax and verify available device memory."
            ));
            logs.add("[ECJ ERROR] " + msg);
            return false;
        } finally {
            pwOut.flush();
            pwErr.flush();
            try { pwOut.close(); } catch (Exception ignored) {}
            try { pwErr.close(); } catch (Exception ignored) {}
        }

        if (token != null && token.isCancelled()) {
            logs.add("[ECJ] Cancelled during Java compilation.");
            return false;
        }

        String errStr = new String(errBuf.toByteArray(), StandardCharsets.UTF_8);
        String outStr = new String(outBuf.toByteArray(), StandardCharsets.UTF_8);
        if (!outStr.trim().isEmpty()) {
            for (String line : outStr.split("\n")) logs.add("[ECJ] " + line);
        }
        if (!errStr.trim().isEmpty()) {
            parseEcjDiagnostics(errStr, issues, logs);
        }

        return success;
    }

    private String simplifyTaskName(String raw) {
        int slash = Math.max(raw.lastIndexOf('/'), raw.lastIndexOf('\\'));
        return slash >= 0 && slash + 1 < raw.length() ? raw.substring(slash + 1) : raw;
    }

    private void parseEcjDiagnostics(String rawErr, List<BuildIssue> issues, List<String> logs) {
        String[] lines = rawErr.replace("\r\n", "\n").split("\n");
        String currentSeverity = null;
        String currentPath = null;
        int currentLine = 1;
        boolean sawCaretLine = false;

        for (String line : lines) {
            logs.add("[ECJ] " + line);
            String trimmed = line.trim();
            Matcher m = ECJ_HEADER.matcher(trimmed);
            if (m.find()) {
                currentSeverity = m.group(1);
                currentPath = m.group(2).trim();
                currentLine = Integer.parseInt(m.group(3));
                sawCaretLine = false;
            } else if (currentPath != null) {
                if (trimmed.startsWith("^")) {
                    sawCaretLine = true;
                } else if (sawCaretLine && !trimmed.isEmpty()
                        && !trimmed.startsWith("---")
                        && !trimmed.matches("\\d+\\s+problem.*")) {
                    File f = new File(currentPath);
                    BuildIssue.Severity sev = "WARNING".equals(currentSeverity)
                            ? BuildIssue.Severity.WARNING : BuildIssue.Severity.ERROR;
                    issues.add(new BuildIssue(
                            sev,
                            BuildIssue.Category.JAVA,
                            f.getName(),
                            currentPath,
                            currentLine,
                            1,
                            trimmed,
                            suggestFix(trimmed)
                    ));
                    currentPath = null;
                    sawCaretLine = false;
                }
            }
        }
    }

    private String suggestFix(String msg) {
        if (msg.contains("cannot be resolved to a type")) {
            return "Check that the class name is spelled accurately and imported at the top of the file.";
        }
        if (msg.contains("cannot be resolved or is not a field")) {
            return "Verify the resource ID exists in res/layout or res/values and check your R import.";
        }
        if (msg.contains("Syntax error")) {
            return "Check for missing semicolons, unmatched braces, or unclosed parentheses.";
        }
        if (msg.contains("is undefined for the type")) {
            return "Check the method name and parameter types for the receiver object.";
        }
        return "Review the Java code around the indicated line and recompile.";
    }
}
