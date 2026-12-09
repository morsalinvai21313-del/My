package com.example.ide.model;

import java.io.File;
import java.util.ArrayList;
import java.util.List;

/**
 * Detailed metadata extracted from a built .apk file.
 */
public class ApkInfo {
    public File file;
    public String fileName;
    public String packageName;
    public String appName;
    public String versionName;
    public long versionCode;
    public int minSdk;
    public int targetSdk;
    public long fileSizeBytes;
    public boolean isSigned;
    public String signatureScheme;
    public String sha256Fingerprint;
    public String signerSubject;
    public int dexCount;
    public List<String> activities = new ArrayList<>();
    public List<String> permissions = new ArrayList<>();
}
