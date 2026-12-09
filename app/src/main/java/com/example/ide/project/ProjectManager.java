package com.example.ide.project;

import android.content.Context;

import com.example.ide.model.ProjectConfig;
import com.example.ide.model.ProjectTemplate;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Manages Android Studio-structured projects:
 * validation, creation from 8 buildable templates, opening external directories,
 * safe ZIP import/export, renaming, duplicating, deleting, stats, and config updates.
 */
public class ProjectManager {

    public static final String CONFIG_FILE = "droidforge.json";
    private static final Pattern PKG_PATTERN = Pattern.compile(
            "^[a-zA-Z_][a-zA-Z0-9_]*(\\.[a-zA-Z_][a-zA-Z0-9_]*)+$");
    private static final Set<String> JAVA_KEYWORDS = new HashSet<>(Arrays.asList(
            "abstract", "assert", "boolean", "break", "byte", "case", "catch", "char", "class",
            "const", "continue", "default", "do", "double", "else", "enum", "extends", "final",
            "finally", "float", "for", "goto", "if", "implements", "import", "instanceof", "int",
            "interface", "long", "native", "new", "package", "private", "protected", "public",
            "return", "short", "static", "strictfp", "super", "switch", "synchronized", "this",
            "throw", "throws", "transient", "try", "void", "volatile", "while", "true", "false", "null"
    ));

    private final Context context;
    private final File projectsRoot;

    public ProjectManager(Context context) {
        this.context = context.getApplicationContext();
        this.projectsRoot = new File(this.context.getFilesDir(), "projects");
        if (!projectsRoot.exists()) {
            projectsRoot.mkdirs();
        }
    }

    public File getProjectsRoot() {
        return projectsRoot;
    }

    public static boolean isValidPackageName(String pkg) {
        if (pkg == null) return false;
        String trimmed = pkg.trim();
        if (!PKG_PATTERN.matcher(trimmed).matches()) return false;
        String[] parts = trimmed.split("\\.");
        for (String p : parts) {
            if (JAVA_KEYWORDS.contains(p)) return false;
        }
        return true;
    }

    public static String validateProjectInputs(String appName, String projectName, String packageName,
                                               File targetDir, int minSdk, int targetSdk, int versionCode,
                                               String versionName) {
        if (appName == null || appName.trim().isEmpty()) {
            return "Application Name cannot be empty.";
        }
        if (projectName == null || projectName.trim().isEmpty()) {
            return "Project Name cannot be empty.";
        }
        if (!isValidPackageName(packageName)) {
            return "Invalid Package Name. Use reverse-domain Java identifiers (e.g. com.example.myapp) without reserved keywords.";
        }
        if (targetDir == null) {
            return "Save Location cannot be empty.";
        }
        if (targetDir.exists()) {
            File[] children = targetDir.listFiles();
            if (children != null && children.length > 0) {
                return "Project directory already exists and is not empty: " + targetDir.getName();
            }
        }
        if (versionCode < 1) {
            return "Version Code must be at least 1.";
        }
        if (versionName == null || versionName.trim().isEmpty()) {
            return "Version Name cannot be empty.";
        }
        if (minSdk < 14 || minSdk > 36) {
            return "Minimum SDK must be between API 14 and 36.";
        }
        if (targetSdk < minSdk || targetSdk > 36) {
            return "Target SDK must be >= Minimum SDK (" + minSdk + ") and <= 36.";
        }
        return null;
    }

    /**
     * Checks whether an arbitrary directory represents a valid Android project structure.
     * Returns null when valid, or a descriptive user-facing error message when invalid.
     */
    public static String validateAndroidProjectDirectory(File dir) {
        if (dir == null || !dir.exists() || !dir.isDirectory()) {
            return "Selected path does not exist or is not a folder.";
        }
        File manifestStd = new File(dir, "app/src/main/AndroidManifest.xml");
        File manifestFlat = new File(dir, "AndroidManifest.xml");
        File manifestSrcMain = new File(dir, "src/main/AndroidManifest.xml");
        if (!manifestStd.exists() && !manifestFlat.exists() && !manifestSrcMain.exists()) {
            return "Not a valid Android project: missing AndroidManifest.xml (expected under app/src/main/ or root).";
        }
        File javaStd = new File(dir, "app/src/main/java");
        File javaSrcMain = new File(dir, "src/main/java");
        File javaFlat = new File(dir, "src");
        if (!containsJavaFiles(javaStd) && !containsJavaFiles(javaSrcMain) && !containsJavaFiles(javaFlat)) {
            return "Not a valid Android Java project: no .java source files found.";
        }
        return null;
    }

    private static boolean containsJavaFiles(File dir) {
        if (dir == null || !dir.exists() || !dir.isDirectory()) return false;
        File[] list = dir.listFiles();
        if (list == null) return false;
        for (File f : list) {
            if (f.isDirectory() && containsJavaFiles(f)) return true;
            if (f.isFile() && f.getName().endsWith(".java")) return true;
        }
        return false;
    }

    public List<ProjectConfig> listProjects() {
        List<ProjectConfig> list = new ArrayList<>();
        File[] dirs = projectsRoot.listFiles();
        if (dirs != null) {
            for (File dir : dirs) {
                if (dir.isDirectory()) {
                    ProjectConfig cfg = loadProjectConfig(dir);
                    if (cfg != null) {
                        list.add(cfg);
                    }
                }
            }
        }
        Collections.sort(list, Comparator.comparingLong(ProjectConfig::getLastOpenedAt).reversed());
        return list;
    }

    public ProjectConfig loadProjectConfig(File projectDir) {
        if (projectDir == null || !projectDir.exists()) return null;
        File cfgFile = new File(projectDir, CONFIG_FILE);
        if (cfgFile.exists()) {
            try {
                JSONObject json = new JSONObject(FileUtils.readText(cfgFile));
                ProjectConfig c = new ProjectConfig();
                c.setName(json.optString("name", projectDir.getName()));
                c.setPackageName(json.optString("packageName", "com.example.app"));
                c.setAppName(json.optString("appName", c.getName()));
                c.setVersionCode(json.optInt("versionCode", 1));
                c.setVersionName(json.optString("versionName", "1.0.0"));
                c.setMinSdk(json.optInt("minSdk", 24));
                c.setTargetSdk(json.optInt("targetSdk", 34));
                c.setCompileSdk(json.optInt("compileSdk", 36));
                c.setTemplateId(json.optString("templateId", ProjectTemplate.EMPTY_ACTIVITY.id));
                c.setJavaLanguageLevel(json.optString("javaLanguageLevel", "1.8"));
                c.setAppTheme(json.optString("appTheme", "@android:style/Theme.Material.Light.DarkActionBar"));
                c.setAppIconStyle(json.optString("appIconStyle", "cyber_blue"));
                c.setGenerateLauncherActivity(json.optBoolean("generateLauncherActivity", true));
                c.setGenerateBasicResources(json.optBoolean("generateBasicResources", true));
                c.setBuildType(json.optString("buildType", "debug"));
                c.setCreatedAt(json.optLong("createdAt", projectDir.lastModified()));
                c.setLastOpenedAt(json.optLong("lastOpenedAt", projectDir.lastModified()));
                c.setProjectPath(projectDir.getAbsolutePath());
                JSONArray deps = json.optJSONArray("dependencies");
                if (deps != null) {
                    List<String> list = new ArrayList<>();
                    for (int i = 0; i < deps.length(); i++) {
                        list.add(deps.getString(i));
                    }
                    c.setDependencies(list);
                }
                return c;
            } catch (Exception ignored) {}
        }
        File manifest = new File(projectDir, "app/src/main/AndroidManifest.xml");
        if (!manifest.exists()) manifest = new File(projectDir, "AndroidManifest.xml");
        if (manifest.exists()) {
            ProjectConfig c = new ProjectConfig();
            c.setName(projectDir.getName());
            c.setAppName(projectDir.getName());
            c.setPackageName(extractPackageFromManifest(manifest));
            c.setProjectPath(projectDir.getAbsolutePath());
            saveProjectConfig(c);
            return c;
        }
        return null;
    }

    private String extractPackageFromManifest(File manifest) {
        try {
            String xml = FileUtils.readText(manifest);
            Matcher m = Pattern.compile("package\\s*=\\s*\"([^\"]+)\"").matcher(xml);
            if (m.find()) return m.group(1);
        } catch (IOException ignored) {}
        return "com.example.imported";
    }

    public void saveProjectConfig(ProjectConfig config) {
        File dir = new File(config.getProjectPath());
        if (!dir.exists()) dir.mkdirs();
        try {
            JSONObject json = new JSONObject();
            json.put("name", config.getName());
            json.put("packageName", config.getPackageName());
            json.put("appName", config.getAppName());
            json.put("versionCode", config.getVersionCode());
            json.put("versionName", config.getVersionName());
            json.put("minSdk", config.getMinSdk());
            json.put("targetSdk", config.getTargetSdk());
            json.put("compileSdk", config.getCompileSdk());
            json.put("templateId", config.getTemplateId());
            json.put("javaLanguageLevel", config.getJavaLanguageLevel());
            json.put("appTheme", config.getAppTheme());
            json.put("appIconStyle", config.getAppIconStyle());
            json.put("generateLauncherActivity", config.isGenerateLauncherActivity());
            json.put("generateBasicResources", config.isGenerateBasicResources());
            json.put("buildType", config.getBuildType());
            json.put("createdAt", config.getCreatedAt());
            json.put("lastOpenedAt", config.getLastOpenedAt());
            JSONArray deps = new JSONArray();
            for (String d : config.getDependencies()) deps.put(d);
            json.put("dependencies", deps);
            FileUtils.writeText(new File(dir, CONFIG_FILE), json.toString(2));
        } catch (Exception ignored) {}
    }

    public void markProjectOpened(ProjectConfig config) {
        config.setLastOpenedAt(System.currentTimeMillis());
        saveProjectConfig(config);
    }

    public ProjectConfig createProject(String name, String packageName, ProjectTemplate template,
                                       int minSdk, int targetSdk, int versionCode, String versionName) throws IOException {
        File dir = uniqueProjectDir(sanitizeFolderName(name));
        ProjectConfig cfg = new ProjectConfig();
        cfg.setName(name.trim());
        cfg.setAppName(name.trim());
        cfg.setPackageName(packageName.trim());
        cfg.setMinSdk(minSdk);
        cfg.setTargetSdk(targetSdk);
        cfg.setCompileSdk(36);
        cfg.setVersionCode(versionCode);
        cfg.setVersionName(versionName);
        cfg.setTemplateId(template.id);
        cfg.setProjectPath(dir.getAbsolutePath());
        return createProject(cfg, template, dir);
    }

    public ProjectConfig createProject(ProjectConfig cfg, ProjectTemplate template, File targetDir) throws IOException {
        if (!targetDir.exists()) targetDir.mkdirs();
        cfg.setProjectPath(targetDir.getAbsolutePath());
        cfg.setTemplateId(template.id);
        scaffoldProjectFiles(targetDir, cfg, template);
        saveProjectConfig(cfg);
        return cfg;
    }

    private File uniqueProjectDir(String baseName) {
        File candidate = new File(projectsRoot, baseName);
        int idx = 2;
        while (candidate.exists()) {
            candidate = new File(projectsRoot, baseName + "_" + idx++);
        }
        return candidate;
    }

    public static String sanitizeFolderName(String name) {
        String s = name == null ? "" : name.trim().replaceAll("[^a-zA-Z0-9_\\-]", "_");
        return s.isEmpty() ? "AndroidApp" : s;
    }

    public void renameProject(ProjectConfig cfg, String newName) throws IOException {
        cfg.setName(newName.trim());
        cfg.setAppName(newName.trim());
        saveProjectConfig(cfg);
        updateStringsAppName(new File(cfg.getProjectPath()), newName.trim());
        updateSettingsGradleName(new File(cfg.getProjectPath()), newName.trim());
    }

    public ProjectConfig duplicateProject(ProjectConfig source, String newName) throws IOException {
        File srcDir = new File(source.getProjectPath());
        File dstDir = uniqueProjectDir(sanitizeFolderName(newName));
        FileUtils.copyDirectory(srcDir, dstDir);
        ProjectConfig copy = loadProjectConfig(dstDir);
        if (copy == null) copy = new ProjectConfig();
        copy.setName(newName.trim());
        copy.setAppName(newName.trim());
        copy.setProjectPath(dstDir.getAbsolutePath());
        copy.setCreatedAt(System.currentTimeMillis());
        copy.setLastOpenedAt(System.currentTimeMillis());
        saveProjectConfig(copy);
        updateStringsAppName(dstDir, newName.trim());
        return copy;
    }

    public boolean deleteProject(ProjectConfig cfg) {
        return FileUtils.deleteRecursive(new File(cfg.getProjectPath()));
    }

    public void exportProjectZip(ProjectConfig cfg, OutputStream out) throws IOException {
        FileUtils.zipDirectory(new File(cfg.getProjectPath()), out);
    }

    /**
     * Safely imports a ZIP archive, unwraps single nested root directory if present,
     * normalizes src/main layout if needed, and validates AndroidManifest.xml + Java files.
     */
    public ProjectConfig importProjectZip(InputStream in, String preferredName) throws IOException {
        File tempDir = uniqueProjectDir(sanitizeFolderName(preferredName));
        try {
            FileUtils.unzipToDirectory(in, tempDir);
            File[] children = tempDir.listFiles();
            if (children != null && children.length == 1 && children[0].isDirectory()) {
                File inner = children[0];
                File manifestInside = new File(inner, "app/src/main/AndroidManifest.xml");
                if (manifestInside.exists()
                        || new File(inner, "AndroidManifest.xml").exists()
                        || new File(inner, "src/main/AndroidManifest.xml").exists()) {
                    File flattened = uniqueProjectDir(sanitizeFolderName(inner.getName()));
                    FileUtils.copyDirectory(inner, flattened);
                    FileUtils.deleteRecursive(tempDir);
                    tempDir = flattened;
                }
            }
            normalizeImportedLayoutIfNeeded(tempDir);
            String err = validateAndroidProjectDirectory(tempDir);
            if (err != null) {
                FileUtils.deleteRecursive(tempDir);
                throw new IOException(err);
            }
            ProjectConfig cfg = loadProjectConfig(tempDir);
            if (cfg == null) {
                FileUtils.deleteRecursive(tempDir);
                throw new IOException("Could not initialize project configuration from archive.");
            }
            return cfg;
        } catch (IOException e) {
            FileUtils.deleteRecursive(tempDir);
            throw e;
        }
    }

    /**
     * Opens or imports an existing Android project folder from disk cleanly.
     */
    public ProjectConfig openExistingDirectory(File directory, boolean copyToWorkspace) throws IOException {
        String err = validateAndroidProjectDirectory(directory);
        if (err != null) {
            throw new IOException(err);
        }
        File targetDir = directory;
        if (copyToWorkspace && !directory.getAbsolutePath().startsWith(projectsRoot.getAbsolutePath())) {
            targetDir = uniqueProjectDir(sanitizeFolderName(directory.getName()));
            FileUtils.copyDirectory(directory, targetDir);
        }
        normalizeImportedLayoutIfNeeded(targetDir);
        ProjectConfig cfg = loadProjectConfig(targetDir);
        if (cfg == null) {
            throw new IOException("Unable to load AndroidManifest.xml metadata from " + directory.getName());
        }
        markProjectOpened(cfg);
        return cfg;
    }

    private void normalizeImportedLayoutIfNeeded(File root) throws IOException {
        File stdManifest = new File(root, "app/src/main/AndroidManifest.xml");
        if (!stdManifest.exists()) {
            File alt1 = new File(root, "src/main/AndroidManifest.xml");
            File alt2 = new File(root, "AndroidManifest.xml");
            if (alt1.exists()) {
                File stdMain = new File(root, "app/src/main");
                stdMain.mkdirs();
                FileUtils.copyDirectory(new File(root, "src/main"), stdMain);
            } else if (alt2.exists()) {
                File stdMain = new File(root, "app/src/main");
                stdMain.mkdirs();
                FileUtils.writeText(stdManifest, FileUtils.readText(alt2));
                File src = new File(root, "src");
                if (src.exists()) FileUtils.copyDirectory(src, new File(stdMain, "java"));
                File res = new File(root, "res");
                if (res.exists()) FileUtils.copyDirectory(res, new File(stdMain, "res"));
            }
        }
    }

    public void applyConfigurationUpdates(ProjectConfig cfg, String oldPackageName) throws IOException {
        File projectDir = new File(cfg.getProjectPath());
        saveProjectConfig(cfg);
        writeAppBuildGradle(projectDir, cfg);
        updateStringsAppName(projectDir, cfg.getAppName());
        updateSettingsGradleName(projectDir, cfg.getName());

        if (oldPackageName != null && !oldPackageName.equals(cfg.getPackageName())) {
            refactorPackage(projectDir, oldPackageName, cfg.getPackageName());
        } else {
            File manifest = getManifestFile(projectDir);
            if (manifest.exists()) {
                String xml = FileUtils.readText(manifest);
                xml = xml.replaceAll("package\\s*=\\s*\"[^\"]+\"", "package=\"" + cfg.getPackageName() + "\"");
                xml = xml.replaceAll("android:theme\\s*=\\s*\"[^\"]+\"",
                        "android:theme=\"" + Matcher.quoteReplacement(cfg.getAppTheme()) + "\"");
                FileUtils.writeText(manifest, xml);
            }
        }
        writeLauncherIconDrawable(new File(projectDir, "app/src/main/res/drawable"), cfg.getAppIconStyle());
    }

    private void refactorPackage(File projectDir, String oldPkg, String newPkg) throws IOException {
        File javaRoot = new File(projectDir, "app/src/main/java");
        File oldDir = new File(javaRoot, oldPkg.replace('.', '/'));
        File newDir = new File(javaRoot, newPkg.replace('.', '/'));
        if (oldDir.exists() && !oldDir.equals(newDir)) {
            refactorJavaDirRecursive(oldDir, newDir, oldPkg, newPkg);
        }
        File manifest = getManifestFile(projectDir);
        if (manifest.exists()) {
            String xml = FileUtils.readText(manifest);
            xml = xml.replace("package=\"" + oldPkg + "\"", "package=\"" + newPkg + "\"");
            FileUtils.writeText(manifest, xml);
        }
    }

    private void refactorJavaDirRecursive(File srcDir, File dstDir, String oldPkg, String newPkg) throws IOException {
        dstDir.mkdirs();
        File[] files = srcDir.listFiles();
        if (files == null) return;
        for (File f : files) {
            if (f.isDirectory()) {
                refactorJavaDirRecursive(f, new File(dstDir, f.getName()), oldPkg, newPkg);
            } else if (f.getName().endsWith(".java")) {
                String code = FileUtils.readText(f);
                code = code.replace("package " + oldPkg + ";", "package " + newPkg + ";");
                code = code.replace("import " + oldPkg + ".R;", "import " + newPkg + ".R;");
                FileUtils.writeText(new File(dstDir, f.getName()), code);
                f.delete();
            }
        }
    }

    public File getManifestFile(File projectDir) {
        File std = new File(projectDir, "app/src/main/AndroidManifest.xml");
        return std.exists() ? std : new File(projectDir, "AndroidManifest.xml");
    }

    public File getResDir(File projectDir) {
        return new File(projectDir, "app/src/main/res");
    }

    public File getJavaSrcDir(File projectDir) {
        return new File(projectDir, "app/src/main/java");
    }

    private void updateStringsAppName(File projectDir, String appName) throws IOException {
        File strings = new File(projectDir, "app/src/main/res/values/strings.xml");
        if (strings.exists()) {
            String xml = FileUtils.readText(strings);
            String escaped = appName.replace("&", "&amp;").replace("<", "&lt;");
            if (xml.contains("name=\"app_name\"")) {
                xml = xml.replaceAll("<string name=\"app_name\">[^<]*</string>",
                        "<string name=\"app_name\">" + Matcher.quoteReplacement(escaped) + "</string>");
            } else {
                xml = xml.replace("</resources>", "    <string name=\"app_name\">" + escaped + "</string>\n</resources>");
            }
            FileUtils.writeText(strings, xml);
        }
    }

    private void updateSettingsGradleName(File projectDir, String projectName) throws IOException {
        File settings = new File(projectDir, "settings.gradle");
        if (settings.exists()) {
            FileUtils.writeText(settings, "rootProject.name = \"" + projectName + "\"\ninclude ':app'\n");
        }
    }

    public static class ProjectStats {
        public int javaFiles;
        public int xmlFiles;
        public int drawableFiles;
        public int totalLines;
        public int builtApks;
        public long totalBytes;
    }

    public ProjectStats computeStats(File projectDir) {
        ProjectStats stats = new ProjectStats();
        scanStats(projectDir, stats);
        return stats;
    }

    private void scanStats(File f, ProjectStats stats) {
        if (f == null || !f.exists()) return;
        if (f.isDirectory()) {
            if (f.getName().equals("classes") || f.getName().equals("generated")) return;
            File[] list = f.listFiles();
            if (list != null) {
                for (File child : list) scanStats(child, stats);
            }
        } else {
            stats.totalBytes += f.length();
            String n = f.getName().toLowerCase();
            if (n.endsWith(".java")) {
                stats.javaFiles++;
                stats.totalLines += countLines(f);
            } else if (n.endsWith(".xml")) {
                stats.xmlFiles++;
                stats.totalLines += countLines(f);
            } else if (n.endsWith(".png") || n.endsWith(".jpg") || n.endsWith(".webp") || n.endsWith(".gif")) {
                stats.drawableFiles++;
            } else if (n.endsWith(".apk")) {
                stats.builtApks++;
            }
        }
    }

    private int countLines(File f) {
        try {
            String s = FileUtils.readText(f);
            if (s.isEmpty()) return 0;
            int lines = 1;
            for (int i = 0; i < s.length(); i++) {
                if (s.charAt(i) == '\n') lines++;
            }
            return lines;
        } catch (IOException e) {
            return 0;
        }
    }

    private void scaffoldProjectFiles(File root, ProjectConfig cfg, ProjectTemplate template) throws IOException {
        String pkgPath = cfg.getPackageName().replace('.', '/');
        File javaPkgDir = new File(root, "app/src/main/java/" + pkgPath);
        File resLayout = new File(root, "app/src/main/res/layout");
        File resValues = new File(root, "app/src/main/res/values");
        File resDrawable = new File(root, "app/src/main/res/drawable");
        File resMipmap = new File(root, "app/src/main/res/mipmap");
        File resAnim = new File(root, "app/src/main/res/anim");
        File resMenu = new File(root, "app/src/main/res/menu");
        javaPkgDir.mkdirs();
        resLayout.mkdirs();
        resValues.mkdirs();
        resDrawable.mkdirs();
        resMipmap.mkdirs();
        resAnim.mkdirs();
        resMenu.mkdirs();

        // Standard Gradle & config files
        FileUtils.writeText(new File(root, "settings.gradle"),
                "rootProject.name = \"" + cfg.getName() + "\"\ninclude ':app'\n");
        FileUtils.writeText(new File(root, "gradle.properties"),
                "org.gradle.jvmargs=-Xmx1024m -Dfile.encoding=UTF-8\nandroid.useAndroidX=false\n");
        FileUtils.writeText(new File(root, "build.gradle"),
                "// Top-level build file\n" +
                "buildscript {\n" +
                "    repositories {\n" +
                "        google()\n" +
                "        mavenCentral()\n" +
                "    }\n" +
                "}\n");
        FileUtils.writeText(new File(root, "app/proguard-rules.pro"),
                "-keep public class * extends android.app.Activity\n");
        writeAppBuildGradle(root, cfg);

        // Minimal required strings.xml even when basic resources toggle is off
        FileUtils.writeText(new File(resValues, "strings.xml"),
                "<?xml version=\"1.0\" encoding=\"utf-8\"?>\n" +
                "<resources>\n" +
                "    <string name=\"app_name\">" + escapeXml(cfg.getAppName()) + "</string>\n" +
                "    <string name=\"welcome_title\">Welcome to " + escapeXml(cfg.getAppName()) + "</string>\n" +
                "    <string name=\"action_settings\">Settings</string>\n" +
                "</resources>\n");

        if (cfg.isGenerateBasicResources()) {
            FileUtils.writeText(new File(resValues, "colors.xml"),
                    "<?xml version=\"1.0\" encoding=\"utf-8\"?>\n" +
                    "<resources>\n" +
                    "    <color name=\"colorPrimary\">#0284C7</color>\n" +
                    "    <color name=\"colorPrimaryDark\">#0369A1</color>\n" +
                    "    <color name=\"colorAccent\">#10B981</color>\n" +
                    "    <color name=\"backgroundLight\">#F8FAFC</color>\n" +
                    "    <color name=\"textPrimary\">#0F172A</color>\n" +
                    "</resources>\n");

            FileUtils.writeText(new File(resValues, "dimens.xml"),
                    "<?xml version=\"1.0\" encoding=\"utf-8\"?>\n" +
                    "<resources>\n" +
                    "    <dimen name=\"padding_screen\">16dp</dimen>\n" +
                    "    <dimen name=\"card_radius\">12dp</dimen>\n" +
                    "</resources>\n");

            FileUtils.writeText(new File(resValues, "styles.xml"),
                    "<?xml version=\"1.0\" encoding=\"utf-8\"?>\n" +
                    "<resources>\n" +
                    "    <style name=\"AppTheme\" parent=\"" + cfg.getAppTheme() + "\">\n" +
                    "    </style>\n" +
                    "</resources>\n");

            FileUtils.writeText(new File(resDrawable, "bg_card_rounded.xml"),
                    "<?xml version=\"1.0\" encoding=\"utf-8\"?>\n" +
                    "<shape xmlns:android=\"http://schemas.android.com/apk/res/android\"\n" +
                    "    android:shape=\"rectangle\">\n" +
                    "    <solid android:color=\"#FFFFFF\" />\n" +
                    "    <corners android:radius=\"12dp\" />\n" +
                    "    <stroke android:width=\"1dp\" android:color=\"#CBD5E1\" />\n" +
                    "</shape>\n");

            FileUtils.writeText(new File(resDrawable, "bg_fab_circle.xml"),
                    "<?xml version=\"1.0\" encoding=\"utf-8\"?>\n" +
                    "<shape xmlns:android=\"http://schemas.android.com/apk/res/android\"\n" +
                    "    android:shape=\"oval\">\n" +
                    "    <solid android:color=\"#0284C7\" />\n" +
                    "</shape>\n");

            FileUtils.writeText(new File(resAnim, "fade_in.xml"),
                    "<?xml version=\"1.0\" encoding=\"utf-8\"?>\n" +
                    "<alpha xmlns:android=\"http://schemas.android.com/apk/res/android\"\n" +
                    "    android:fromAlpha=\"0.0\"\n" +
                    "    android:toAlpha=\"1.0\"\n" +
                    "    android:duration=\"300\" />\n");

            FileUtils.writeText(new File(resMenu, "main_menu.xml"),
                    "<?xml version=\"1.0\" encoding=\"utf-8\"?>\n" +
                    "<menu xmlns:android=\"http://schemas.android.com/apk/res/android\">\n" +
                    "    <item\n" +
                    "        android:id=\"@+id/action_refresh\"\n" +
                    "        android:title=\"Refresh\" />\n" +
                    "</menu>\n");
        }

        writeLauncherIconDrawable(resDrawable, cfg.getAppIconStyle());
        writeLauncherIconDrawable(resMipmap, cfg.getAppIconStyle());

        String themeRef = cfg.getAppTheme();
        if (template == ProjectTemplate.FULLSCREEN_ACTIVITY) {
            themeRef = "@android:style/Theme.Material.NoActionBar.Fullscreen";
        }
        String intentFilterXml = cfg.isGenerateLauncherActivity()
                ? "            <intent-filter>\n" +
                  "                <action android:name=\"android.intent.action.MAIN\" />\n" +
                  "                <category android:name=\"android.intent.category.LAUNCHER\" />\n" +
                  "            </intent-filter>\n"
                : "";

        String manifest = "<?xml version=\"1.0\" encoding=\"utf-8\"?>\n" +
                "<manifest xmlns:android=\"http://schemas.android.com/apk/res/android\"\n" +
                "    package=\"" + cfg.getPackageName() + "\">\n\n" +
                "    <application\n" +
                "        android:allowBackup=\"true\"\n" +
                "        android:icon=\"@drawable/ic_launcher\"\n" +
                "        android:label=\"@string/app_name\"\n" +
                "        android:theme=\"" + themeRef + "\">\n\n" +
                "        <activity\n" +
                "            android:name=\".MainActivity\"\n" +
                "            android:exported=\"true\">\n" +
                intentFilterXml +
                "        </activity>\n" +
                "    </application>\n\n" +
                "</manifest>\n";
        FileUtils.writeText(new File(root, "app/src/main/AndroidManifest.xml"), manifest);

        writeTemplateSources(cfg, template, javaPkgDir, resLayout);
    }

    private void writeLauncherIconDrawable(File dir, String style) throws IOException {
        if (!dir.exists()) dir.mkdirs();
        String colorHex = "#0284C7";
        String strokeHex = "#38BDF8";
        if ("emerald_code".equals(style)) {
            colorHex = "#059669";
            strokeHex = "#34D399";
        } else if ("amber_forge".equals(style)) {
            colorHex = "#D97706";
            strokeHex = "#FBBF24";
        } else if ("crimson_studio".equals(style)) {
            colorHex = "#DC2626";
            strokeHex = "#F87171";
        }
        String iconXml = "<?xml version=\"1.0\" encoding=\"utf-8\"?>\n" +
                "<shape xmlns:android=\"http://schemas.android.com/apk/res/android\"\n" +
                "    android:shape=\"oval\">\n" +
                "    <solid android:color=\"" + colorHex + "\" />\n" +
                "    <stroke android:width=\"4dp\" android:color=\"" + strokeHex + "\" />\n" +
                "</shape>\n";
        FileUtils.writeText(new File(dir, "ic_launcher.xml"), iconXml);
    }

    private String escapeXml(String s) {
        return s == null ? "" : s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
    }

    private void writeAppBuildGradle(File root, ProjectConfig cfg) throws IOException {
        StringBuilder depsBlock = new StringBuilder();
        for (String dep : cfg.getDependencies()) {
            depsBlock.append("    implementation '").append(dep).append("'\n");
        }
        String javav = cfg.getJavaLanguageLevel();
        String gradle = "plugins {\n" +
                "    id 'com.android.application'\n" +
                "}\n\n" +
                "android {\n" +
                "    namespace '" + cfg.getPackageName() + "'\n" +
                "    compileSdk " + cfg.getCompileSdk() + "\n\n" +
                "    defaultConfig {\n" +
                "        applicationId \"" + cfg.getPackageName() + "\"\n" +
                "        minSdk " + cfg.getMinSdk() + "\n" +
                "        targetSdk " + cfg.getTargetSdk() + "\n" +
                "        versionCode " + cfg.getVersionCode() + "\n" +
                "        versionName \"" + cfg.getVersionName() + "\"\n" +
                "    }\n\n" +
                "    compileOptions {\n" +
                "        sourceCompatibility JavaVersion.VERSION_1_" + ("1.7".equals(javav) ? "7" : "8") + "\n" +
                "        targetCompatibility JavaVersion.VERSION_1_" + ("1.7".equals(javav) ? "7" : "8") + "\n" +
                "    }\n" +
                "}\n\n" +
                "dependencies {\n" +
                depsBlock +
                "}\n";
        FileUtils.writeText(new File(root, "app/build.gradle"), gradle);
    }

    private void writeTemplateSources(ProjectConfig cfg, ProjectTemplate template,
                                      File javaPkgDir, File resLayout) throws IOException {
        String pkg = cfg.getPackageName();
        String appNameEsc = escapeXml(cfg.getAppName());

        switch (template) {
            case BASIC_ACTIVITY:
                FileUtils.writeText(new File(resLayout, "activity_main.xml"),
                        "<?xml version=\"1.0\" encoding=\"utf-8\"?>\n" +
                        "<FrameLayout xmlns:android=\"http://schemas.android.com/apk/res/android\"\n" +
                        "    android:layout_width=\"match_parent\"\n" +
                        "    android:layout_height=\"match_parent\"\n" +
                        "    android:background=\"#F1F5F9\">\n\n" +
                        "    <LinearLayout\n" +
                        "        android:layout_width=\"match_parent\"\n" +
                        "        android:layout_height=\"match_parent\"\n" +
                        "        android:orientation=\"vertical\"\n" +
                        "        android:padding=\"20dp\">\n\n" +
                        "        <TextView\n" +
                        "            android:id=\"@+id/tvBasicTitle\"\n" +
                        "            android:layout_width=\"match_parent\"\n" +
                        "            android:layout_height=\"wrap_content\"\n" +
                        "            android:text=\"" + appNameEsc + "\"\n" +
                        "            android:textSize=\"24sp\"\n" +
                        "            android:textColor=\"#0F172A\"\n" +
                        "            android:paddingBottom=\"8dp\" />\n\n" +
                        "        <TextView\n" +
                        "            android:id=\"@+id/tvBasicStatus\"\n" +
                        "            android:layout_width=\"match_parent\"\n" +
                        "            android:layout_height=\"wrap_content\"\n" +
                        "            android:text=\"Tap + to increment counter (0)\"\n" +
                        "            android:textSize=\"16sp\"\n" +
                        "            android:textColor=\"#0284C7\"\n" +
                        "            android:background=\"#FFFFFF\"\n" +
                        "            android:padding=\"16dp\" />\n" +
                        "    </LinearLayout>\n\n" +
                        "    <Button\n" +
                        "        android:id=\"@+id/fabBasic\"\n" +
                        "        android:layout_width=\"56dp\"\n" +
                        "        android:layout_height=\"56dp\"\n" +
                        "        android:layout_gravity=\"bottom|end\"\n" +
                        "        android:layout_margin=\"20dp\"\n" +
                        "        android:text=\"+\"\n" +
                        "        android:textSize=\"22sp\"\n" +
                        "        android:textColor=\"#FFFFFF\"\n" +
                        "        android:background=\"#0284C7\" />\n" +
                        "</FrameLayout>\n");

                FileUtils.writeText(new File(javaPkgDir, "MainActivity.java"),
                        "package " + pkg + ";\n\n" +
                        "import android.app.Activity;\n" +
                        "import android.os.Bundle;\n" +
                        "import android.view.View;\n" +
                        "import android.widget.Button;\n" +
                        "import android.widget.TextView;\n" +
                        "import android.widget.Toast;\n\n" +
                        "public class MainActivity extends Activity {\n" +
                        "    private int actionCount = 0;\n\n" +
                        "    @Override\n" +
                        "    protected void onCreate(Bundle savedInstanceState) {\n" +
                        "        super.onCreate(savedInstanceState);\n" +
                        "        setContentView(R.layout.activity_main);\n\n" +
                        "        final TextView tvStatus = findViewById(R.id.tvBasicStatus);\n" +
                        "        Button fab = findViewById(R.id.fabBasic);\n" +
                        "        fab.setOnClickListener(new View.OnClickListener() {\n" +
                        "            @Override\n" +
                        "            public void onClick(View v) {\n" +
                        "                actionCount++;\n" +
                        "                tvStatus.setText(\"Actions triggered: \" + actionCount);\n" +
                        "                Toast.makeText(MainActivity.this, \"Action #\" + actionCount, Toast.LENGTH_SHORT).show();\n" +
                        "            }\n" +
                        "        });\n" +
                        "    }\n" +
                        "}\n");
                break;

            case FULLSCREEN_ACTIVITY:
                FileUtils.writeText(new File(resLayout, "activity_main.xml"),
                        "<?xml version=\"1.0\" encoding=\"utf-8\"?>\n" +
                        "<FrameLayout xmlns:android=\"http://schemas.android.com/apk/res/android\"\n" +
                        "    android:id=\"@+id/fullscreenRoot\"\n" +
                        "    android:layout_width=\"match_parent\"\n" +
                        "    android:layout_height=\"match_parent\"\n" +
                        "    android:background=\"#0B1120\">\n\n" +
                        "    <TextView\n" +
                        "        android:id=\"@+id/tvFullscreenContent\"\n" +
                        "        android:layout_width=\"wrap_content\"\n" +
                        "        android:layout_height=\"wrap_content\"\n" +
                        "        android:layout_gravity=\"center\"\n" +
                        "        android:text=\"" + appNameEsc + "\\nFullscreen Mode\"\n" +
                        "        android:gravity=\"center\"\n" +
                        "        android:textSize=\"26sp\"\n" +
                        "        android:textColor=\"#38BDF8\" />\n\n" +
                        "    <LinearLayout\n" +
                        "        android:id=\"@+id/fullscreenControls\"\n" +
                        "        android:layout_width=\"match_parent\"\n" +
                        "        android:layout_height=\"wrap_content\"\n" +
                        "        android:layout_gravity=\"bottom\"\n" +
                        "        android:padding=\"20dp\"\n" +
                        "        android:background=\"#CC0F172A\">\n\n" +
                        "        <Button\n" +
                        "            android:id=\"@+id/btnToggleOverlay\"\n" +
                        "            android:layout_width=\"match_parent\"\n" +
                        "            android:layout_height=\"wrap_content\"\n" +
                        "            android:text=\"Toggle Immersive Overlay\"\n" +
                        "            android:background=\"#0284C7\"\n" +
                        "            android:textColor=\"#FFFFFF\" />\n" +
                        "    </LinearLayout>\n" +
                        "</FrameLayout>\n");

                FileUtils.writeText(new File(javaPkgDir, "MainActivity.java"),
                        "package " + pkg + ";\n\n" +
                        "import android.app.Activity;\n" +
                        "import android.os.Bundle;\n" +
                        "import android.view.View;\n" +
                        "import android.widget.Button;\n" +
                        "import android.widget.LinearLayout;\n" +
                        "import android.widget.TextView;\n\n" +
                        "public class MainActivity extends Activity {\n" +
                        "    private boolean overlayVisible = true;\n\n" +
                        "    @Override\n" +
                        "    protected void onCreate(Bundle savedInstanceState) {\n" +
                        "        super.onCreate(savedInstanceState);\n" +
                        "        setContentView(R.layout.activity_main);\n\n" +
                        "        final LinearLayout controls = findViewById(R.id.fullscreenControls);\n" +
                        "        final TextView content = findViewById(R.id.tvFullscreenContent);\n" +
                        "        Button btnToggle = findViewById(R.id.btnToggleOverlay);\n\n" +
                        "        View.OnClickListener toggleListener = new View.OnClickListener() {\n" +
                        "            @Override\n" +
                        "            public void onClick(View v) {\n" +
                        "                overlayVisible = !overlayVisible;\n" +
                        "                controls.setVisibility(overlayVisible ? View.VISIBLE : View.GONE);\n" +
                        "            }\n" +
                        "        };\n" +
                        "        content.setOnClickListener(toggleListener);\n" +
                        "        btnToggle.setOnClickListener(toggleListener);\n" +
                        "    }\n" +
                        "}\n");
                break;

            case LOGIN_ACTIVITY:
                FileUtils.writeText(new File(resLayout, "activity_main.xml"),
                        "<?xml version=\"1.0\" encoding=\"utf-8\"?>\n" +
                        "<LinearLayout xmlns:android=\"http://schemas.android.com/apk/res/android\"\n" +
                        "    android:layout_width=\"match_parent\"\n" +
                        "    android:layout_height=\"match_parent\"\n" +
                        "    android:orientation=\"vertical\"\n" +
                        "    android:gravity=\"center_vertical\"\n" +
                        "    android:padding=\"24dp\"\n" +
                        "    android:background=\"#0F172A\">\n\n" +
                        "    <TextView\n" +
                        "        android:id=\"@+id/tvLoginHeader\"\n" +
                        "        android:layout_width=\"match_parent\"\n" +
                        "        android:layout_height=\"wrap_content\"\n" +
                        "        android:text=\"Sign In to " + appNameEsc + "\"\n" +
                        "        android:textSize=\"24sp\"\n" +
                        "        android:textColor=\"#F8FAFC\"\n" +
                        "        android:paddingBottom=\"20dp\" />\n\n" +
                        "    <EditText\n" +
                        "        android:id=\"@+id/etLoginEmail\"\n" +
                        "        android:layout_width=\"match_parent\"\n" +
                        "        android:layout_height=\"wrap_content\"\n" +
                        "        android:hint=\"Email address\"\n" +
                        "        android:textColor=\"#FFFFFF\"\n" +
                        "        android:textColorHint=\"#94A3B8\"\n" +
                        "        android:background=\"#1E293B\"\n" +
                        "        android:padding=\"14dp\"\n" +
                        "        android:layout_marginBottom=\"12dp\" />\n\n" +
                        "    <EditText\n" +
                        "        android:id=\"@+id/etLoginPassword\"\n" +
                        "        android:layout_width=\"match_parent\"\n" +
                        "        android:layout_height=\"wrap_content\"\n" +
                        "        android:hint=\"Password\"\n" +
                        "        android:inputType=\"textPassword\"\n" +
                        "        android:textColor=\"#FFFFFF\"\n" +
                        "        android:textColorHint=\"#94A3B8\"\n" +
                        "        android:background=\"#1E293B\"\n" +
                        "        android:padding=\"14dp\"\n" +
                        "        android:layout_marginBottom=\"16dp\" />\n\n" +
                        "    <Button\n" +
                        "        android:id=\"@+id/btnSignIn\"\n" +
                        "        android:layout_width=\"match_parent\"\n" +
                        "        android:layout_height=\"wrap_content\"\n" +
                        "        android:text=\"Sign In\"\n" +
                        "        android:background=\"#0284C7\"\n" +
                        "        android:textColor=\"#FFFFFF\"\n" +
                        "        android:padding=\"14dp\" />\n\n" +
                        "    <TextView\n" +
                        "        android:id=\"@+id/tvLoginMessage\"\n" +
                        "        android:layout_width=\"match_parent\"\n" +
                        "        android:layout_height=\"wrap_content\"\n" +
                        "        android:paddingTop=\"14dp\"\n" +
                        "        android:textColor=\"#34D399\"\n" +
                        "        android:textSize=\"14sp\" />\n" +
                        "</LinearLayout>\n");

                FileUtils.writeText(new File(javaPkgDir, "MainActivity.java"),
                        "package " + pkg + ";\n\n" +
                        "import android.app.Activity;\n" +
                        "import android.os.Bundle;\n" +
                        "import android.view.View;\n" +
                        "import android.widget.Button;\n" +
                        "import android.widget.EditText;\n" +
                        "import android.widget.TextView;\n\n" +
                        "public class MainActivity extends Activity {\n" +
                        "    @Override\n" +
                        "    protected void onCreate(Bundle savedInstanceState) {\n" +
                        "        super.onCreate(savedInstanceState);\n" +
                        "        setContentView(R.layout.activity_main);\n\n" +
                        "        final EditText etEmail = findViewById(R.id.etLoginEmail);\n" +
                        "        final EditText etPassword = findViewById(R.id.etLoginPassword);\n" +
                        "        final TextView tvMsg = findViewById(R.id.tvLoginMessage);\n" +
                        "        Button btnSignIn = findViewById(R.id.btnSignIn);\n\n" +
                        "        btnSignIn.setOnClickListener(new View.OnClickListener() {\n" +
                        "            @Override\n" +
                        "            public void onClick(View v) {\n" +
                        "                String email = etEmail.getText().toString().trim();\n" +
                        "                String pass = etPassword.getText().toString();\n" +
                        "                if (email.isEmpty() || !email.contains(\"@\")) {\n" +
                        "                    etEmail.setError(\"Enter a valid email\");\n" +
                        "                    return;\n" +
                        "                }\n" +
                        "                if (pass.length() < 6) {\n" +
                        "                    etPassword.setError(\"Minimum 6 characters\");\n" +
                        "                    return;\n" +
                        "                }\n" +
                        "                tvMsg.setText(\"Signed in as \" + email);\n" +
                        "            }\n" +
                        "        });\n" +
                        "    }\n" +
                        "}\n");
                break;

            case NAVIGATION_DRAWER:
                FileUtils.writeText(new File(resLayout, "activity_main.xml"),
                        "<?xml version=\"1.0\" encoding=\"utf-8\"?>\n" +
                        "<LinearLayout xmlns:android=\"http://schemas.android.com/apk/res/android\"\n" +
                        "    android:layout_width=\"match_parent\"\n" +
                        "    android:layout_height=\"match_parent\"\n" +
                        "    android:orientation=\"vertical\">\n\n" +
                        "    <LinearLayout\n" +
                        "        android:layout_width=\"match_parent\"\n" +
                        "        android:layout_height=\"56dp\"\n" +
                        "        android:background=\"#0F172A\"\n" +
                        "        android:gravity=\"center_vertical\"\n" +
                        "        android:padding=\"12dp\">\n\n" +
                        "        <Button\n" +
                        "            android:id=\"@+id/btnToggleDrawer\"\n" +
                        "            android:layout_width=\"wrap_content\"\n" +
                        "            android:layout_height=\"wrap_content\"\n" +
                        "            android:text=\"Menu\"\n" +
                        "            android:textColor=\"#FFFFFF\"\n" +
                        "            android:background=\"#1E293B\" />\n\n" +
                        "        <TextView\n" +
                        "            android:id=\"@+id/tvDrawerToolbarTitle\"\n" +
                        "            android:layout_width=\"wrap_content\"\n" +
                        "            android:layout_height=\"wrap_content\"\n" +
                        "            android:text=\"Home\"\n" +
                        "            android:textColor=\"#F8FAFC\"\n" +
                        "            android:textSize=\"18sp\"\n" +
                        "            android:paddingStart=\"16dp\" />\n" +
                        "    </LinearLayout>\n\n" +
                        "    <FrameLayout\n" +
                        "        android:layout_width=\"match_parent\"\n" +
                        "        android:layout_height=\"match_parent\">\n\n" +
                        "        <TextView\n" +
                        "            android:id=\"@+id/tvDrawerContent\"\n" +
                        "            android:layout_width=\"match_parent\"\n" +
                        "            android:layout_height=\"match_parent\"\n" +
                        "            android:gravity=\"center\"\n" +
                        "            android:text=\"Home Screen\"\n" +
                        "            android:textSize=\"22sp\"\n" +
                        "            android:textColor=\"#0F172A\"\n" +
                        "            android:background=\"#F8FAFC\" />\n\n" +
                        "        <LinearLayout\n" +
                        "            android:id=\"@+id/drawerPanel\"\n" +
                        "            android:layout_width=\"220dp\"\n" +
                        "            android:layout_height=\"match_parent\"\n" +
                        "            android:orientation=\"vertical\"\n" +
                        "            android:background=\"#1E293B\"\n" +
                        "            android:padding=\"16dp\"\n" +
                        "            android:visibility=\"gone\">\n\n" +
                        "            <Button\n" +
                        "                android:id=\"@+id/navHome\"\n" +
                        "                android:layout_width=\"match_parent\"\n" +
                        "                android:layout_height=\"wrap_content\"\n" +
                        "                android:text=\"Home\" />\n" +
                        "            <Button\n" +
                        "                android:id=\"@+id/navGallery\"\n" +
                        "                android:layout_width=\"match_parent\"\n" +
                        "                android:layout_height=\"wrap_content\"\n" +
                        "                android:text=\"Gallery\" />\n" +
                        "            <Button\n" +
                        "                android:id=\"@+id/navTools\"\n" +
                        "                android:layout_width=\"match_parent\"\n" +
                        "                android:layout_height=\"wrap_content\"\n" +
                        "                android:text=\"Tools\" />\n" +
                        "        </LinearLayout>\n" +
                        "    </FrameLayout>\n" +
                        "</LinearLayout>\n");

                FileUtils.writeText(new File(javaPkgDir, "MainActivity.java"),
                        "package " + pkg + ";\n\n" +
                        "import android.app.Activity;\n" +
                        "import android.os.Bundle;\n" +
                        "import android.view.View;\n" +
                        "import android.widget.Button;\n" +
                        "import android.widget.LinearLayout;\n" +
                        "import android.widget.TextView;\n\n" +
                        "public class MainActivity extends Activity {\n" +
                        "    private LinearLayout drawerPanel;\n" +
                        "    private TextView tvTitle;\n" +
                        "    private TextView tvContent;\n\n" +
                        "    @Override\n" +
                        "    protected void onCreate(Bundle savedInstanceState) {\n" +
                        "        super.onCreate(savedInstanceState);\n" +
                        "        setContentView(R.layout.activity_main);\n\n" +
                        "        drawerPanel = findViewById(R.id.drawerPanel);\n" +
                        "        tvTitle = findViewById(R.id.tvDrawerToolbarTitle);\n" +
                        "        tvContent = findViewById(R.id.tvDrawerContent);\n" +
                        "        Button btnMenu = findViewById(R.id.btnToggleDrawer);\n\n" +
                        "        btnMenu.setOnClickListener(new View.OnClickListener() {\n" +
                        "            @Override\n" +
                        "            public void onClick(View v) {\n" +
                        "                boolean open = drawerPanel.getVisibility() == View.VISIBLE;\n" +
                        "                drawerPanel.setVisibility(open ? View.GONE : View.VISIBLE);\n" +
                        "            }\n" +
                        "        });\n\n" +
                        "        bindNavItem(R.id.navHome, \"Home\", \"Home Dashboard View\");\n" +
                        "        bindNavItem(R.id.navGallery, \"Gallery\", \"Media & Assets Gallery\");\n" +
                        "        bindNavItem(R.id.navTools, \"Tools\", \"Developer Utilities\");\n" +
                        "    }\n\n" +
                        "    private void bindNavItem(int id, final String label, final String body) {\n" +
                        "        findViewById(id).setOnClickListener(new View.OnClickListener() {\n" +
                        "            @Override\n" +
                        "            public void onClick(View v) {\n" +
                        "                tvTitle.setText(label);\n" +
                        "                tvContent.setText(body);\n" +
                        "                drawerPanel.setVisibility(View.GONE);\n" +
                        "            }\n" +
                        "        });\n" +
                        "    }\n" +
                        "}\n");
                break;

            case BOTTOM_NAVIGATION:
                FileUtils.writeText(new File(resLayout, "activity_main.xml"),
                        "<?xml version=\"1.0\" encoding=\"utf-8\"?>\n" +
                        "<LinearLayout xmlns:android=\"http://schemas.android.com/apk/res/android\"\n" +
                        "    android:layout_width=\"match_parent\"\n" +
                        "    android:layout_height=\"match_parent\"\n" +
                        "    android:orientation=\"vertical\"\n" +
                        "    android:background=\"#F8FAFC\">\n\n" +
                        "    <TextView\n" +
                        "        android:id=\"@+id/tvBottomNavBody\"\n" +
                        "        android:layout_width=\"match_parent\"\n" +
                        "        android:layout_height=\"0dp\"\n" +
                        "        android:layout_weight=\"1\"\n" +
                        "        android:gravity=\"center\"\n" +
                        "        android:text=\"Home Tab\"\n" +
                        "        android:textSize=\"22sp\"\n" +
                        "        android:textColor=\"#0F172A\" />\n\n" +
                        "    <LinearLayout\n" +
                        "        android:layout_width=\"match_parent\"\n" +
                        "        android:layout_height=\"56dp\"\n" +
                        "        android:orientation=\"horizontal\"\n" +
                        "        android:background=\"#0F172A\">\n\n" +
                        "        <Button\n" +
                        "            android:id=\"@+id/tabHome\"\n" +
                        "            android:layout_width=\"0dp\"\n" +
                        "            android:layout_height=\"match_parent\"\n" +
                        "            android:layout_weight=\"1\"\n" +
                        "            android:text=\"Home\"\n" +
                        "            android:background=\"#0284C7\"\n" +
                        "            android:textColor=\"#FFFFFF\" />\n\n" +
                        "        <Button\n" +
                        "            android:id=\"@+id/tabDashboard\"\n" +
                        "            android:layout_width=\"0dp\"\n" +
                        "            android:layout_height=\"match_parent\"\n" +
                        "            android:layout_weight=\"1\"\n" +
                        "            android:text=\"Dashboard\"\n" +
                        "            android:background=\"#0F172A\"\n" +
                        "            android:textColor=\"#94A3B8\" />\n\n" +
                        "        <Button\n" +
                        "            android:id=\"@+id/tabAlerts\"\n" +
                        "            android:layout_width=\"0dp\"\n" +
                        "            android:layout_height=\"match_parent\"\n" +
                        "            android:layout_weight=\"1\"\n" +
                        "            android:text=\"Alerts\"\n" +
                        "            android:background=\"#0F172A\"\n" +
                        "            android:textColor=\"#94A3B8\" />\n" +
                        "    </LinearLayout>\n" +
                        "</LinearLayout>\n");

                FileUtils.writeText(new File(javaPkgDir, "MainActivity.java"),
                        "package " + pkg + ";\n\n" +
                        "import android.app.Activity;\n" +
                        "import android.graphics.Color;\n" +
                        "import android.os.Bundle;\n" +
                        "import android.view.View;\n" +
                        "import android.widget.Button;\n" +
                        "import android.widget.TextView;\n\n" +
                        "public class MainActivity extends Activity {\n" +
                        "    @Override\n" +
                        "    protected void onCreate(Bundle savedInstanceState) {\n" +
                        "        super.onCreate(savedInstanceState);\n" +
                        "        setContentView(R.layout.activity_main);\n\n" +
                        "        final TextView body = findViewById(R.id.tvBottomNavBody);\n" +
                        "        final Button b1 = findViewById(R.id.tabHome);\n" +
                        "        final Button b2 = findViewById(R.id.tabDashboard);\n" +
                        "        final Button b3 = findViewById(R.id.tabAlerts);\n\n" +
                        "        setTabClick(b1, \"Home Section\", body, b1, b2, b3);\n" +
                        "        setTabClick(b2, \"Dashboard Analytics\", body, b1, b2, b3);\n" +
                        "        setTabClick(b3, \"Notifications & Alerts\", body, b1, b2, b3);\n" +
                        "    }\n\n" +
                        "    private void setTabClick(final Button active, final String text, final TextView body,\n" +
                        "                             final Button b1, final Button b2, final Button b3) {\n" +
                        "        active.setOnClickListener(new View.OnClickListener() {\n" +
                        "            @Override\n" +
                        "            public void onClick(View v) {\n" +
                        "                body.setText(text);\n" +
                        "                b1.setBackgroundColor(Color.parseColor(\"#0F172A\"));\n" +
                        "                b2.setBackgroundColor(Color.parseColor(\"#0F172A\"));\n" +
                        "                b3.setBackgroundColor(Color.parseColor(\"#0F172A\"));\n" +
                        "                active.setBackgroundColor(Color.parseColor(\"#0284C7\"));\n" +
                        "            }\n" +
                        "        });\n" +
                        "    }\n" +
                        "}\n");
                break;

            case SETTINGS_ACTIVITY:
                FileUtils.writeText(new File(resLayout, "activity_main.xml"),
                        "<?xml version=\"1.0\" encoding=\"utf-8\"?>\n" +
                        "<LinearLayout xmlns:android=\"http://schemas.android.com/apk/res/android\"\n" +
                        "    android:layout_width=\"match_parent\"\n" +
                        "    android:layout_height=\"match_parent\"\n" +
                        "    android:orientation=\"vertical\"\n" +
                        "    android:padding=\"20dp\"\n" +
                        "    android:background=\"#F8FAFC\">\n\n" +
                        "    <TextView\n" +
                        "        android:layout_width=\"match_parent\"\n" +
                        "        android:layout_height=\"wrap_content\"\n" +
                        "        android:text=\"App Settings\"\n" +
                        "        android:textSize=\"24sp\"\n" +
                        "        android:textColor=\"#0F172A\"\n" +
                        "        android:paddingBottom=\"16dp\" />\n\n" +
                        "    <Switch\n" +
                        "        android:id=\"@+id/swNotifications\"\n" +
                        "        android:layout_width=\"match_parent\"\n" +
                        "        android:layout_height=\"wrap_content\"\n" +
                        "        android:text=\"Enable Notifications\"\n" +
                        "        android:paddingBottom=\"12dp\" />\n\n" +
                        "    <Switch\n" +
                        "        android:id=\"@+id/swAutoSync\"\n" +
                        "        android:layout_width=\"match_parent\"\n" +
                        "        android:layout_height=\"wrap_content\"\n" +
                        "        android:text=\"Background Auto-Sync\"\n" +
                        "        android:paddingBottom=\"16dp\" />\n\n" +
                        "    <TextView\n" +
                        "        android:id=\"@+id/tvSettingsState\"\n" +
                        "        android:layout_width=\"match_parent\"\n" +
                        "        android:layout_height=\"wrap_content\"\n" +
                        "        android:text=\"Preferences saved locally\"\n" +
                        "        android:textColor=\"#0284C7\"\n" +
                        "        android:textSize=\"14sp\" />\n" +
                        "</LinearLayout>\n");

                FileUtils.writeText(new File(javaPkgDir, "MainActivity.java"),
                        "package " + pkg + ";\n\n" +
                        "import android.app.Activity;\n" +
                        "import android.content.SharedPreferences;\n" +
                        "import android.os.Bundle;\n" +
                        "import android.widget.CompoundButton;\n" +
                        "import android.widget.Switch;\n" +
                        "import android.widget.TextView;\n\n" +
                        "public class MainActivity extends Activity {\n" +
                        "    @Override\n" +
                        "    protected void onCreate(Bundle savedInstanceState) {\n" +
                        "        super.onCreate(savedInstanceState);\n" +
                        "        setContentView(R.layout.activity_main);\n\n" +
                        "        final SharedPreferences prefs = getSharedPreferences(\"app_settings\", MODE_PRIVATE);\n" +
                        "        Switch swNotif = findViewById(R.id.swNotifications);\n" +
                        "        Switch swSync = findViewById(R.id.swAutoSync);\n" +
                        "        final TextView tvState = findViewById(R.id.tvSettingsState);\n\n" +
                        "        swNotif.setChecked(prefs.getBoolean(\"notif\", true));\n" +
                        "        swSync.setChecked(prefs.getBoolean(\"sync\", false));\n\n" +
                        "        CompoundButton.OnCheckedChangeListener listener = new CompoundButton.OnCheckedChangeListener() {\n" +
                        "            @Override\n" +
                        "            public void onCheckedChanged(CompoundButton buttonView, boolean isChecked) {\n" +
                        "                prefs.edit().putBoolean(buttonView.getId() == R.id.swNotifications ? \"notif\" : \"sync\", isChecked).apply();\n" +
                        "                tvState.setText(\"Saved: Notifications=\" + prefs.getBoolean(\"notif\", true));\n" +
                        "            }\n" +
                        "        };\n" +
                        "        swNotif.setOnCheckedChangeListener(listener);\n" +
                        "        swSync.setOnCheckedChangeListener(listener);\n" +
                        "    }\n" +
                        "}\n");
                break;

            case CUSTOM_PROJECT:
                FileUtils.writeText(new File(resLayout, "activity_main.xml"),
                        "<?xml version=\"1.0\" encoding=\"utf-8\"?>\n" +
                        "<LinearLayout xmlns:android=\"http://schemas.android.com/apk/res/android\"\n" +
                        "    android:layout_width=\"match_parent\"\n" +
                        "    android:layout_height=\"match_parent\"\n" +
                        "    android:orientation=\"vertical\"\n" +
                        "    android:gravity=\"center\"\n" +
                        "    android:padding=\"24dp\"\n" +
                        "    android:background=\"#0F172A\">\n\n" +
                        "    <TextView\n" +
                        "        android:id=\"@+id/tvCustomOutput\"\n" +
                        "        android:layout_width=\"match_parent\"\n" +
                        "        android:layout_height=\"wrap_content\"\n" +
                        "        android:text=\"" + appNameEsc + "\"\n" +
                        "        android:gravity=\"center\"\n" +
                        "        android:textSize=\"22sp\"\n" +
                        "        android:textColor=\"#38BDF8\"\n" +
                        "        android:paddingBottom=\"16dp\" />\n\n" +
                        "    <Button\n" +
                        "        android:id=\"@+id/btnRunHelper\"\n" +
                        "        android:layout_width=\"wrap_content\"\n" +
                        "        android:layout_height=\"wrap_content\"\n" +
                        "        android:text=\"Execute Custom Helper\"\n" +
                        "        android:background=\"#10B981\"\n" +
                        "        android:textColor=\"#FFFFFF\"\n" +
                        "        android:padding=\"12dp\" />\n" +
                        "</LinearLayout>\n");

                FileUtils.writeText(new File(javaPkgDir, "AppHelper.java"),
                        "package " + pkg + ";\n\n" +
                        "public class AppHelper {\n" +
                        "    public static String formatStatus(String appName, int runs) {\n" +
                        "        return appName + \" • Execution #\" + runs;\n" +
                        "    }\n" +
                        "}\n");

                FileUtils.writeText(new File(javaPkgDir, "MainActivity.java"),
                        "package " + pkg + ";\n\n" +
                        "import android.app.Activity;\n" +
                        "import android.os.Bundle;\n" +
                        "import android.view.View;\n" +
                        "import android.widget.Button;\n" +
                        "import android.widget.TextView;\n\n" +
                        "public class MainActivity extends Activity {\n" +
                        "    private int runCount = 0;\n\n" +
                        "    @Override\n" +
                        "    protected void onCreate(Bundle savedInstanceState) {\n" +
                        "        super.onCreate(savedInstanceState);\n" +
                        "        setContentView(R.layout.activity_main);\n\n" +
                        "        final TextView tvOut = findViewById(R.id.tvCustomOutput);\n" +
                        "        Button btn = findViewById(R.id.btnRunHelper);\n" +
                        "        btn.setOnClickListener(new View.OnClickListener() {\n" +
                        "            @Override\n" +
                        "            public void onClick(View v) {\n" +
                        "                runCount++;\n" +
                        "                tvOut.setText(AppHelper.formatStatus(\"" + cfg.getAppName().replace("\"", "") + "\", runCount));\n" +
                        "            }\n" +
                        "        });\n" +
                        "    }\n" +
                        "}\n");
                break;

            case EMPTY_ACTIVITY:
            default:
                FileUtils.writeText(new File(resLayout, "activity_main.xml"),
                        "<?xml version=\"1.0\" encoding=\"utf-8\"?>\n" +
                        "<LinearLayout xmlns:android=\"http://schemas.android.com/apk/res/android\"\n" +
                        "    android:layout_width=\"match_parent\"\n" +
                        "    android:layout_height=\"match_parent\"\n" +
                        "    android:orientation=\"vertical\"\n" +
                        "    android:gravity=\"center\"\n" +
                        "    android:padding=\"24dp\"\n" +
                        "    android:background=\"#F8FAFC\">\n\n" +
                        "    <TextView\n" +
                        "        android:id=\"@+id/tvGreeting\"\n" +
                        "        android:layout_width=\"wrap_content\"\n" +
                        "        android:layout_height=\"wrap_content\"\n" +
                        "        android:text=\"@string/welcome_title\"\n" +
                        "        android:textSize=\"22sp\"\n" +
                        "        android:textColor=\"#0F172A\"\n" +
                        "        android:paddingBottom=\"12dp\" />\n\n" +
                        "    <Button\n" +
                        "        android:id=\"@+id/btnAction\"\n" +
                        "        android:layout_width=\"wrap_content\"\n" +
                        "        android:layout_height=\"wrap_content\"\n" +
                        "        android:text=\"Tap Me\"\n" +
                        "        android:background=\"#0284C7\"\n" +
                        "        android:textColor=\"#FFFFFF\"\n" +
                        "        android:padding=\"12dp\" />\n\n" +
                        "</LinearLayout>\n");

                FileUtils.writeText(new File(javaPkgDir, "MainActivity.java"),
                        "package " + pkg + ";\n\n" +
                        "import android.app.Activity;\n" +
                        "import android.os.Bundle;\n" +
                        "import android.view.View;\n" +
                        "import android.widget.Button;\n" +
                        "import android.widget.TextView;\n" +
                        "import android.widget.Toast;\n\n" +
                        "public class MainActivity extends Activity {\n" +
                        "    @Override\n" +
                        "    protected void onCreate(Bundle savedInstanceState) {\n" +
                        "        super.onCreate(savedInstanceState);\n" +
                        "        setContentView(R.layout.activity_main);\n\n" +
                        "        final TextView tvGreeting = findViewById(R.id.tvGreeting);\n" +
                        "        Button btnAction = findViewById(R.id.btnAction);\n" +
                        "        btnAction.setOnClickListener(new View.OnClickListener() {\n" +
                        "            @Override\n" +
                        "            public void onClick(View v) {\n" +
                        "                tvGreeting.setText(\"Built with DroidForge IDE!\");\n" +
                        "                Toast.makeText(MainActivity.this, \"Hello from Java APK!\", Toast.LENGTH_SHORT).show();\n" +
                        "            }\n" +
                        "        });\n" +
                        "    }\n" +
                        "}\n");
                break;
        }
    }
}
