package com.example.ide.builder;

import android.content.Context;

import com.example.ide.model.BuildIssue;
import com.example.ide.project.FileUtils;

import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;
import org.xml.sax.InputSource;
import org.xml.sax.SAXParseException;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.StringReader;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import javax.xml.parsers.DocumentBuilder;
import javax.xml.parsers.DocumentBuilderFactory;

/**
 * Compiles Android project resources (res/values, res/layout, res/drawable, res/menu, res/anim, res/font)
 * into:
 * 1. Genuine R.java source file
 * 2. Genuine binary resources.arsc Resource Table
 * 3. Compiled binary XMLs for layouts, drawables, menus, animations, and AndroidManifest.xml
 */
public class ResourceCompiler {

    public interface StageListener {
        void onResourceFile(String stageName, String fileName);
        void onManifestPhase(String fileName);
    }

    public static class CompiledResources {
        public final Map<String, Integer> refMap = new LinkedHashMap<>();
        public final Map<String, byte[]> compiledFiles = new LinkedHashMap<>();
        public byte[] resourcesArsc;
        public byte[] compiledManifest;
        public String rJavaSource;
    }

    private static final int RES_TABLE_TYPE = 0x0002;
    private static final int RES_TABLE_PACKAGE_TYPE = 0x0200;
    private static final int RES_TABLE_TYPE_TYPE = 0x0201;
    private static final int RES_TABLE_TYPE_SPEC_TYPE = 0x0202;

    private static final int TYPE_STRING = 0x03;
    private static final int TYPE_INT_DEC = 0x10;
    private static final int TYPE_INT_COLOR_ARGB8 = 0x1c;

    private static class ResEntry {
        final String name;
        final int id;
        final int valueType;
        final int data;
        final String strValue;

        ResEntry(String name, int id, int valueType, int data, String strValue) {
            this.name = name;
            this.id = id;
            this.valueType = valueType;
            this.data = data;
            this.strValue = strValue;
        }
    }

    public CompiledResources compile(Context context, File projectDir, String packageName,
                                     int minSdk, int targetSdk, int versionCode, String versionName,
                                     List<BuildIssue> issues) throws Exception {
        return compile(context, projectDir, packageName, minSdk, targetSdk, versionCode, versionName, issues, null, null);
    }

    public CompiledResources compile(Context context, File projectDir, String packageName,
                                     int minSdk, int targetSdk, int versionCode, String versionName,
                                     List<BuildIssue> issues, BuildCancellationToken token,
                                     StageListener listener) throws Exception {
        CompiledResources out = new CompiledResources();
        File resDir = new File(projectDir, "app/src/main/res");

        Map<String, List<ResEntry>> types = new LinkedHashMap<>();
        String[] typeOrder = {"drawable", "layout", "anim", "menu", "color", "dimen", "string", "style", "id", "font", "mipmap"};
        for (String t : typeOrder) types.put(t, new ArrayList<>());

        List<String> globalStrings = new ArrayList<>();
        Map<String, Integer> globalStrIndex = new LinkedHashMap<>();

        // 1. Scan file-based resources (drawable, layout, anim, menu, font, mipmap)
        // typeIds MUST match 1-based index in typeOrder:
        // 1=drawable, 2=layout, 3=anim, 4=menu, 5=color, 6=dimen, 7=string, 8=style, 9=id, 10=font, 11=mipmap
        Map<File, String> xmlFilesToEncode = new LinkedHashMap<>();
        String[] folderNames = {"drawable", "layout", "anim", "menu", "font", "mipmap"};
        int[] typeIds = {0x01, 0x02, 0x03, 0x04, 0x0a, 0x0b};
        for (int i = 0; i < folderNames.length; i++) {
            if (token != null && token.isCancelled()) return out;
            if (token != null) token.beat();
            scanFileRes(resDir, folderNames[i], typeIds[i], types.get(folderNames[i]),
                    out.refMap, globalStrings, globalStrIndex, out.compiledFiles, xmlFilesToEncode);
        }

        // 2. Scan values XML (strings, colors, dimens, styles)
        File valuesDir = new File(resDir, "values");
        if (valuesDir.exists() && valuesDir.isDirectory()) {
            File[] files = valuesDir.listFiles();
            if (files != null) {
                for (File vf : files) {
                    if (token != null && token.isCancelled()) return out;
                    if (vf.getName().endsWith(".xml")) {
                        if (listener != null) listener.onResourceFile("Resource Processing", vf.getName());
                        parseValuesFile(vf, types, out.refMap, globalStrings, globalStrIndex, issues);
                    }
                }
            }
        }

        // 3. Extract @+id/... from layouts and menus
        Pattern idPattern = Pattern.compile("@\\+id/([A-Za-z0-9_]+)");
        List<String> discoveredIds = new ArrayList<>();
        for (File xmlFile : xmlFilesToEncode.keySet()) {
            if (token != null && token.isCancelled()) return out;
            String xml = FileUtils.readText(xmlFile);
            Matcher m = idPattern.matcher(xml);
            while (m.find()) {
                String idName = m.group(1);
                if (!discoveredIds.contains(idName)) discoveredIds.add(idName);
            }
        }
        List<ResEntry> idEntries = types.get("id");
        for (int i = 0; i < discoveredIds.size(); i++) {
            String name = discoveredIds.get(i);
            int resId = 0x7f090000 | i;
            idEntries.add(new ResEntry(name, resId, TYPE_INT_DEC, 0, null));
            out.refMap.put("@id/" + name, resId);
        }

        // 4. Encode all XML layouts/drawables/menus/anims into genuine binary XML
        for (Map.Entry<File, String> entry : xmlFilesToEncode.entrySet()) {
            if (token != null && token.isCancelled()) return out;
            if (token != null) token.beat();
            File xmlFile = entry.getKey();
            String zipPath = entry.getValue();
            if (listener != null) listener.onResourceFile("Resource Processing", xmlFile.getName());
            try {
                String content = FileUtils.readText(xmlFile);
                byte[] axml = BinaryXmlEncoder.encode(context, content, out.refMap, false, minSdk, targetSdk, versionCode, versionName);
                out.compiledFiles.put(zipPath, axml);
            } catch (Exception ex) {
                int line = 1;
                int col = 1;
                if (ex instanceof SAXParseException) {
                    SAXParseException spe = (SAXParseException) ex;
                    if (spe.getLineNumber() > 0) line = spe.getLineNumber();
                    if (spe.getColumnNumber() > 0) col = spe.getColumnNumber();
                }
                issues.add(new BuildIssue(
                        BuildIssue.Severity.ERROR,
                        BuildIssue.Category.XML,
                        xmlFile.getName(),
                        xmlFile.getAbsolutePath(),
                        line, col,
                        "XML parse error: " + ex.getMessage(),
                        "Ensure valid XML syntax and properly closed tags in " + xmlFile.getName()
                ));
            }
        }

        if (token != null && token.isCancelled()) return out;

        // 5. Encode AndroidManifest.xml into binary XML (Manifest Processing Stage)
        if (listener != null) listener.onManifestPhase("AndroidManifest.xml");
        File manifestFile = new File(projectDir, "app/src/main/AndroidManifest.xml");
        if (!manifestFile.exists()) manifestFile = new File(projectDir, "AndroidManifest.xml");
        if (!manifestFile.exists()) {
            issues.add(new BuildIssue(BuildIssue.Severity.ERROR, BuildIssue.Category.MANIFEST,
                    "AndroidManifest.xml", manifestFile.getAbsolutePath(), 1, 1,
                    "AndroidManifest.xml not found", "Every Android app requires AndroidManifest.xml."));
        } else {
            try {
                String manifestXml = FileUtils.readText(manifestFile);
                out.compiledManifest = BinaryXmlEncoder.encode(context, manifestXml, out.refMap, true,
                        minSdk, targetSdk, versionCode, versionName);
            } catch (Exception ex) {
                int line = 1;
                int col = 1;
                if (ex instanceof SAXParseException) {
                    SAXParseException spe = (SAXParseException) ex;
                    if (spe.getLineNumber() > 0) line = spe.getLineNumber();
                    if (spe.getColumnNumber() > 0) col = spe.getColumnNumber();
                }
                issues.add(new BuildIssue(BuildIssue.Severity.ERROR, BuildIssue.Category.MANIFEST,
                        "AndroidManifest.xml", manifestFile.getAbsolutePath(), line, col,
                        "Manifest XML error: " + ex.getMessage(),
                        "Check AndroidManifest.xml syntax and attribute declarations."));
            }
        }

        // 6. Generate R.java
        out.rJavaSource = generateRJava(packageName, types);

        // 7. Compile genuine binary resources.arsc
        out.resourcesArsc = buildResourcesArsc(packageName, types, globalStrings);

        return out;
    }

    private void scanFileRes(File resDir, String folderName, int typeId, List<ResEntry> entries,
                             Map<String, Integer> refMap, List<String> globalStrings,
                             Map<String, Integer> globalStrIdx, Map<String, byte[]> compiledFiles,
                             Map<File, String> xmlFilesToEncode) throws Exception {
        File dir = new File(resDir, folderName);
        if (!dir.exists() || !dir.isDirectory()) return;
        File[] files = dir.listFiles();
        if (files == null) return;
        java.util.Arrays.sort(files);
        for (File f : files) {
            if (!f.isFile()) continue;
            String fileName = f.getName();
            int dot = fileName.lastIndexOf('.');
            String resName = (dot > 0 ? fileName.substring(0, dot) : fileName).replaceAll("[^a-zA-Z0-9_]", "_");
            String zipPath = "res/" + folderName + "/" + fileName;
            int id = 0x7f000000 | (typeId << 16) | entries.size();
            int pathIdx = internGlobal(zipPath, globalStrings, globalStrIdx);
            entries.add(new ResEntry(resName, id, TYPE_STRING, pathIdx, zipPath));
            refMap.put("@" + folderName + "/" + resName, id);

            if (fileName.toLowerCase().endsWith(".xml")) {
                xmlFilesToEncode.put(f, zipPath);
            } else {
                compiledFiles.put(zipPath, FileUtils.readBytes(f));
            }
        }
    }

    private void parseValuesFile(File file, Map<String, List<ResEntry>> types,
                                 Map<String, Integer> refMap, List<String> globalStrings,
                                 Map<String, Integer> globalStrIdx, List<BuildIssue> issues) {
        try {
            String xml = FileUtils.readText(file);
            DocumentBuilderFactory dbf = DocumentBuilderFactory.newInstance();
            DocumentBuilder builder = dbf.newDocumentBuilder();
            builder.setErrorHandler(new org.xml.sax.helpers.DefaultHandler());
            Document doc = builder.parse(new InputSource(new StringReader(xml)));
            Element root = doc.getDocumentElement();
            NodeList children = root.getChildNodes();
            for (int i = 0; i < children.getLength(); i++) {
                if (!(children.item(i) instanceof Element)) continue;
                Element el = (Element) children.item(i);
                String tag = el.getTagName();
                String name = el.getAttribute("name");
                if (name.isEmpty()) continue;
                String text = el.getTextContent();

                if ("string".equals(tag)) {
                    List<ResEntry> list = types.get("string");
                    int id = 0x7f070000 | list.size();
                    int idx = internGlobal(text, globalStrings, globalStrIdx);
                    list.add(new ResEntry(name, id, TYPE_STRING, idx, text));
                    refMap.put("@string/" + name, id);
                } else if ("color".equals(tag)) {
                    List<ResEntry> list = types.get("color");
                    int id = 0x7f050000 | list.size();
                    int colorVal = 0xFF000000;
                    try { colorVal = android.graphics.Color.parseColor(text.trim()); } catch (Exception ignored) {}
                    list.add(new ResEntry(name, id, TYPE_INT_COLOR_ARGB8, colorVal, text));
                    refMap.put("@color/" + name, id);
                } else if ("dimen".equals(tag)) {
                    List<ResEntry> list = types.get("dimen");
                    int id = 0x7f060000 | list.size();
                    int idx = internGlobal(text.trim(), globalStrings, globalStrIdx);
                    list.add(new ResEntry(name, id, TYPE_STRING, idx, text.trim()));
                    refMap.put("@dimen/" + name, id);
                } else if ("style".equals(tag)) {
                    List<ResEntry> list = types.get("style");
                    int id = 0x7f080000 | list.size();
                    int idx = internGlobal(name, globalStrings, globalStrIdx);
                    list.add(new ResEntry(name.replace('.', '_'), id, TYPE_STRING, idx, name));
                    refMap.put("@style/" + name, id);
                }
            }
        } catch (Exception ex) {
            int line = 1;
            int col = 1;
            if (ex instanceof SAXParseException) {
                SAXParseException spe = (SAXParseException) ex;
                if (spe.getLineNumber() > 0) line = spe.getLineNumber();
                if (spe.getColumnNumber() > 0) col = spe.getColumnNumber();
            }
            issues.add(new BuildIssue(
                    BuildIssue.Severity.ERROR,
                    BuildIssue.Category.RESOURCE,
                    file.getName(),
                    file.getAbsolutePath(),
                    line, col,
                    "Failed parsing values XML: " + ex.getMessage(),
                    "Verify valid <resources> tags in " + file.getName()
            ));
        }
    }

    private int internGlobal(String s, List<String> list, Map<String, Integer> map) {
        if (s == null) s = "";
        Integer idx = map.get(s);
        if (idx != null) return idx;
        int n = list.size();
        map.put(s, n);
        list.add(s);
        return n;
    }

    private String generateRJava(String packageName, Map<String, List<ResEntry>> types) {
        StringBuilder sb = new StringBuilder();
        sb.append("/* AUTO-GENERATED FILE BY DROIDFORGE BUILD ENGINE. DO NOT MODIFY. */\n");
        sb.append("package ").append(packageName).append(";\n\n");
        sb.append("public final class R {\n");
        for (Map.Entry<String, List<ResEntry>> e : types.entrySet()) {
            if (e.getValue().isEmpty()) continue;
            sb.append("    public static final class ").append(e.getKey()).append(" {\n");
            for (ResEntry item : e.getValue()) {
                sb.append("        public static final int ").append(item.name)
                        .append(" = 0x").append(Integer.toHexString(item.id)).append(";\n");
            }
            sb.append("    }\n");
        }
        sb.append("}\n");
        return sb.toString();
    }

    private byte[] buildResourcesArsc(String packageName, Map<String, List<ResEntry>> types,
                                      List<String> globalStrings) throws Exception {
        byte[] globalPool = BinaryXmlEncoder.buildStringPool(globalStrings);

        List<String> typeNames = new ArrayList<>();
        List<String> keyNames = new ArrayList<>();
        Map<String, Integer> keyMap = new LinkedHashMap<>();

        List<String> activeTypes = new ArrayList<>();
        for (Map.Entry<String, List<ResEntry>> e : types.entrySet()) {
            activeTypes.add(e.getKey());
            typeNames.add(e.getKey());
            for (ResEntry entry : e.getValue()) {
                if (!keyMap.containsKey(entry.name)) {
                    keyMap.put(entry.name, keyNames.size());
                    keyNames.add(entry.name);
                }
            }
        }

        byte[] typeStringsPool = BinaryXmlEncoder.buildStringPool(typeNames);
        byte[] keyStringsPool = BinaryXmlEncoder.buildStringPool(keyNames);

        ByteArrayOutputStream typesChunks = new ByteArrayOutputStream();
        int typeIndex = 1;
        for (String typeName : activeTypes) {
            List<ResEntry> entries = types.get(typeName);
            if (!entries.isEmpty()) {
                typesChunks.write(buildTypeSpecChunk(typeIndex, entries.size()));
                typesChunks.write(buildTypeChunk(typeIndex, entries, keyMap));
            }
            typeIndex++;
        }
        byte[] typeBytes = typesChunks.toByteArray();

        int pkgHeaderSize = 288;
        int typeStringsOffset = pkgHeaderSize;
        int keyStringsOffset = typeStringsOffset + typeStringsPool.length;
        int pkgTotalSize = pkgHeaderSize + typeStringsPool.length + keyStringsPool.length + typeBytes.length;

        ByteBuffer pkg = ByteBuffer.allocate(pkgTotalSize).order(ByteOrder.LITTLE_ENDIAN);
        pkg.putShort((short) RES_TABLE_PACKAGE_TYPE);
        pkg.putShort((short) pkgHeaderSize);
        pkg.putInt(pkgTotalSize);
        pkg.putInt(0x7f);
        byte[] pkgChars = packageName.getBytes(java.nio.charset.StandardCharsets.UTF_16LE);
        byte[] nameField = new byte[256];
        System.arraycopy(pkgChars, 0, nameField, 0, Math.min(pkgChars.length, 254));
        pkg.put(nameField);
        pkg.putInt(typeStringsOffset);
        pkg.putInt(typeNames.size());
        pkg.putInt(keyStringsOffset);
        pkg.putInt(keyNames.size());
        pkg.putInt(0);
        pkg.put(typeStringsPool);
        pkg.put(keyStringsPool);
        pkg.put(typeBytes);

        byte[] pkgBytes = pkg.array();
        int tableSize = 12 + globalPool.length + pkgBytes.length;
        ByteBuffer table = ByteBuffer.allocate(tableSize).order(ByteOrder.LITTLE_ENDIAN);
        table.putShort((short) RES_TABLE_TYPE);
        table.putShort((short) 12);
        table.putInt(tableSize);
        table.putInt(1);
        table.put(globalPool);
        table.put(pkgBytes);
        return table.array();
    }

    private byte[] buildTypeSpecChunk(int typeId, int entryCount) {
        int size = 16 + entryCount * 4;
        ByteBuffer b = ByteBuffer.allocate(size).order(ByteOrder.LITTLE_ENDIAN);
        b.putShort((short) RES_TABLE_TYPE_SPEC_TYPE);
        b.putShort((short) 16);
        b.putInt(size);
        b.put((byte) typeId);
        b.put((byte) 0);
        b.putShort((short) 0);
        b.putInt(entryCount);
        for (int i = 0; i < entryCount; i++) b.putInt(0);
        return b.array();
    }

    private byte[] buildTypeChunk(int typeId, List<ResEntry> entries, Map<String, Integer> keyMap) {
        int count = entries.size();
        int headerSize = 84;
        int offsetsSize = count * 4;
        int entriesStart = headerSize + offsetsSize;
        int entrySize = 16;
        int totalSize = entriesStart + count * entrySize;

        ByteBuffer b = ByteBuffer.allocate(totalSize).order(ByteOrder.LITTLE_ENDIAN);
        b.putShort((short) RES_TABLE_TYPE_TYPE);
        b.putShort((short) headerSize);
        b.putInt(totalSize);
        b.put((byte) typeId);
        b.put((byte) 0);
        b.putShort((short) 0);
        b.putInt(count);
        b.putInt(entriesStart);
        b.putInt(64);
        b.put(new byte[60]);

        for (int i = 0; i < count; i++) {
            b.putInt(i * entrySize);
        }
        for (ResEntry e : entries) {
            b.putShort((short) 8);
            b.putShort((short) 0);
            b.putInt(keyMap.get(e.name));
            b.putShort((short) 8);
            b.put((byte) 0);
            b.put((byte) e.valueType);
            b.putInt(e.data);
        }
        return b.array();
    }
}
