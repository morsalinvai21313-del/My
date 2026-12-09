package com.example.ide.builder;

import android.content.Context;

import com.example.ide.project.FileUtils;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.KeyStore;
import java.security.PrivateKey;
import java.security.SecureRandom;
import java.security.Signature;
import java.security.cert.Certificate;
import java.security.cert.CertificateFactory;
import java.security.cert.X509Certificate;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.TimeZone;

/**
 * Manages debug and custom release PKCS12 keystores for APK signing,
 * including a pure-Java ASN.1 DER X.509 v3 self-signed certificate generator.
 */
public final class KeystoreHelper {

    public static class SigningIdentity {
        public final PrivateKey privateKey;
        public final X509Certificate certificate;

        public SigningIdentity(PrivateKey privateKey, X509Certificate certificate) {
            this.privateKey = privateKey;
            this.certificate = certificate;
        }
    }

    private KeystoreHelper() {}

    public static File getDebugKeystoreFile(Context context) throws IOException {
        File ksDir = new File(context.getFilesDir(), "keystores");
        if (!ksDir.exists()) ksDir.mkdirs();
        File debugP12 = new File(ksDir, "debug.p12");
        if (!debugP12.exists() || debugP12.length() < 100) {
            try (InputStream in = context.getAssets().open("sdk/debug.p12");
                 FileOutputStream out = new FileOutputStream(debugP12)) {
                FileUtils.copyStream(in, out);
            }
        }
        return debugP12;
    }

    public static File getDefaultReleaseKeystoreFile(Context context) {
        File ksDir = new File(context.getFilesDir(), "keystores");
        if (!ksDir.exists()) ksDir.mkdirs();
        return new File(ksDir, "release.p12");
    }

    public static SigningIdentity loadPkcs12(File keystoreFile, String storePass,
                                             String alias, String keyPass) throws Exception {
        KeyStore ks = KeyStore.getInstance("PKCS12");
        try (FileInputStream fis = new FileInputStream(keystoreFile)) {
            ks.load(fis, storePass.toCharArray());
        }
        String targetAlias = alias;
        if (targetAlias == null || targetAlias.isEmpty()) {
            targetAlias = ks.aliases().nextElement();
        }
        PrivateKey key = (PrivateKey) ks.getKey(targetAlias, keyPass.toCharArray());
        X509Certificate cert = (X509Certificate) ks.getCertificate(targetAlias);
        return new SigningIdentity(key, cert);
    }

    public static void createSelfSignedPkcs12(File outFile, String storePass, String alias,
                                              String keyPass, String commonName, String org,
                                              int validityDays) throws Exception {
        KeyPairGenerator kpg = KeyPairGenerator.getInstance("RSA");
        kpg.initialize(2048, new SecureRandom());
        KeyPair kp = kpg.generateKeyPair();

        Date notBefore = new Date(System.currentTimeMillis() - 86_400_000L);
        Date notAfter = new Date(System.currentTimeMillis() + validityDays * 86_400_000L);
        byte[] certDer = buildSelfSignedX509Der(kp, commonName, org, notBefore, notAfter);

        CertificateFactory cf = CertificateFactory.getInstance("X.509");
        X509Certificate cert = (X509Certificate) cf.generateCertificate(new ByteArrayInputStream(certDer));

        KeyStore ks = KeyStore.getInstance("PKCS12");
        ks.load(null, null);
        ks.setKeyEntry(alias, kp.getPrivate(), keyPass.toCharArray(), new Certificate[]{cert});
        try (FileOutputStream fos = new FileOutputStream(outFile)) {
            ks.store(fos, storePass.toCharArray());
        }
    }

    /**
     * Pure-Java ASN.1 DER X.509 certificate generator (SHA256withRSA) requiring no sun.security APIs.
     */
    private static byte[] buildSelfSignedX509Der(KeyPair kp, String cn, String org,
                                                 Date notBefore, Date notAfter) throws Exception {
        byte[] serial = derInteger(BigInteger.valueOf(Math.abs(new SecureRandom().nextLong()) + 1));
        byte[] sigAlgId = derSeq(
                derOid(new int[]{1, 2, 840, 113549, 1, 1, 11}), // sha256WithRSAEncryption
                new byte[]{0x05, 0x00} // NULL
        );
        byte[] name = derSeq(
                derSet(derSeq(derOid(new int[]{2, 5, 4, 3}), derUtf8(cn != null && !cn.isEmpty() ? cn : "DroidForge Release"))),
                derSet(derSeq(derOid(new int[]{2, 5, 4, 10}), derUtf8(org != null && !org.isEmpty() ? org : "DroidForge")))
        );
        byte[] validity = derSeq(derUtcTime(notBefore), derUtcTime(notAfter));
        byte[] spki = kp.getPublic().getEncoded(); // already SubjectPublicKeyInfo DER

        byte[] version = derExplicit(0, derInteger(BigInteger.valueOf(2))); // v3
        byte[] tbs = derSeq(version, serial, sigAlgId, name, validity, name, spki);

        Signature sig = Signature.getInstance("SHA256withRSA");
        sig.initSign(kp.getPrivate());
        sig.update(tbs);
        byte[] sigBytes = sig.sign();

        byte[] sigBitString = derBitString(sigBytes);
        return derSeq(tbs, sigAlgId, sigBitString);
    }

    private static byte[] derSeq(byte[]... parts) throws IOException {
        return derTag(0x30, concat(parts));
    }

    private static byte[] derSet(byte[]... parts) throws IOException {
        return derTag(0x31, concat(parts));
    }

    private static byte[] derExplicit(int tagNo, byte[] inner) throws IOException {
        return derTag(0xA0 | tagNo, inner);
    }

    private static byte[] derInteger(BigInteger v) throws IOException {
        return derTag(0x02, v.toByteArray());
    }

    private static byte[] derUtf8(String s) throws IOException {
        return derTag(0x0C, s.getBytes(StandardCharsets.UTF_8));
    }

    private static byte[] derUtcTime(Date d) throws IOException {
        SimpleDateFormat fmt = new SimpleDateFormat("yyMMddHHmmss'Z'", Locale.US);
        fmt.setTimeZone(TimeZone.getTimeZone("UTC"));
        return derTag(0x17, fmt.format(d).getBytes(StandardCharsets.US_ASCII));
    }

    private static byte[] derBitString(byte[] bytes) throws IOException {
        byte[] wrapped = new byte[bytes.length + 1];
        wrapped[0] = 0; // unused bits
        System.arraycopy(bytes, 0, wrapped, 1, bytes.length);
        return derTag(0x03, wrapped);
    }

    private static byte[] derOid(int[] arcs) throws IOException {
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        bos.write(arcs[0] * 40 + arcs[1]);
        for (int i = 2; i < arcs.length; i++) {
            int val = arcs[i];
            if (val < 128) {
                bos.write(val);
            } else {
                byte[] tmp = new byte[5];
                int idx = 4;
                tmp[idx--] = (byte) (val & 0x7F);
                while ((val >>>= 7) > 0) {
                    tmp[idx--] = (byte) ((val & 0x7F) | 0x80);
                }
                bos.write(tmp, idx + 1, 4 - idx);
            }
        }
        return derTag(0x06, bos.toByteArray());
    }

    private static byte[] derTag(int tag, byte[] content) throws IOException {
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        bos.write(tag);
        int len = content.length;
        if (len < 128) {
            bos.write(len);
        } else if (len <= 0xFF) {
            bos.write(0x81);
            bos.write(len);
        } else if (len <= 0xFFFF) {
            bos.write(0x82);
            bos.write((len >> 8) & 0xFF);
            bos.write(len & 0xFF);
        } else {
            bos.write(0x83);
            bos.write((len >> 16) & 0xFF);
            bos.write((len >> 8) & 0xFF);
            bos.write(len & 0xFF);
        }
        bos.write(content);
        return bos.toByteArray();
    }

    private static byte[] concat(byte[]... parts) throws IOException {
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        for (byte[] p : parts) bos.write(p);
        return bos.toByteArray();
    }
}
