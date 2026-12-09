package com.example.ide.builder;

import com.android.dx.command.dexer.DxContext;
import com.android.dx.command.dexer.Main;
import com.example.ide.model.BuildIssue;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.util.List;

/**
 * Converts compiled JVM .class files into Android Dalvik Executable (classes.dex)
 * using Dalvik DX in pure Java with isolated DxContext streams and cancellation support.
 */
public class DexCompilerEngine {

    public boolean compileToDex(File classesDir, File dexOutputFile, int minSdk,
                                List<BuildIssue> issues, List<String> logs) {
        return compileToDex(classesDir, dexOutputFile, minSdk, null, issues, logs, null);
    }

    public boolean compileToDex(File classesDir, File dexOutputFile, int minSdk,
                                List<BuildIssue> issues, List<String> logs,
                                BuildCancellationToken token) {
        return compileToDex(classesDir, dexOutputFile, minSdk, null, issues, logs, token);
    }

    public boolean compileToDex(File classesDir, File dexOutputFile, int minSdk,
                                List<File> extraJars,
                                List<BuildIssue> issues, List<String> logs,
                                BuildCancellationToken token) {
        if (token != null && token.isCancelled()) {
            logs.add("[DX] Cancelled before DEX generation.");
            return false;
        }
        if (!classesDir.exists() || !hasClassFiles(classesDir)) {
            issues.add(new BuildIssue(
                    BuildIssue.Severity.ERROR,
                    BuildIssue.Category.PACKAGING,
                    "classes.dex",
                    classesDir.getAbsolutePath(),
                    1, 1,
                    "No compiled .class files found for DEX generation",
                    "Ensure Java compilation succeeded before running DEX translation."
            ));
            return false;
        }

        File parent = dexOutputFile.getParentFile();
        if (parent != null && !parent.exists()) parent.mkdirs();
        if (dexOutputFile.exists()) dexOutputFile.delete();

        ByteArrayOutputStream outCapture = new ByteArrayOutputStream();
        ByteArrayOutputStream errCapture = new ByteArrayOutputStream();
        try {
            if (token != null) token.beat();
            DxContext dxContext = new DxContext(outCapture, errCapture);
            Main.Arguments args = new Main.Arguments(dxContext);
            args.outName = dexOutputFile.getAbsolutePath();
            java.util.List<String> inputs = new java.util.ArrayList<>();
            inputs.add(classesDir.getAbsolutePath());
            if (extraJars != null) {
                for (File jar : extraJars) {
                    if (jar != null && jar.exists() && jar.isFile()) {
                        inputs.add(jar.getAbsolutePath());
                    }
                }
            }
            args.fileNames = inputs.toArray(new String[0]);
            args.minSdkVersion = Math.max(24, minSdk);
            args.verbose = false;
            args.strictNameCheck = false;
            args.numThreads = 1;

            int result = Main.run(args);
            if (token != null) token.beat();

            String outStr = new String(outCapture.toByteArray(), StandardCharsets.UTF_8);
            String errStr = new String(errCapture.toByteArray(), StandardCharsets.UTF_8);
            if (!outStr.trim().isEmpty()) {
                for (String line : outStr.split("\n")) logs.add("[DX] " + line);
            }
            if (!errStr.trim().isEmpty()) {
                for (String line : errStr.split("\n")) logs.add("[DX ERR] " + line);
            }

            if (token != null && token.isCancelled()) {
                logs.add("[DX] Cancelled during DEX generation.");
                return false;
            }

            if (result != 0 || !dexOutputFile.exists() || dexOutputFile.length() == 0) {
                issues.add(new BuildIssue(
                        BuildIssue.Severity.ERROR,
                        BuildIssue.Category.PACKAGING,
                        "classes.dex",
                        dexOutputFile.getAbsolutePath(),
                        1, 1,
                        "DX bytecode conversion failed (exit code " + result + ")",
                        "Ensure Java target compatibility is set to 1.8 and classes compiled cleanly."
                ));
                return false;
            }
            return true;
        } catch (Throwable t) {
            if (token != null && token.isCancelled()) {
                logs.add("[DX] Aborted: " + token.getReason());
                return false;
            }
            String msg = t.getMessage() != null ? t.getMessage() : t.getClass().getSimpleName();
            issues.add(new BuildIssue(
                    BuildIssue.Severity.ERROR,
                    BuildIssue.Category.PACKAGING,
                    "classes.dex",
                    dexOutputFile.getAbsolutePath(),
                    1, 1,
                    "DEX compilation error: " + msg,
                    "Verify Java source compatibility (1.8 recommended for DX)."
            ));
            logs.add("[DX ERROR] " + msg);
            return false;
        } finally {
            try { outCapture.close(); } catch (Exception ignored) {}
            try { errCapture.close(); } catch (Exception ignored) {}
        }
    }

    private boolean hasClassFiles(File dir) {
        File[] files = dir.listFiles();
        if (files == null) return false;
        for (File f : files) {
            if (f.isDirectory() && hasClassFiles(f)) return true;
            if (f.isFile() && f.getName().endsWith(".class")) return true;
        }
        return false;
    }
}
