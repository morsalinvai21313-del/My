package com.example.ide.manifest;

import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;
import org.xml.sax.InputSource;

import java.io.StringReader;
import java.io.StringWriter;
import java.util.ArrayList;
import java.util.List;

import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.transform.OutputKeys;
import javax.xml.transform.Transformer;
import javax.xml.transform.TransformerFactory;
import javax.xml.transform.dom.DOMSource;
import javax.xml.transform.stream.StreamResult;

/**
 * Parses and updates AndroidManifest.xml visually:
 * Application attributes, permissions, activities, services, receivers, providers, and intent filters.
 */
public class ManifestEditorHelper {

    public static class ComponentEntry {
        public String type; // activity, service, receiver, provider
        public String name;
        public boolean exported;
        public String authorities;
        public String intentAction;
        public String intentCategory;

        public ComponentEntry(String type, String name, boolean exported) {
            this.type = type;
            this.name = name;
            this.exported = exported;
        }
    }

    public static class ParsedManifest {
        public String packageName = "";
        public String appLabel = "@string/app_name";
        public String appIcon = "@mipmap/ic_launcher";
        public String theme = "@android:style/Theme.Material.Light";
        public boolean allowBackup = true;
        public final List<String> permissions = new ArrayList<>();
        public final List<ComponentEntry> components = new ArrayList<>();
    }

    public static ParsedManifest parse(String xml) throws Exception {
        ParsedManifest pm = new ParsedManifest();
        DocumentBuilderFactory dbf = DocumentBuilderFactory.newInstance();
        dbf.setNamespaceAware(true);
        Document doc = dbf.newDocumentBuilder().parse(new InputSource(new StringReader(xml)));
        Element root = doc.getDocumentElement();
        pm.packageName = root.getAttribute("package");

        NodeList perms = root.getElementsByTagName("uses-permission");
        for (int i = 0; i < perms.getLength(); i++) {
            Element p = (Element) perms.item(i);
            String n = p.getAttribute("android:name");
            if (!n.isEmpty()) pm.permissions.add(n);
        }

        NodeList apps = root.getElementsByTagName("application");
        if (apps.getLength() > 0) {
            Element app = (Element) apps.item(0);
            if (app.hasAttribute("android:label")) pm.appLabel = app.getAttribute("android:label");
            if (app.hasAttribute("android:icon")) pm.appIcon = app.getAttribute("android:icon");
            if (app.hasAttribute("android:theme")) pm.theme = app.getAttribute("android:theme");
            if (app.hasAttribute("android:allowBackup")) {
                pm.allowBackup = !"false".equals(app.getAttribute("android:allowBackup"));
            }

            for (String tag : new String[]{"activity", "service", "receiver", "provider"}) {
                NodeList list = app.getElementsByTagName(tag);
                for (int i = 0; i < list.getLength(); i++) {
                    Element el = (Element) list.item(i);
                    ComponentEntry ce = new ComponentEntry(
                            tag,
                            el.getAttribute("android:name"),
                            "true".equals(el.getAttribute("android:exported"))
                    );
                    ce.authorities = el.getAttribute("android:authorities");
                    NodeList filters = el.getElementsByTagName("intent-filter");
                    if (filters.getLength() > 0) {
                        Element f = (Element) filters.item(0);
                        NodeList acts = f.getElementsByTagName("action");
                        if (acts.getLength() > 0) {
                            ce.intentAction = ((Element) acts.item(0)).getAttribute("android:name");
                        }
                        NodeList cats = f.getElementsByTagName("category");
                        if (cats.getLength() > 0) {
                            ce.intentCategory = ((Element) cats.item(0)).getAttribute("android:name");
                        }
                    }
                    pm.components.add(ce);
                }
            }
        }
        return pm;
    }

    public static String serialize(ParsedManifest pm) throws Exception {
        DocumentBuilderFactory dbf = DocumentBuilderFactory.newInstance();
        Document doc = dbf.newDocumentBuilder().newDocument();

        Element manifest = doc.createElement("manifest");
        manifest.setAttribute("xmlns:android", "http://schemas.android.com/apk/res/android");
        manifest.setAttribute("package", pm.packageName);
        doc.appendChild(manifest);

        for (String perm : pm.permissions) {
            Element p = doc.createElement("uses-permission");
            p.setAttribute("android:name", perm);
            manifest.appendChild(p);
        }

        Element app = doc.createElement("application");
        app.setAttribute("android:allowBackup", String.valueOf(pm.allowBackup));
        if (!pm.appIcon.isEmpty()) app.setAttribute("android:icon", pm.appIcon);
        app.setAttribute("android:label", pm.appLabel);
        if (!pm.theme.isEmpty()) app.setAttribute("android:theme", pm.theme);
        manifest.appendChild(app);

        for (ComponentEntry ce : pm.components) {
            Element comp = doc.createElement(ce.type);
            comp.setAttribute("android:name", ce.name);
            comp.setAttribute("android:exported", String.valueOf(ce.exported));
            if ("provider".equals(ce.type) && ce.authorities != null && !ce.authorities.isEmpty()) {
                comp.setAttribute("android:authorities", ce.authorities);
            }
            if (ce.intentAction != null && !ce.intentAction.isEmpty()) {
                Element filter = doc.createElement("intent-filter");
                Element act = doc.createElement("action");
                act.setAttribute("android:name", ce.intentAction);
                filter.appendChild(act);
                if (ce.intentCategory != null && !ce.intentCategory.isEmpty()) {
                    Element cat = doc.createElement("category");
                    cat.setAttribute("android:name", ce.intentCategory);
                    filter.appendChild(cat);
                }
                comp.appendChild(filter);
            }
            app.appendChild(comp);
        }

        TransformerFactory tf = TransformerFactory.newInstance();
        Transformer t = tf.newTransformer();
        t.setOutputProperty(OutputKeys.INDENT, "yes");
        t.setOutputProperty(OutputKeys.ENCODING, "UTF-8");
        t.setOutputProperty("{http://xml.apache.org/xslt}indent-amount", "4");
        StringWriter sw = new StringWriter();
        t.transform(new DOMSource(doc), new StreamResult(sw));
        return sw.toString();
    }
}
