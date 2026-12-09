package com.example.ide.builder;

import android.content.Context;

import com.android.apksig.ApkVerifier;
import com.example.ide.console.LogManager;
import com.example.ide.model.BuildIssue;
import com.example.ide.model.BuildProgress;
import com.example.ide.model.BuildResult;
import com.example.ide.model.LogEntry;
import com.example.ide.model.ProjectConfig;
import com.example.ide.project.FileUtils;
import com.example.ide.settings.IdePreferences;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Properties;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * Resilient 9-stage Android APK compilation pipeline:
 * 1. Project Validation
 * 2. Resource Processing (incremental)
 * 3. Manifest Processing
 * 4. Java Compilation (ECJ with bootclasspath, live progress, incremental cache)
 * 5. DEX Generation (Dalvik DX with incremental cache)
 * 6. APK Packaging
 * 7. APK Signing (v1+v2+v3 apksig)
 * 8. APK Verification (ApkVerifier + ZIP integrity check)
 * 9. Build Completed
 *
 * Includes active cancellation, watchdog stall detection, and Throwable recovery.
 */
public class BuildPipeline {

    public interface BuildCallback {
        void onProgress(int percent, String stage);
        void onLog(String line, boolean isError);
        void onComplete(BuildResult result);
        default void onStageUpdate(BuildProgress progress) {}
    }

    public static class BuildHandle {
        private final BuildCancellationToken token;
        private Future<?> future;

        BuildHandle(BuildCancellationToken token) {
            this.token = token;
        }

        void setFuture(Future<?> future) {
            this.future = future;
        }

        public void cancel() {
            token.cancel("Build cancelled by user");
            if (future != null) future.cancel(true);
        }

        public boolean isCancelled() {
            return token.isCancelled();
        }
    }

    private static final long STAGE_WATCHDOG_TIMEOUT_MS = 90_000L;
    private static final ExecutorService BUILD_EXECUTOR = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "DroidForge-Builder");
        t.setDaemon(true);
        return t;
    });
    private static final ScheduledExecutorService WATCHDOG_EXECUTOR = Executors.newSingleThreadScheduledExecutor(r -> {
        Thread t = new Thread(r, "DroidForge-Watchdog");
        t.setDaemon(true);
        return t;
    });

    private final Context context;
    private final LogManager logManager = LogManager.getInstance();

    public BuildPipeline(Context context) {
        this.context = context.getApplicationContext();
    }

    public void cleanProjectAsync(ProjectConfig config, BuildCallback callback) {
        BUILD_EXECUTOR.submit(() -> {
            long start = System.currentTimeMillis();
            BuildResult res = new BuildResult();
            res.setBuildType("CLEAN");
            emitProgress(callback, 1, "Cleaning", 20, "app/build", 0, 0, 0,
                    "Cleaning build & cache directories...", "[BUILD] Cleaning project " + config.getName(), false);
            File buildDir = new File(config.getProjectPath(), "app/build");
            FileUtils.deleteRecursive(buildDir);
            long dur = System.currentTimeMillis() - start;
            res.setSuccess(true);
            res.setDurationMs(dur);
            res.setSummaryMessage("Clean finished in " + dur + " ms");
            emitProgress(callback, 9, "Build Completed", 100, "", dur, 0, 0,
                    "Clean complete", "[BUILD] " + res.getSummaryMessage(), false);
            if (callback != null) callback.onComplete(res);
        });
    }

    public BuildHandle buildApkAsync(ProjectConfig config, boolean isRelease,
                                     File customKeystore, String storePass, String alias, String keyPass,
                                     BuildCallback callback) {
        return buildApkAsync(config, isRelease, false, customKeystore, storePass, alias, keyPass, callback);
    }

    public BuildHandle buildApkAsync(ProjectConfig config, boolean isRelease, boolean forceRebuild,
                                     File customKeystore, String storePass, String alias, String keyPass,
                                     BuildCallback callback) {
        BuildCancellationToken token = new BuildCancellationToken();
        BuildHandle handle = new BuildHandle(token);

        Future<?> future = BUILD_EXECUTOR.submit(() -> {
            token.attachWorkerThread(Thread.currentThread());
            ScheduledFuture<?> watchdog = WATCHDOG_EXECUTOR.scheduleAtFixedRate(() -> {
                if (!token.isCancelled() && token.millisSinceLastBeat() > STAGE_WATCHDOG_TIMEOUT_MS) {
                    token.timeout("Build stalled (>90s without compiler progress) and was aborted safely.");
                }
            }, 5, 5, TimeUnit.SECONDS);

            try {
                BuildResult result = buildApkSync(config, isRelease, forceRebuild,
                        customKeystore, storePass, alias, keyPass, token, callback);
                saveBuildHistory(new File(config.getProjectPath()), result);
                if (callback != null) callback.onComplete(result);
            } finally {
                watchdog.cancel(false);
            }
        });
        handle.setFuture(future);
        return handle;
    }

    public BuildResult buildApkSync(ProjectConfig config, boolean isRelease,
                                    File customKeystore, String storePass, String alias, String keyPass,
                                    BuildCallback callback) {
        return buildApkSync(config, isRelease, false, customKeystore, storePass, alias, keyPass,
                new BuildCancellationToken(), callback);
    }

    public BuildResult buildApkSync(ProjectConfig config, boolean isRelease, boolean forceRebuild,
                                    File customKeystore, String storePass, String alias, String keyPass,
                                    BuildCancellationToken token, BuildCallback callback) {
        long start = System.currentTimeMillis();
        if (token == null) token = new BuildCancellationToken();
        token.attachWorkerThread(Thread.currentThread());

        BuildResult result = new BuildResult();
        result.setBuildType(isRelease ? "RELEASE" : "DEBUG");
        List<BuildIssue> issues = result.getIssues();
        List<String> logs = result.getLogs();
        int cachedStages = 0;

        File projectDir = new File(config.getProjectPath());
        File buildDir = new File(projectDir, "app/build");
        File cacheDir = new File(buildDir, "cache");
        File cachePropsFile = new File(cacheDir, "build_state.properties");
        File generatedDir = new File(buildDir, "generated/" + config.getPackageName().replace('.', '/'));
        File classesDir = new File(buildDir, "classes");
        File intermediatesDir = new File(buildDir, "intermediates");
        File outputDir = new File(buildDir, "outputs/apk/" + (isRelease ? "release" : "debug"));

        Properties prevCache = new Properties();
        if (!forceRebuild && cachePropsFile.exists()) {
            try (FileInputStream fis = new FileInputStream(cachePropsFile)) {
                prevCache.load(fis);
            } catch (Exception ignored) {}
        }
        Properties nextCache = new Properties();

        try {
            if (forceRebuild) {
                FileUtils.deleteRecursive(classesDir);
                FileUtils.deleteRecursive(intermediatesDir);
                FileUtils.deleteRecursive(cacheDir);
            }

            // Stage 1: Project Validation
            if (checkCancelled(token, result, start, callback)) return result;
            emitProgress(callback, 1, "Project Validation", 5, "build.gradle",
                    System.currentTimeMillis() - start, result.getErrorCount(), result.getWarningCount(),
                    "Validating project structure, manifest & Gradle config...",
                    "[BUILD] [1/9] Project Validation for " + config.getName() + " (" + result.getBuildType() + ")", false);

            validateProjectStructure(projectDir, config, issues, logs);
            parseAndValidateGradle(projectDir, config, issues, logs);
            if (hasErrors(issues)) {
                return finishFailed(result, start, callback);
            }
            token.beat();

            // Stage 2: Dependency Resolution
            if (checkCancelled(token, result, start, callback)) return result;
            emitProgress(callback, 2, "Dependency Resolution", 12, "app/libs",
                    System.currentTimeMillis() - start, result.getErrorCount(), result.getWarningCount(),
                    "Resolving Android SDK & local library dependencies...",
                    "[BUILD] [2/9] Dependency Resolution...", false);
            List<File> resolvedJars = resolveDependencies(projectDir, config, issues, logs);
            if (hasErrors(issues)) {
                return finishFailed(result, start, callback);
            }
            token.beat();

            // Stage 3 & 4: Resource Processing & Manifest Processing
            if (checkCancelled(token, result, start, callback)) return result;
            emitProgress(callback, 3, "Resource Processing", 22, "res/",
                    System.currentTimeMillis() - start, result.getErrorCount(), result.getWarningCount(),
                    "Compiling XML resources & generating R.java...",
                    "[BUILD] [3/9] Resource Compilation...", false);

            ResourceCompiler resCompiler = new ResourceCompiler();
            ResourceCompiler.CompiledResources compiledRes = resCompiler.compile(
                    context, projectDir, config.getPackageName(),
                    config.getMinSdk(), config.getTargetSdk(),
                    config.getVersionCode(), config.getVersionName(),
                    issues, token,
                    new ResourceCompiler.StageListener() {
                        @Override
                        public void onResourceFile(String stageName, String fileName) {
                            emitProgress(callback, 3, "Resource Processing", 26, fileName,
                                    System.currentTimeMillis() - start, result.getErrorCount(), result.getWarningCount(),
                                    "Processing " + fileName, null, false);
                        }

                        @Override
                        public void onManifestPhase(String fileName) {
                            emitProgress(callback, 4, "Manifest Processing", 34, fileName,
                                    System.currentTimeMillis() - start, result.getErrorCount(), result.getWarningCount(),
                                    "Validating & encoding AndroidManifest.xml...",
                                    "[BUILD] [4/9] Manifest Processing (AndroidManifest.xml)...", false);
                        }
                    }
            );
            if (checkCancelled(token, result, start, callback)) return result;
            if (hasErrors(issues)) {
                return finishFailed(result, start, callback);
            }

            generatedDir.mkdirs();
            File rJavaFile = new File(generatedDir, "R.java");
            String existingR = rJavaFile.exists() ? FileUtils.readText(rJavaFile) : "";
            if (!compiledRes.rJavaSource.equals(existingR)) {
                FileUtils.writeText(rJavaFile, compiledRes.rJavaSource);
            }
            logs.add("[R.java] Ready for " + config.getPackageName());

            // Stage 5: Java Compilation (with incremental fingerprint caching)
            if (checkCancelled(token, result, start, callback)) return result;
            List<File> javaFiles = new ArrayList<>();
            collectJavaFiles(new File(projectDir, "app/src/main/java"), javaFiles);
            Collections.sort(javaFiles);
            javaFiles.add(rJavaFile);

            String javaTarget = config.getJavaLanguageLevel();
            if (javaTarget == null || javaTarget.isEmpty()) {
                javaTarget = IdePreferences.getInstance(context).getJavaSourceTarget();
            }
            String javaFingerprint = computeFilesFingerprint(javaFiles,
                    javaTarget + "|" + config.getPackageName() + "|" + resolvedJars.size());
            nextCache.setProperty("javaFingerprint", javaFingerprint);

            boolean canReuseClasses = !forceRebuild
                    && javaFingerprint.equals(prevCache.getProperty("javaFingerprint"))
                    && hasFilesWithExt(classesDir, ".class");

            if (canReuseClasses) {
                cachedStages++;
                emitProgress(callback, 5, "Java Compilation", 58, "cached .class",
                        System.currentTimeMillis() - start, result.getErrorCount(), result.getWarningCount(),
                        "Java sources unchanged (incremental cache hit)",
                        "[BUILD] [5/9] Java Compilation skipped (incremental cache hit)", false);
            } else {
                emitProgress(callback, 5, "Java Compilation", 48,
                        javaFiles.isEmpty() ? "" : javaFiles.get(0).getName(),
                        System.currentTimeMillis() - start, result.getErrorCount(), result.getWarningCount(),
                        "Compiling Java sources with ECJ 3.12.3...",
                        "[BUILD] [5/9] Invoking Eclipse Java Compiler (ECJ 3.12.3)...", false);
                FileUtils.deleteRecursive(classesDir);
                classesDir.mkdirs();

                JavaCompilerEngine javaCompiler = new JavaCompilerEngine();
                boolean javaOk = javaCompiler.compile(context, javaFiles, classesDir, javaTarget,
                        resolvedJars, issues, logs, token,
                        (completed, total, taskName) -> {
                            int pct = 48 + Math.round((completed / (float) Math.max(1, total)) * 16f);
                            emitProgress(callback, 5, "Java Compilation", pct, taskName,
                                    System.currentTimeMillis() - start, result.getErrorCount(), result.getWarningCount(),
                                    "ECJ: " + taskName, null, false);
                        });
                if (checkCancelled(token, result, start, callback)) return result;
                if (!javaOk || hasErrors(issues)) {
                    for (String l : logs) {
                        if (callback != null && (l.startsWith("[ECJ") || l.contains("ERROR"))) {
                            callback.onLog(l, l.contains("ERROR"));
                        }
                    }
                    return finishFailed(result, start, callback);
                }
            }

            // Stage 6: DEX Generation (with incremental fingerprint caching)
            if (checkCancelled(token, result, start, callback)) return result;
            intermediatesDir.mkdirs();
            File dexFile = new File(intermediatesDir, "classes.dex");

            List<File> classFiles = new ArrayList<>();
            collectFilesByExt(classesDir, ".class", classFiles);
            Collections.sort(classFiles);
            String dexFingerprint = computeFilesFingerprint(classFiles, config.getMinSdk() + "|" + resolvedJars.size());
            nextCache.setProperty("dexFingerprint", dexFingerprint);

            boolean canReuseDex = !forceRebuild
                    && dexFingerprint.equals(prevCache.getProperty("dexFingerprint"))
                    && dexFile.exists() && dexFile.length() > 100;

            if (canReuseDex) {
                cachedStages++;
                emitProgress(callback, 6, "DEX Generation", 74, "classes.dex",
                        System.currentTimeMillis() - start, result.getErrorCount(), result.getWarningCount(),
                        "Bytecode unchanged (reusing classes.dex)",
                        "[BUILD] [6/9] DEX Generation skipped (incremental cache hit)", false);
            } else {
                emitProgress(callback, 6, "DEX Generation", 68, "classes.dex",
                        System.currentTimeMillis() - start, result.getErrorCount(), result.getWarningCount(),
                        "Translating .class bytecode to Dalvik DEX...",
                        "[BUILD] [6/9] DEX Generation (Dalvik DX)...", false);
                DexCompilerEngine dexEngine = new DexCompilerEngine();
                boolean dexOk = dexEngine.compileToDex(classesDir, dexFile, config.getMinSdk(),
                        resolvedJars, issues, logs, token);
                if (checkCancelled(token, result, start, callback)) return result;
                if (!dexOk || hasErrors(issues)) {
                    return finishFailed(result, start, callback);
                }
            }

            // Stage 7: APK Packaging
            if (checkCancelled(token, result, start, callback)) return result;
            outputDir.mkdirs();
            String safeAppName = config.getName().replaceAll("[^a-zA-Z0-9_\\-]", "_");
            File unsignedApk = new File(intermediatesDir, safeAppName + "-unsigned.apk");
            File signedApk = new File(outputDir, safeAppName + "-" + (isRelease ? "release" : "debug") + ".apk");

            emitProgress(callback, 7, "APK Packaging", 82, unsignedApk.getName(),
                    System.currentTimeMillis() - start, result.getErrorCount(), result.getWarningCount(),
                    "Packaging manifest, resources.arsc, classes.dex & assets...",
                    "[BUILD] [7/9] APK Packaging (" + unsignedApk.getName() + ")...", false);

            KeystoreHelper.SigningIdentity identity;
            if (isRelease && customKeystore != null && customKeystore.exists()) {
                identity = KeystoreHelper.loadPkcs12(customKeystore, storePass, alias, keyPass);
            } else if (isRelease) {
                File defaultRel = KeystoreHelper.getDefaultReleaseKeystoreFile(context);
                if (!defaultRel.exists()) {
                    KeystoreHelper.createSelfSignedPkcs12(defaultRel, "droidforge", "release",
                            "droidforge", config.getAppName(), "DroidForge Studio", 3650);
                }
                identity = KeystoreHelper.loadPkcs12(defaultRel, "droidforge", "release", "droidforge");
            } else {
                File debugKs = KeystoreHelper.getDebugKeystoreFile(context);
                identity = KeystoreHelper.loadPkcs12(debugKs, "android", "androiddebugkey", "android");
            }

            // Stage 8: APK Signing
            emitProgress(callback, 8, "APK Signing", 90, signedApk.getName(),
                    System.currentTimeMillis() - start, result.getErrorCount(), result.getWarningCount(),
                    "Signing APK with v1 + v2 + v3 signature schemes...",
                    "[BUILD] [8/9] APK Signing (apksig v1+v2+v3)...", false);

            File assetsDir = new File(projectDir, "app/src/main/assets");
            ApkPackagerAndSigner packager = new ApkPackagerAndSigner();
            packager.packageAndSign(unsignedApk, signedApk, compiledRes, dexFile, assetsDir, identity, config.getMinSdk());
            token.beat();

            // Stage 9: APK Verification
            if (checkCancelled(token, result, start, callback)) return result;
            emitProgress(callback, 9, "APK Verification", 96, signedApk.getName(),
                    System.currentTimeMillis() - start, result.getErrorCount(), result.getWarningCount(),
                    "Verifying APK integrity and cryptographic signatures...",
                    "[BUILD] [9/9] APK Verification...", false);

            if (!verifyBuiltApk(signedApk, issues, logs)) {
                return finishFailed(result, start, callback);
            }

            // Persist incremental cache metadata
            cacheDir.mkdirs();
            try (FileOutputStream fos = new FileOutputStream(cachePropsFile)) {
                nextCache.store(fos, "DroidForge incremental build cache");
            } catch (Exception ignored) {}

            // Build Completed
            long dur = System.currentTimeMillis() - start;
            result.setSuccess(true);
            result.setVerified(true);
            result.setCachedStagesCount(cachedStages);
            result.setApkFile(signedApk);
            result.setDurationMs(dur);
            String warnText = result.getWarningCount() > 0 ? ", " + result.getWarningCount() + " warning(s)" : "";
            String cacheText = cachedStages > 0 ? ", " + cachedStages + " cached" : "";
            result.setSummaryMessage("BUILD SUCCESSFUL in " + dur + " ms ("
                    + FileUtils.formatBytes(signedApk.length()) + warnText + cacheText + ")");

            emitProgress(callback, 9, "Build Completed", 100, signedApk.getName(),
                    dur, result.getErrorCount(), result.getWarningCount(),
                    result.getSummaryMessage(),
                    "[BUILD] [9/9] " + result.getSummaryMessage() + "\n[APK] " + signedApk.getAbsolutePath(),
                    false);
            return result;
        } catch (Throwable ex) {
            if (token.isCancelled()) {
                checkCancelled(token, result, start, callback);
                return result;
            }
            String msg = ex.getMessage() != null ? ex.getMessage() : ex.getClass().getSimpleName();
            issues.add(new BuildIssue(
                    BuildIssue.Severity.ERROR,
                    BuildIssue.Category.BUILD_SYSTEM,
                    "BuildPipeline",
                    projectDir.getAbsolutePath(),
                    1, 1,
                    "Build failed: " + msg,
                    "Inspect build logs for detailed diagnostics."
            ));
            logs.add("[ERROR] " + msg);
            return finishFailed(result, start, callback);
        }
    }

    private boolean verifyBuiltApk(File apkFile, List<BuildIssue> issues, List<String> logs) {
        if (apkFile == null || !apkFile.exists() || apkFile.length() < 512) {
            issues.add(new BuildIssue(BuildIssue.Severity.ERROR, BuildIssue.Category.PACKAGING,
                    "APK Verification", apkFile != null ? apkFile.getAbsolutePath() : "",
                    1, 1, "Generated APK missing or empty",
                    "Check device storage space and retry build."));
            return false;
        }
        try (ZipFile zf = new ZipFile(apkFile)) {
            String[] required = {"AndroidManifest.xml", "resources.arsc", "classes.dex"};
            for (String req : required) {
                ZipEntry e = zf.getEntry(req);
                if (e == null || e.getSize() <= 0) {
                    issues.add(new BuildIssue(BuildIssue.Severity.ERROR, BuildIssue.Category.PACKAGING,
                            req, apkFile.getAbsolutePath(), 1, 1,
                            "APK verification failed: missing or empty " + req,
                            "Run Clean Project and Rebuild Project."));
                    return false;
                }
            }
        } catch (Exception e) {
            issues.add(new BuildIssue(BuildIssue.Severity.ERROR, BuildIssue.Category.PACKAGING,
                    apkFile.getName(), apkFile.getAbsolutePath(), 1, 1,
                    "APK archive corrupt: " + e.getMessage(),
                    "Rebuild project cleanly."));
            return false;
        }

        try {
            ApkVerifier.Result vRes = new ApkVerifier.Builder(apkFile).build().verify();
            if (!vRes.isVerified()) {
                issues.add(new BuildIssue(BuildIssue.Severity.ERROR, BuildIssue.Category.PACKAGING,
                        apkFile.getName(), apkFile.getAbsolutePath(), 1, 1,
                        "APK cryptographic signature verification failed",
                        "Verify keystore configuration in Project Settings or APK Manager."));
                return false;
            }
            logs.add("[VERIFY] Verified v1=" + vRes.isVerifiedUsingV1Scheme()
                    + ", v2=" + vRes.isVerifiedUsingV2Scheme()
                    + ", v3=" + vRes.isVerifiedUsingV3Scheme());
            return true;
        } catch (Exception e) {
            issues.add(new BuildIssue(BuildIssue.Severity.ERROR, BuildIssue.Category.PACKAGING,
                    apkFile.getName(), apkFile.getAbsolutePath(), 1, 1,
                    "APK verification exception: " + e.getMessage(),
                    "Check signing keystore and retry."));
            return false;
        }
    }

    private boolean checkCancelled(BuildCancellationToken token, BuildResult result, long start, BuildCallback callback) {
        if (!token.isCancelled()) return false;
        long dur = System.currentTimeMillis() - start;
        result.setSuccess(false);
        result.setCancelled(true);
        result.setTimedOut(token.isTimedOut());
        result.setDurationMs(dur);
        String msg = token.isTimedOut()
                ? "BUILD TIMED OUT: " + token.getReason()
                : "BUILD CANCELLED after " + dur + " ms";
        result.setSummaryMessage(msg);
        result.getLogs().add("[BUILD] " + msg);
        emitProgress(callback, 9, token.isTimedOut() ? "Build Timed Out" : "Build Cancelled",
                100, "", dur, result.getErrorCount(), result.getWarningCount(),
                msg, "[BUILD] " + msg, true);
        return true;
    }

    private BuildResult finishFailed(BuildResult result, long start, BuildCallback callback) {
        long dur = System.currentTimeMillis() - start;
        result.setSuccess(false);
        result.setDurationMs(dur);
        result.setSummaryMessage("BUILD FAILED with " + result.getErrorCount()
                + " error(s), " + result.getWarningCount() + " warning(s) in " + dur + " ms");
        emitProgress(callback, 9, "Build Failed", 100, "", dur,
                result.getErrorCount(), result.getWarningCount(),
                result.getSummaryMessage(), "[BUILD] " + result.getSummaryMessage(), true);
        return result;
    }

    private void validateProjectStructure(File projectDir, ProjectConfig config,
                                          List<BuildIssue> issues, List<String> logs) {
        if (!projectDir.exists() || !projectDir.isDirectory()) {
            issues.add(new BuildIssue(BuildIssue.Severity.ERROR, BuildIssue.Category.BUILD_SYSTEM,
                    "Project Root", projectDir.getAbsolutePath(), 1, 1,
                    "Project directory does not exist", "Open or create a valid project."));
            return;
        }
        File javaDir = new File(projectDir, "app/src/main/java");
        if (!javaDir.exists()) {
            issues.add(new BuildIssue(BuildIssue.Severity.ERROR, BuildIssue.Category.JAVA,
                    "java/", javaDir.getAbsolutePath(), 1, 1,
                    "Missing app/src/main/java directory", "Create Java source root directory."));
        }
        if (config.getPackageName() == null || !config.getPackageName().matches("[a-zA-Z_][a-zA-Z0-9_]*(\\.[a-zA-Z_][a-zA-Z0-9_]*)+")) {
            issues.add(new BuildIssue(BuildIssue.Severity.ERROR, BuildIssue.Category.SDK,
                    "Package Name", projectDir.getAbsolutePath(), 1, 1,
                    "Invalid package name: " + config.getPackageName(),
                    "Use reverse-domain notation such as com.example.myapp."));
        }
        logs.add("[VALIDATE] Project structure validated (" + config.getPackageName() + ")");
    }

    private void parseAndValidateGradle(File projectDir, ProjectConfig config,
                                        List<BuildIssue> issues, List<String> logs) {
        File appGradle = new File(projectDir, "app/build.gradle");
        if (!appGradle.exists()) {
            issues.add(new BuildIssue(
                    BuildIssue.Severity.WARNING,
                    BuildIssue.Category.GRADLE,
                    "build.gradle",
                    appGradle.getAbsolutePath(),
                    1, 1,
                    "app/build.gradle missing; using droidforge.json metadata",
                    "Generate a standard app/build.gradle from Project Config."
            ));
            return;
        }
        try {
            String text = FileUtils.readText(appGradle);
            Matcher mMin = Pattern.compile("minSdk\\s+(\\d+)").matcher(text);
            if (mMin.find()) config.setMinSdk(Integer.parseInt(mMin.group(1)));
            Matcher mTgt = Pattern.compile("targetSdk\\s+(\\d+)").matcher(text);
            if (mTgt.find()) config.setTargetSdk(Integer.parseInt(mTgt.group(1)));
            Matcher mVc = Pattern.compile("versionCode\\s+(\\d+)").matcher(text);
            if (mVc.find()) config.setVersionCode(Integer.parseInt(mVc.group(1)));
            Matcher mVn = Pattern.compile("versionName\\s+\"([^\"]+)\"").matcher(text);
            if (mVn.find()) config.setVersionName(mVn.group(1));

            if (config.getMinSdk() < 14 || config.getMinSdk() > config.getTargetSdk()) {
                issues.add(new BuildIssue(
                        BuildIssue.Severity.ERROR,
                        BuildIssue.Category.SDK,
                        "build.gradle",
                        appGradle.getAbsolutePath(),
                        1, 1,
                        "Invalid SDK range: minSdk (" + config.getMinSdk() + ") > targetSdk (" + config.getTargetSdk() + ")",
                        "Set minSdk <= targetSdk in Project Config or app/build.gradle."
                ));
            }
            logs.add("[GRADLE] Configured applicationId=" + config.getPackageName()
                    + " minSdk=" + config.getMinSdk() + " targetSdk=" + config.getTargetSdk());
        } catch (Exception e) {
            issues.add(new BuildIssue(
                    BuildIssue.Severity.ERROR,
                    BuildIssue.Category.GRADLE,
                    "build.gradle",
                    appGradle.getAbsolutePath(),
                    1, 1,
                    "Gradle parse error: " + e.getMessage(),
                    "Check syntax in app/build.gradle."
            ));
        }
    }

    private List<File> resolveDependencies(File projectDir, ProjectConfig config,
                                           List<BuildIssue> issues, List<String> logs) {
        List<File> resolved = new ArrayList<>();
        try {
            File sdkJar = new JavaCompilerEngine().ensureAndroidSdkJar(context);
            logs.add("[DEPS] Android SDK Bootclasspath resolved: " + sdkJar.getName()
                    + " (" + FileUtils.formatBytes(sdkJar.length()) + ")");
        } catch (Exception e) {
            issues.add(new BuildIssue(
                    BuildIssue.Severity.ERROR,
                    BuildIssue.Category.DEPENDENCY,
                    "android-36.jar",
                    projectDir.getAbsolutePath(),
                    1, 1,
                    "Android SDK stub JAR unavailable: " + e.getMessage(),
                    "Reinstall DroidForge Studio assets or check internal storage space."
            ));
            return resolved;
        }

        File libsDir = new File(projectDir, "app/libs");
        if (libsDir.exists() && libsDir.isDirectory()) {
            File[] jars = libsDir.listFiles();
            if (jars != null) {
                for (File jar : jars) {
                    if (jar.isFile() && jar.getName().endsWith(".jar")) {
                        resolved.add(jar);
                        logs.add("[DEPS] Linked local JAR: app/libs/" + jar.getName());
                    }
                }
            }
        }

        File appGradle = new File(projectDir, "app/build.gradle");
        List<String> declared = new ArrayList<>(config.getDependencies());
        if (appGradle.exists()) {
            try {
                String txt = FileUtils.readText(appGradle);
                Matcher m = Pattern.compile("implementation\\s+['\"]([^'\"]+)['\"]").matcher(txt);
                while (m.find()) {
                    String dep = m.group(1).trim();
                    if (!declared.contains(dep)) declared.add(dep);
                }
            } catch (Exception ignored) {}
        }

        for (String dep : declared) {
            if (dep.startsWith("local:") || dep.endsWith(".jar")) {
                String jarName = dep.replace("local:", "");
                File candidate = new File(projectDir, "app/libs/" + jarName);
                if (!candidate.exists()) candidate = new File(projectDir, jarName);
                if (candidate.exists()) {
                    if (!resolved.contains(candidate)) resolved.add(candidate);
                } else {
                    issues.add(new BuildIssue(
                            BuildIssue.Severity.ERROR,
                            BuildIssue.Category.DEPENDENCY,
                            "build.gradle",
                            appGradle.getAbsolutePath(),
                            1, 1,
                            "Missing local dependency: " + dep,
                            "Place the JAR file under app/libs/ or remove it from Project Configuration."
                    ));
                }
            } else {
                issues.add(new BuildIssue(
                        BuildIssue.Severity.WARNING,
                        BuildIssue.Category.DEPENDENCY,
                        "build.gradle",
                        appGradle.getAbsolutePath(),
                        1, 1,
                        "Remote coordinate '" + dep + "' not bundled in offline Android SDK build",
                        "Use Android SDK APIs directly or add compiled JARs into app/libs/."
                ));
            }
        }
        return resolved;
    }

    private String computeFilesFingerprint(List<File> files, String salt) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            md.update(salt.getBytes("UTF-8"));
            for (File f : files) {
                String entry = f.getAbsolutePath() + ":" + f.length() + ":" + f.lastModified() + "\n";
                md.update(entry.getBytes("UTF-8"));
            }
            byte[] dig = md.digest();
            StringBuilder sb = new StringBuilder();
            for (byte b : dig) sb.append(String.format("%02x", b));
            return sb.toString();
        } catch (Exception e) {
            return String.valueOf(System.nanoTime());
        }
    }

    private void collectJavaFiles(File dir, List<File> out) {
        collectFilesByExt(dir, ".java", out);
    }

    private void collectFilesByExt(File dir, String ext, List<File> out) {
        if (!dir.exists() || !dir.isDirectory()) return;
        File[] list = dir.listFiles();
        if (list == null) return;
        for (File f : list) {
            if (f.isDirectory()) collectFilesByExt(f, ext, out);
            else if (f.getName().endsWith(ext)) out.add(f);
        }
    }

    private boolean hasFilesWithExt(File dir, String ext) {
        if (!dir.exists() || !dir.isDirectory()) return false;
        File[] list = dir.listFiles();
        if (list == null) return false;
        for (File f : list) {
            if (f.isDirectory() && hasFilesWithExt(f, ext)) return true;
            if (f.isFile() && f.getName().endsWith(ext)) return true;
        }
        return false;
    }

    private boolean hasErrors(List<BuildIssue> issues) {
        for (BuildIssue i : issues) {
            if (i.getSeverity() == BuildIssue.Severity.ERROR) return true;
        }
        return false;
    }

    private void emitProgress(BuildCallback cb, int stageIndex, String stageName, int pct,
                              String currentFile, long elapsedMs, int errors, int warnings,
                              String detail, String logLine, boolean isError) {
        if (logLine != null) {
            if (isError) logManager.error(LogEntry.Source.BUILD, "Build", logLine);
            else logManager.info(LogEntry.Source.BUILD, "Build", logLine);
        }
        if (cb != null) {
            cb.onProgress(pct, "[" + stageIndex + "/" + BuildProgress.TOTAL_STAGES + "] " + stageName
                    + (currentFile != null && !currentFile.isEmpty() ? " • " + currentFile : ""));
            cb.onStageUpdate(new BuildProgress(stageIndex, stageName, pct, currentFile, elapsedMs, errors, warnings, detail));
            if (logLine != null) {
                cb.onLog(logLine, isError);
            }
        }
    }

    public static void saveBuildHistory(File projectDir, BuildResult result) {
        try {
            File histFile = new File(projectDir, "app/build/build_history.json");
            JSONArray arr = histFile.exists() ? new JSONArray(FileUtils.readText(histFile)) : new JSONArray();
            JSONObject obj = new JSONObject();
            obj.put("timestamp", result.getTimestamp());
            obj.put("buildType", result.getBuildType());
            obj.put("success", result.isSuccess());
            obj.put("cancelled", result.isCancelled());
            obj.put("verified", result.isVerified());
            obj.put("durationMs", result.getDurationMs());
            obj.put("summary", result.getSummaryMessage());
            obj.put("apkPath", result.getApkFile() != null ? result.getApkFile().getAbsolutePath() : "");
            arr.put(obj);
            FileUtils.writeText(histFile, arr.toString(2));
        } catch (Exception ignored) {}
    }

    public static List<String> loadBuildHistory(File projectDir) {
        List<String> items = new ArrayList<>();
        try {
            File histFile = new File(projectDir, "app/build/build_history.json");
            if (!histFile.exists()) return items;
            JSONArray arr = new JSONArray(FileUtils.readText(histFile));
            for (int i = arr.length() - 1; i >= 0; i--) {
                JSONObject o = arr.getJSONObject(i);
                String status = o.optBoolean("cancelled") ? "CANCELLED"
                        : (o.optBoolean("success") ? "SUCCESS" : "FAILED");
                String line = "[" + o.optString("buildType") + "] " + status + " • " + o.optString("summary");
                items.add(line);
            }
        } catch (Exception ignored) {}
        return items;
    }
}
