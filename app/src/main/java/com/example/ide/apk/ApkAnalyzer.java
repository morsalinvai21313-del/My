package com.example.ide.apk;

import android.content.Context;
import android.content.pm.ActivityInfo;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.os.Build;

import com.android.apksig.ApkVerifier;
import com.example.ide.model.ApkInfo;

import java.io.File;
import java.security.MessageDigest;
import java.security.cert.X509Certificate;
import java.util.Enumeration;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * Inspects generated .apk files using Android PackageManager, ZIP inspection,
 * and Google's apksig ApkVerifier for genuine signature and metadata extraction.
 */
public final class ApkAnalyzer {

    private ApkAnalyzer() {}

    public static ApkInfo analyze(Context context, File apkFile) {
        ApkInfo info = new ApkInfo();
        info.file = apkFile;
        info.fileName = apkFile.getName();
        info.fileSizeBytes = apkFile.length();

        try {
            PackageManager pm = context.getPackageManager();
            int flags = PackageManager.GET_ACTIVITIES | PackageManager.GET_PERMISSIONS;
            PackageInfo pi = pm.getPackageArchiveInfo(apkFile.getAbsolutePath(), flags);
            if (pi != null) {
                info.packageName = pi.packageName;
                info.versionName = pi.versionName;
                info.versionCode = Build.VERSION.SDK_INT >= Build.VERSION_CODES.P
                        ? pi.getLongVersionCode() : pi.versionCode;
                if (pi.applicationInfo != null) {
                    pi.applicationInfo.sourceDir = apkFile.getAbsolutePath();
                    pi.applicationInfo.publicSourceDir = apkFile.getAbsolutePath();
                    CharSequence lbl = pi.applicationInfo.loadLabel(pm);
                    info.appName = lbl != null ? lbl.toString() : pi.packageName;
                    info.targetSdk = pi.applicationInfo.targetSdkVersion;
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                        info.minSdk = pi.applicationInfo.minSdkVersion;
                    }
                }
                if (pi.activities != null) {
                    for (ActivityInfo ai : pi.activities) info.activities.add(ai.name);
                }
                if (pi.requestedPermissions != null) {
                    for (String p : pi.requestedPermissions) info.permissions.add(p);
                }
            }
        } catch (Exception ignored) {}

        try (ZipFile zf = new ZipFile(apkFile)) {
            int dex = 0;
            Enumeration<? extends ZipEntry> entries = zf.entries();
            while (entries.hasMoreElements()) {
                String n = entries.nextElement().getName();
                if (n.endsWith(".dex")) dex++;
            }
            info.dexCount = dex;
        } catch (Exception ignored) {}

        try {
            ApkVerifier verifier = new ApkVerifier.Builder(apkFile).build();
            ApkVerifier.Result res = verifier.verify();
            info.isSigned = res.isVerified();
            StringBuilder schemes = new StringBuilder();
            if (res.isVerifiedUsingV1Scheme()) schemes.append("v1 ");
            if (res.isVerifiedUsingV2Scheme()) schemes.append("v2 ");
            if (res.isVerifiedUsingV3Scheme()) schemes.append("v3");
            info.signatureScheme = schemes.toString().trim();
            if (!res.getSignerCertificates().isEmpty()) {
                X509Certificate cert = res.getSignerCertificates().get(0);
                info.signerSubject = cert.getSubjectX500Principal().getName();
                info.sha256Fingerprint = sha256Hex(cert.getEncoded());
            }
        } catch (Exception e) {
            info.signatureScheme = "Unverified";
        }
        return info;
    }

    private static String sha256Hex(byte[] bytes) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(bytes);
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < digest.length; i++) {
                if (i > 0) sb.append(':');
                sb.append(String.format(java.util.Locale.US, "%02X", digest[i]));
            }
            return sb.toString();
        } catch (Exception e) {
            return "";
        }
    }
}
