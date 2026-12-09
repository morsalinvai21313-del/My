package com.example.ide.designer;

import com.example.ide.model.LayoutNode;

import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.NamedNodeMap;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;
import org.xml.sax.InputSource;

import java.io.StringReader;
import java.util.Map;

import javax.xml.parsers.DocumentBuilderFactory;

/**
 * Bidirectional parser and serializer between Android XML layout source and LayoutNode tree.
 */
public final class XmlLayoutCodec {

    private XmlLayoutCodec() {}

    public static LayoutNode parse(String xml) throws Exception {
        DocumentBuilderFactory dbf = DocumentBuilderFactory.newInstance();
        dbf.setNamespaceAware(false);
        Document doc = dbf.newDocumentBuilder().parse(new InputSource(new StringReader(xml)));
        Element root = doc.getDocumentElement();
        return toNode(root);
    }

    private static LayoutNode toNode(Element el) {
        LayoutNode node = new LayoutNode(el.getTagName());
        NamedNodeMap attrs = el.getAttributes();
        for (int i = 0; i < attrs.getLength(); i++) {
            Node a = attrs.item(i);
            String name = a.getNodeName();
            if (name.startsWith("xmlns:")) continue;
            node.setAttr(name, a.getNodeValue());
        }
        NodeList children = el.getChildNodes();
        for (int i = 0; i < children.getLength(); i++) {
            if (children.item(i) instanceof Element) {
                node.addChild(toNode((Element) children.item(i)));
            }
        }
        return node;
    }

    public static String serialize(LayoutNode root) {
        if (root == null) return "";
        StringBuilder sb = new StringBuilder();
        sb.append("<?xml version=\"1.0\" encoding=\"utf-8\"?>\n");
        boolean needsAppNs = hasAppNamespace(root);
        writeElement(sb, root, 0, true, needsAppNs);
        return sb.toString();
    }

    private static boolean hasAppNamespace(LayoutNode node) {
        for (String k : node.getAttributes().keySet()) {
            if (k.startsWith("app:")) return true;
        }
        for (LayoutNode c : node.getChildren()) {
            if (hasAppNamespace(c)) return true;
        }
        return false;
    }

    private static void writeElement(StringBuilder sb, LayoutNode node, int depth, boolean isRoot, boolean needsAppNs) {
        String indent = repeat("    ", depth);
        sb.append(indent).append('<').append(node.getTagName());

        if (isRoot) {
            sb.append(" xmlns:android=\"http://schemas.android.com/apk/res/android\"");
            if (needsAppNs) {
                sb.append("\n").append(indent).append("    xmlns:app=\"http://schemas.android.com/apk/res-auto\"");
            }
        }

        Map<String, String> attrs = node.getAttributes();
        for (Map.Entry<String, String> e : attrs.entrySet()) {
            sb.append('\n').append(indent).append("    ")
                    .append(e.getKey()).append("=\"")
                    .append(escapeXml(e.getValue())).append('"');
        }

        if (node.getChildren().isEmpty()) {
            sb.append(" />\n");
        } else {
            sb.append(">\n\n");
            for (LayoutNode child : node.getChildren()) {
                writeElement(sb, child, depth + 1, false, false);
            }
            sb.append(indent).append("</").append(node.getTagName()).append(">\n");
        }
    }

    private static String escapeXml(String val) {
        return val.replace("&", "&amp;")
                .replace("\"", "&quot;")
                .replace("<", "&lt;")
                .replace(">", "&gt;");
    }

    private static String repeat(String s, int n) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < n; i++) sb.append(s);
        return sb.toString();
    }

    public static LayoutNode createDefaultComponent(String tagName, int indexSeed) {
        LayoutNode n = new LayoutNode(tagName);
        String shortName = tagName.contains(".") ? tagName.substring(tagName.lastIndexOf('.') + 1) : tagName;
        String idBase = Character.toLowerCase(shortName.charAt(0)) + shortName.substring(1) + indexSeed;
        n.setAttr("android:id", "@+id/" + idBase);

        switch (shortName) {
            case "Button":
                n.setAttr("android:layout_width", "wrap_content");
                n.setAttr("android:layout_height", "wrap_content");
                n.setAttr("android:text", "Button");
                n.setAttr("android:background", "#0284C7");
                n.setAttr("android:textColor", "#FFFFFF");
                n.setAttr("android:padding", "12dp");
                break;
            case "TextView":
                n.setAttr("android:layout_width", "wrap_content");
                n.setAttr("android:layout_height", "wrap_content");
                n.setAttr("android:text", "TextView");
                n.setAttr("android:textSize", "16sp");
                n.setAttr("android:textColor", "#0F172A");
                n.setAttr("android:padding", "8dp");
                break;
            case "EditText":
                n.setAttr("android:layout_width", "match_parent");
                n.setAttr("android:layout_height", "wrap_content");
                n.setAttr("android:hint", "Enter text");
                n.setAttr("android:padding", "12dp");
                break;
            case "ImageView":
                n.setAttr("android:layout_width", "72dp");
                n.setAttr("android:layout_height", "72dp");
                n.setAttr("android:background", "#E2E8F0");
                break;
            case "CardView":
                n.setTagName("androidx.cardview.widget.CardView");
                n.setAttr("android:layout_width", "match_parent");
                n.setAttr("android:layout_height", "wrap_content");
                n.setAttr("android:layout_margin", "8dp");
                n.setAttr("app:cardCornerRadius", "12dp");
                n.setAttr("app:cardElevation", "4dp");
                n.setAttr("android:padding", "16dp");
                break;
            case "RecyclerView":
                n.setTagName("androidx.recyclerview.widget.RecyclerView");
                n.setAttr("android:layout_width", "match_parent");
                n.setAttr("android:layout_height", "180dp");
                n.setAttr("android:padding", "8dp");
                break;
            case "ConstraintLayout":
                n.setTagName("androidx.constraintlayout.widget.ConstraintLayout");
                n.setAttr("android:layout_width", "match_parent");
                n.setAttr("android:layout_height", "160dp");
                n.setAttr("android:padding", "12dp");
                break;
            case "LinearLayout":
                n.setAttr("android:layout_width", "match_parent");
                n.setAttr("android:layout_height", "wrap_content");
                n.setAttr("android:orientation", "vertical");
                n.setAttr("android:padding", "12dp");
                break;
            case "RelativeLayout":
            case "FrameLayout":
            case "ScrollView":
            default:
                n.setAttr("android:layout_width", "match_parent");
                n.setAttr("android:layout_height", "140dp");
                n.setAttr("android:padding", "12dp");
                break;
        }
        return n;
    }
}
