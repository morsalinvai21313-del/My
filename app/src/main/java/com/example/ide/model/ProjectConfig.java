package com.example.ide.model;

import java.io.Serializable;
import java.util.ArrayList;
import java.util.List;

/**
 * Represents the complete configuration and metadata of an Android Studio-style project in DroidForge V3.
 */
public class ProjectConfig implements Serializable {
    private String name;
    private String packageName;
    private String appName;
    private int versionCode;
    private String versionName;
    private int minSdk;
    private int targetSdk;
    private int compileSdk;
    private String templateId;
    private String projectPath;
    private long createdAt;
    private long lastOpenedAt;
    private String javaLanguageLevel;
    private String appTheme;
    private String appIconStyle;
    private boolean generateLauncherActivity;
    private boolean generateBasicResources;
    private String buildType;
    private List<String> dependencies = new ArrayList<>();

    public ProjectConfig() {
        this.versionCode = 1;
        this.versionName = "1.0.0";
        this.minSdk = 24;
        this.targetSdk = 34;
        this.compileSdk = 36;
        this.templateId = "empty_activity";
        this.javaLanguageLevel = "1.8";
        this.appTheme = "@android:style/Theme.Material.Light.DarkActionBar";
        this.appIconStyle = "cyber_blue";
        this.generateLauncherActivity = true;
        this.generateBasicResources = true;
        this.buildType = "debug";
        long now = System.currentTimeMillis();
        this.createdAt = now;
        this.lastOpenedAt = now;
    }

    public String getName() { return name; }
    public void setName(String name) { this.name = name; }

    public String getPackageName() { return packageName; }
    public void setPackageName(String packageName) { this.packageName = packageName; }

    public String getAppName() { return appName; }
    public void setAppName(String appName) { this.appName = appName; }

    public int getVersionCode() { return versionCode; }
    public void setVersionCode(int versionCode) { this.versionCode = versionCode; }

    public String getVersionName() { return versionName; }
    public void setVersionName(String versionName) { this.versionName = versionName; }

    public int getMinSdk() { return minSdk; }
    public void setMinSdk(int minSdk) { this.minSdk = minSdk; }

    public int getTargetSdk() { return targetSdk; }
    public void setTargetSdk(int targetSdk) { this.targetSdk = targetSdk; }

    public int getCompileSdk() { return compileSdk; }
    public void setCompileSdk(int compileSdk) { this.compileSdk = compileSdk; }

    public String getTemplateId() { return templateId; }
    public void setTemplateId(String templateId) { this.templateId = templateId; }

    public String getProjectPath() { return projectPath; }
    public void setProjectPath(String projectPath) { this.projectPath = projectPath; }

    public long getCreatedAt() { return createdAt; }
    public void setCreatedAt(long createdAt) { this.createdAt = createdAt; }

    public long getLastOpenedAt() { return lastOpenedAt; }
    public void setLastOpenedAt(long lastOpenedAt) { this.lastOpenedAt = lastOpenedAt; }

    public String getJavaLanguageLevel() {
        return javaLanguageLevel != null && !javaLanguageLevel.isEmpty() ? javaLanguageLevel : "1.8";
    }
    public void setJavaLanguageLevel(String javaLanguageLevel) { this.javaLanguageLevel = javaLanguageLevel; }

    public String getAppTheme() {
        return appTheme != null && !appTheme.isEmpty() ? appTheme : "@android:style/Theme.Material.Light.DarkActionBar";
    }
    public void setAppTheme(String appTheme) { this.appTheme = appTheme; }

    public String getAppIconStyle() {
        return appIconStyle != null && !appIconStyle.isEmpty() ? appIconStyle : "cyber_blue";
    }
    public void setAppIconStyle(String appIconStyle) { this.appIconStyle = appIconStyle; }

    public boolean isGenerateLauncherActivity() { return generateLauncherActivity; }
    public void setGenerateLauncherActivity(boolean generateLauncherActivity) {
        this.generateLauncherActivity = generateLauncherActivity;
    }

    public boolean isGenerateBasicResources() { return generateBasicResources; }
    public void setGenerateBasicResources(boolean generateBasicResources) {
        this.generateBasicResources = generateBasicResources;
    }

    public String getBuildType() {
        return buildType != null && !buildType.isEmpty() ? buildType : "debug";
    }
    public void setBuildType(String buildType) { this.buildType = buildType; }

    public List<String> getDependencies() { return dependencies; }
    public void setDependencies(List<String> dependencies) {
        this.dependencies = dependencies != null ? dependencies : new ArrayList<>();
    }
}
