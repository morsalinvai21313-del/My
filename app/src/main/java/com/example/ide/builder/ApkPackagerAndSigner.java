package com.example.ide.builder;

import com.android.apksig.ApkSigner;
import com.example.ide.project.FileUtils;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.util.Collections;
import java.util.Map;
import java.util.zip.CRC32;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/**
 * Packages compiled AndroidManifest.xml, resources.arsc, classes.dex, res/, and assets/
 * into an unsigned APK and signs it with v1+v2+v3 APK Signature Schemes using Google apksig.
 */
public class ApkPackagerAndSigner {

    public void packageAndSign(File unsignedApk, File signedApk,
                               ResourceCompiler.CompiledResources resources,
                               File classesDex, File assetsDir,
                               KeystoreHelper.SigningIdentity signingIdentity,
                               int minSdk) throws Exception {
        if (unsignedApk.exists()) unsignedApk.delete();
        if (signedApk.exists()) signedApk.delete();

        CountingOutputStream cos = new CountingOutputStream(new FileOutputStream(unsignedApk));
        try (ZipOutputStream zos = new ZipOutputStream(cos)) {
            // 1. AndroidManifest.xml
            writeCompressedEntry(zos, "AndroidManifest.xml", resources.compiledManifest);

            // 2. resources.arsc (STORED uncompressed + 4-byte aligned per Android 11+ requirement)
            writeStoredEntryAligned(zos, cos, "resources.arsc", resources.resourcesArsc);

            // 3. classes.dex
            writeCompressedEntry(zos, "classes.dex", FileUtils.readBytes(classesDex));

            // 4. res/* files
            for (Map.Entry<String, byte[]> entry : resources.compiledFiles.entrySet()) {
                String path = entry.getKey();
                if (path.endsWith(".png") || path.endsWith(".jpg") || path.endsWith(".webp") || path.endsWith(".gif")) {
                    writeStoredEntryAligned(zos, cos, path, entry.getValue());
                } else {
                    writeCompressedEntry(zos, path, entry.getValue());
                }
            }

            // 5. Optional assets/ directory
            if (assetsDir != null && assetsDir.exists() && assetsDir.isDirectory()) {
                addAssetsRecursive(zos, assetsDir, assetsDir);
            }
        }

        ApkSigner.SignerConfig signerConfig = new ApkSigner.SignerConfig.Builder(
                "CERT",
                signingIdentity.privateKey,
                Collections.singletonList(signingIdentity.certificate)
        ).build();

        ApkSigner signer = new ApkSigner.Builder(Collections.singletonList(signerConfig))
                .setInputApk(unsignedApk)
                .setOutputApk(signedApk)
                .setMinSdkVersion(Math.max(24, minSdk))
                .setV1SigningEnabled(true)
                .setV2SigningEnabled(true)
                .setV3SigningEnabled(true)
                .build();
        signer.sign();
    }

    private static class CountingOutputStream extends java.io.FilterOutputStream {
        long count = 0;

        CountingOutputStream(java.io.OutputStream out) {
            super(out);
        }

        @Override
        public void write(int b) throws java.io.IOException {
            out.write(b);
            count++;
        }

        @Override
        public void write(byte[] b, int off, int len) throws java.io.IOException {
            out.write(b, off, len);
            count += len;
        }
    }

    private void addAssetsRecursive(ZipOutputStream zos, File baseDir, File current) throws Exception {
        File[] files = current.listFiles();
        if (files == null) return;
        for (File f : files) {
            if (f.isDirectory()) {
                addAssetsRecursive(zos, baseDir, f);
            } else {
                String rel = "assets/" + baseDir.toURI().relativize(f.toURI()).getPath();
                writeCompressedEntry(zos, rel, FileUtils.readBytes(f));
            }
        }
    }

    private void writeCompressedEntry(ZipOutputStream zos, String name, byte[] data) throws Exception {
        ZipEntry entry = new ZipEntry(name);
        entry.setMethod(ZipEntry.DEFLATED);
        zos.putNextEntry(entry);
        zos.write(data);
        zos.closeEntry();
    }

    private void writeStoredEntryAligned(ZipOutputStream zos, CountingOutputStream cos,
                                         String name, byte[] data) throws Exception {
        zos.flush();
        long localHeaderLen = 30L + name.getBytes(java.nio.charset.StandardCharsets.UTF_8).length;
        int mod = (int) ((cos.count + localHeaderLen) % 4L);
        int pad = (mod == 0) ? 0 : (4 - mod);

        ZipEntry entry = new ZipEntry(name);
        entry.setMethod(ZipEntry.STORED);
        entry.setSize(data.length);
        entry.setCompressedSize(data.length);
        CRC32 crc = new CRC32();
        crc.update(data);
        entry.setCrc(crc.getValue());
        if (pad > 0) {
            entry.setExtra(new byte[pad]);
        }
        zos.putNextEntry(entry);
        zos.write(data);
        zos.closeEntry();
    }
}
