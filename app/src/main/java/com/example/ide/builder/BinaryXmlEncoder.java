package com.example.ide.builder;

import android.content.Context;

import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.NamedNodeMap;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;
import org.xml.sax.InputSource;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.StringReader;
import java.lang.reflect.Field;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import javax.xml.parsers.DocumentBuilderFactory;

/**
 * Pure-Java AAPT2-compatible Android Binary XML (AXML) encoder.
 * Converts AndroidManifest.xml, res/layout/*.xml, res/drawable/*.xml, res/menu/*.xml,
 * and res/anim/*.xml into genuine binary ResXMLTree chunks readable by Android's AssetManager.
 */
public final class BinaryXmlEncoder {

    private static final int RES_STRING_POOL_TYPE = 0x0001;
    private static final int RES_XML_TYPE = 0x0003;
    private static final int RES_XML_START_NAMESPACE_TYPE = 0x0100;
    private static final int RES_XML_END_NAMESPACE_TYPE = 0x0101;
    private static final int RES_XML_START_ELEMENT_TYPE = 0x0102;
    private static final int RES_XML_END_ELEMENT_TYPE = 0x0103;
    private static final int RES_XML_RESOURCE_MAP_TYPE = 0x0180;

    private static final int TYPE_REFERENCE = 0x01;
    private static final int TYPE_STRING = 0x03;
    private static final int TYPE_FLOAT = 0x04;
    private static final int TYPE_DIMENSION = 0x05;
    private static final int TYPE_INT_DEC = 0x10;
    private static final int TYPE_INT_BOOLEAN = 0x12;
    private static final int TYPE_INT_COLOR_ARGB8 = 0x1c;

    private static final String ANDROID_NS = "http://schemas.android.com/apk/res/android";

    private BinaryXmlEncoder() {}

    public static byte[] encode(Context context, String xmlContent, Map<String, Integer> projectResIds,
                                boolean isManifest, int minSdk, int targetSdk, int versionCode, String versionName) throws Exception {
        DocumentBuilderFactory dbf = DocumentBuilderFactory.newInstance();
        dbf.setNamespaceAware(true);
        Document doc = dbf.newDocumentBuilder().parse(new InputSource(new StringReader(xmlContent)));
        Element root = doc.getDocumentElement();

        if (isManifest) {
            ensureManifestSdkAndVersion(doc, root, minSdk, targetSdk, versionCode, versionName);
        }

        Map<String, Integer> androidAttrs = AndroidAttrRegistry.getAttrMap(context);

        // Pass 1: collect all attribute names with android:* resource IDs first, then other strings
        List<String> resAttrNames = new ArrayList<>();
        List<Integer> resAttrIds = new ArrayList<>();
        Map<String, Integer> stringIndexMap = new LinkedHashMap<>();
        List<String> poolStrings = new ArrayList<>();

        collectResAttrNames(root, androidAttrs, resAttrNames, resAttrIds);
        for (String name : resAttrNames) {
            if (!stringIndexMap.containsKey(name)) {
                stringIndexMap.put(name, poolStrings.size());
                poolStrings.add(name);
            }
        }

        internString("android", stringIndexMap, poolStrings);
        internString(ANDROID_NS, stringIndexMap, poolStrings);
        collectAllStrings(root, stringIndexMap, poolStrings);

        byte[] stringPoolChunk = buildStringPool(poolStrings);
        byte[] resourceMapChunk = buildResourceMap(resAttrIds);

        ByteArrayOutputStream treeStream = new ByteArrayOutputStream();
        writeStartNamespace(treeStream, stringIndexMap.get("android"), stringIndexMap.get(ANDROID_NS));
        writeElementRecursive(treeStream, root, stringIndexMap, projectResIds, androidAttrs);
        writeEndNamespace(treeStream, stringIndexMap.get("android"), stringIndexMap.get(ANDROID_NS));
        byte[] treeBytes = treeStream.toByteArray();

        int totalSize = 8 + stringPoolChunk.length + resourceMapChunk.length + treeBytes.length;
        ByteBuffer out = ByteBuffer.allocate(totalSize).order(ByteOrder.LITTLE_ENDIAN);
        out.putShort((short) RES_XML_TYPE);
        out.putShort((short) 8);
        out.putInt(totalSize);
        out.put(stringPoolChunk);
        out.put(resourceMapChunk);
        out.put(treeBytes);
        return out.array();
    }

    private static void ensureManifestSdkAndVersion(Document doc, Element root,
                                                    int minSdk, int targetSdk, int versionCode, String versionName) {
        if (!root.hasAttributeNS(ANDROID_NS, "versionCode")) {
            root.setAttributeNS(ANDROID_NS, "android:versionCode", String.valueOf(versionCode));
        }
        if (!root.hasAttributeNS(ANDROID_NS, "versionName")) {
            root.setAttributeNS(ANDROID_NS, "android:versionName", versionName != null ? versionName : "1.0");
        }
        NodeList existingSdk = root.getElementsByTagName("uses-sdk");
        if (existingSdk.getLength() == 0) {
            Element usesSdk = doc.createElement("uses-sdk");
            usesSdk.setAttributeNS(ANDROID_NS, "android:minSdkVersion", String.valueOf(minSdk));
            usesSdk.setAttributeNS(ANDROID_NS, "android:targetSdkVersion", String.valueOf(targetSdk));
            root.insertBefore(usesSdk, root.getFirstChild());
        }
    }

    private static void collectResAttrNames(Element el, Map<String, Integer> androidAttrs,
                                            List<String> names, List<Integer> ids) {
        NamedNodeMap attrs = el.getAttributes();
        for (int i = 0; i < attrs.getLength(); i++) {
            Node a = attrs.item(i);
            String qName = a.getNodeName();
            if (qName.startsWith("xmlns")) continue;
            if (ANDROID_NS.equals(a.getNamespaceURI()) || qName.startsWith("android:")) {
                String local = a.getLocalName() != null ? a.getLocalName() : qName.replace("android:", "");
                Integer id = androidAttrs.get(local);
                if (id != null && !names.contains(local)) {
                    names.add(local);
                    ids.add(id);
                }
            }
        }
        NodeList children = el.getChildNodes();
        for (int i = 0; i < children.getLength(); i++) {
            if (children.item(i) instanceof Element) {
                collectResAttrNames((Element) children.item(i), androidAttrs, names, ids);
            }
        }
    }

    private static void collectAllStrings(Element el, Map<String, Integer> map, List<String> pool) {
        internString(el.getTagName(), map, pool);
        NamedNodeMap attrs = el.getAttributes();
        for (int i = 0; i < attrs.getLength(); i++) {
            Node a = attrs.item(i);
            String qName = a.getNodeName();
            if (qName.startsWith("xmlns")) continue;
            String local = a.getLocalName() != null ? a.getLocalName() : stripPrefix(qName);
            internString(local, map, pool);
            if (a.getNamespaceURI() != null) {
                internString(a.getNamespaceURI(), map, pool);
            }
            internString(a.getNodeValue(), map, pool);
        }
        NodeList children = el.getChildNodes();
        for (int i = 0; i < children.getLength(); i++) {
            if (children.item(i) instanceof Element) {
                collectAllStrings((Element) children.item(i), map, pool);
            }
        }
    }

    private static String stripPrefix(String qName) {
        int colon = qName.indexOf(':');
        return colon >= 0 ? qName.substring(colon + 1) : qName;
    }

    private static int internString(String s, Map<String, Integer> map, List<String> pool) {
        if (s == null) s = "";
        Integer idx = map.get(s);
        if (idx != null) return idx;
        int n = pool.size();
        map.put(s, n);
        pool.add(s);
        return n;
    }

    public static byte[] buildStringPool(List<String> strings) throws IOException {
        int count = strings.size();
        ByteArrayOutputStream strData = new ByteArrayOutputStream();
        int[] offsets = new int[count];

        for (int i = 0; i < count; i++) {
            offsets[i] = strData.size();
            String s = strings.get(i);
            int charLen = s.length();
            // UTF-16LE length prefix (2 bytes)
            strData.write(charLen & 0xFF);
            strData.write((charLen >> 8) & 0xFF);
            byte[] utf16 = s.getBytes(StandardCharsets.UTF_16LE);
            strData.write(utf16);
            // Null terminator (2 bytes)
            strData.write(0);
            strData.write(0);
        }
        while (strData.size() % 4 != 0) strData.write(0);

        byte[] strBytes = strData.toByteArray();
        int headerSize = 28;
        int offsetsSize = count * 4;
        int stringsStart = headerSize + offsetsSize;
        int totalSize = stringsStart + strBytes.length;

        ByteBuffer buf = ByteBuffer.allocate(totalSize).order(ByteOrder.LITTLE_ENDIAN);
        buf.putShort((short) RES_STRING_POOL_TYPE);
        buf.putShort((short) headerSize);
        buf.putInt(totalSize);
        buf.putInt(count);
        buf.putInt(0); // styleCount
        buf.putInt(0); // flags = UTF-16
        buf.putInt(stringsStart);
        buf.putInt(0); // stylesStart
        for (int off : offsets) buf.putInt(off);
        buf.put(strBytes);
        return buf.array();
    }

    private static byte[] buildResourceMap(List<Integer> ids) {
        int totalSize = 8 + ids.size() * 4;
        ByteBuffer buf = ByteBuffer.allocate(totalSize).order(ByteOrder.LITTLE_ENDIAN);
        buf.putShort((short) RES_XML_RESOURCE_MAP_TYPE);
        buf.putShort((short) 8);
        buf.putInt(totalSize);
        for (int id : ids) buf.putInt(id);
        return buf.array();
    }

    private static void writeStartNamespace(ByteArrayOutputStream out, int prefixIdx, int uriIdx) throws IOException {
        ByteBuffer b = ByteBuffer.allocate(24).order(ByteOrder.LITTLE_ENDIAN);
        b.putShort((short) RES_XML_START_NAMESPACE_TYPE);
        b.putShort((short) 16);
        b.putInt(24);
        b.putInt(1); // lineNumber
        b.putInt(-1); // comment
        b.putInt(prefixIdx);
        b.putInt(uriIdx);
        out.write(b.array());
    }

    private static void writeEndNamespace(ByteArrayOutputStream out, int prefixIdx, int uriIdx) throws IOException {
        ByteBuffer b = ByteBuffer.allocate(24).order(ByteOrder.LITTLE_ENDIAN);
        b.putShort((short) RES_XML_END_NAMESPACE_TYPE);
        b.putShort((short) 16);
        b.putInt(24);
        b.putInt(1);
        b.putInt(-1);
        b.putInt(prefixIdx);
        b.putInt(uriIdx);
        out.write(b.array());
    }

    private static void writeElementRecursive(ByteArrayOutputStream out, Element el,
                                              Map<String, Integer> strMap,
                                              Map<String, Integer> projectResIds,
                                              Map<String, Integer> androidAttrs) throws IOException {
        List<Node> attrList = new ArrayList<>();
        NamedNodeMap attrs = el.getAttributes();
        for (int i = 0; i < attrs.getLength(); i++) {
            Node a = attrs.item(i);
            if (!a.getNodeName().startsWith("xmlns")) {
                attrList.add(a);
            }
        }

        int attrCount = attrList.size();
        int chunkSize = 36 + attrCount * 20;
        ByteBuffer b = ByteBuffer.allocate(chunkSize).order(ByteOrder.LITTLE_ENDIAN);
        b.putShort((short) RES_XML_START_ELEMENT_TYPE);
        b.putShort((short) 16);
        b.putInt(chunkSize);
        b.putInt(1); // lineNumber
        b.putInt(-1); // comment
        b.putInt(-1); // ns
        b.putInt(strMap.get(el.getTagName()));
        b.putShort((short) 0x14); // attributeStart
        b.putShort((short) 0x14); // attributeSize
        b.putShort((short) attrCount);
        b.putShort((short) 0); // idIndex
        b.putShort((short) 0); // classIndex
        b.putShort((short) 0); // styleIndex

        for (Node a : attrList) {
            String qName = a.getNodeName();
            String nsUri = a.getNamespaceURI();
            if (nsUri == null && qName.startsWith("android:")) nsUri = ANDROID_NS;
            String local = a.getLocalName() != null ? a.getLocalName() : stripPrefix(qName);
            String val = a.getNodeValue();

            int nsIdx = nsUri != null && strMap.containsKey(nsUri) ? strMap.get(nsUri) : -1;
            int nameIdx = strMap.get(local);
            int rawValIdx = strMap.get(val);

            TypedVal tv = resolveAttributeValue(local, val, rawValIdx, projectResIds);
            b.putInt(nsIdx);
            b.putInt(nameIdx);
            b.putInt(tv.type == TYPE_STRING ? rawValIdx : -1);
            b.putShort((short) 8); // Res_value size
            b.put((byte) 0);       // res0
            b.put((byte) tv.type);
            b.putInt(tv.data);
        }
        out.write(b.array());

        NodeList children = el.getChildNodes();
        for (int i = 0; i < children.getLength(); i++) {
            if (children.item(i) instanceof Element) {
                writeElementRecursive(out, (Element) children.item(i), strMap, projectResIds, androidAttrs);
            }
        }

        ByteBuffer end = ByteBuffer.allocate(24).order(ByteOrder.LITTLE_ENDIAN);
        end.putShort((short) RES_XML_END_ELEMENT_TYPE);
        end.putShort((short) 16);
        end.putInt(24);
        end.putInt(1);
        end.putInt(-1);
        end.putInt(-1);
        end.putInt(strMap.get(el.getTagName()));
        out.write(end.array());
    }

    private static class TypedVal {
        final int type;
        final int data;
        TypedVal(int type, int data) { this.type = type; this.data = data; }
    }

    private static TypedVal resolveAttributeValue(String attrName, String val, int rawStrIdx,
                                                  Map<String, Integer> projectResIds) {
        if (val == null) return new TypedVal(TYPE_STRING, rawStrIdx);
        String v = val.trim();

        // Resource references (@+id/..., @id/..., @string/..., @android:style/...)
        if (v.startsWith("@")) {
            if (v.startsWith("@android:")) {
                int sysId = resolveSystemResource(v);
                if (sysId != 0) return new TypedVal(TYPE_REFERENCE, sysId);
            } else {
                String normalized = v.replace("@+id/", "@id/");
                Integer id = projectResIds.get(normalized);
                if (id != null) return new TypedVal(TYPE_REFERENCE, id);
            }
        }

        // Layout width/height enums
        if ("match_parent".equals(v) || "fill_parent".equals(v)) {
            return new TypedVal(TYPE_INT_DEC, -1);
        }
        if ("wrap_content".equals(v)) {
            return new TypedVal(TYPE_INT_DEC, -2);
        }

        // Orientation
        if ("orientation".equals(attrName)) {
            if ("vertical".equals(v)) return new TypedVal(TYPE_INT_DEC, 1);
            if ("horizontal".equals(v)) return new TypedVal(TYPE_INT_DEC, 0);
        }

        // Gravity flags
        if ("gravity".equals(attrName) || "layout_gravity".equals(attrName)) {
            int g = parseGravity(v);
            if (g != 0) return new TypedVal(TYPE_INT_DEC, g);
        }

        // Booleans
        if ("true".equals(v)) return new TypedVal(TYPE_INT_BOOLEAN, -1);
        if ("false".equals(v)) return new TypedVal(TYPE_INT_BOOLEAN, 0);

        // Colors (#RGB, #ARGB, #RRGGBB, #AARRGGBB)
        if (v.startsWith("#")) {
            try {
                return new TypedVal(TYPE_INT_COLOR_ARGB8, android.graphics.Color.parseColor(v));
            } catch (Exception ignored) {}
        }

        // Dimensions (dp, dip, sp, px)
        if (v.matches("-?\\d+(\\.\\d+)?(dp|dip|sp|px|pt|mm|in)")) {
            int dim = encodeDimension(v);
            return new TypedVal(TYPE_DIMENSION, dim);
        }

        // Numeric attributes (versionCode, minSdkVersion, targetSdkVersion, layout_weight, maxLines)
        if ("versionCode".equals(attrName) || "minSdkVersion".equals(attrName)
                || "targetSdkVersion".equals(attrName) || "maxLines".equals(attrName)) {
            try {
                return new TypedVal(TYPE_INT_DEC, Integer.parseInt(v));
            } catch (NumberFormatException ignored) {}
        }
        if ("layout_weight".equals(attrName)) {
            try {
                return new TypedVal(TYPE_FLOAT, Float.floatToRawIntBits(Float.parseFloat(v)));
            } catch (NumberFormatException ignored) {}
        }

        return new TypedVal(TYPE_STRING, rawStrIdx);
    }

    private static int parseGravity(String val) {
        int mask = 0;
        for (String part : val.split("\\|")) {
            switch (part.trim()) {
                case "center": mask |= 0x11; break;
                case "center_vertical": mask |= 0x10; break;
                case "center_horizontal": mask |= 0x01; break;
                case "top": mask |= 0x30; break;
                case "bottom": mask |= 0x50; break;
                case "left": mask |= 0x03; break;
                case "right": mask |= 0x05; break;
                case "start": mask |= 0x00800003; break;
                case "end": mask |= 0x00800005; break;
            }
        }
        return mask;
    }

    private static int encodeDimension(String val) {
        int unit = 1; // COMPLEX_UNIT_DIP
        String numStr;
        if (val.endsWith("dip")) { unit = 1; numStr = val.substring(0, val.length() - 3); }
        else if (val.endsWith("dp")) { unit = 1; numStr = val.substring(0, val.length() - 2); }
        else if (val.endsWith("sp")) { unit = 2; numStr = val.substring(0, val.length() - 2); }
        else if (val.endsWith("px")) { unit = 0; numStr = val.substring(0, val.length() - 2); }
        else if (val.endsWith("pt")) { unit = 3; numStr = val.substring(0, val.length() - 2); }
        else if (val.endsWith("in")) { unit = 4; numStr = val.substring(0, val.length() - 2); }
        else { unit = 5; numStr = val.substring(0, val.length() - 2); }

        float f = Float.parseFloat(numStr);
        int mantissa = Math.round(f);
        // Radix 0 (23p0 integer mantissa shifted by 8) | unit
        return ((mantissa & 0xFFFFFF) << 8) | (unit & 0x0F);
    }

    private static int resolveSystemResource(String ref) {
        try {
            // e.g. @android:style/Theme.Material.Light -> android.R$style.Theme_Material_Light
            String body = ref.substring("@android:".length());
            int slash = body.indexOf('/');
            if (slash < 0) return 0;
            String type = body.substring(0, slash);
            String name = body.substring(slash + 1).replace('.', '_');
            Class<?> cls = Class.forName("android.R$" + type);
            Field f = cls.getField(name);
            return f.getInt(null);
        } catch (Exception e) {
            if (ref.contains("Theme.Material.Light")) return android.R.style.Theme_Material_Light;
            return 0;
        }
    }
}
