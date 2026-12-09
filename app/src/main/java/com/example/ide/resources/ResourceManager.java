package com.example.ide.resources;

import com.example.ide.model.ResourceItem;
import com.example.ide.project.FileUtils;

import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;
import org.xml.sax.InputSource;

import java.io.File;
import java.io.IOException;
import java.io.StringReader;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import javax.xml.parsers.DocumentBuilderFactory;

/**
 * Manages all Android resource categories (Drawable, Layout, Color, String, Dimen,
 * Style, Theme, Anim, Font, Menu) inside a project's app/src/main/res directory.
 */
public class ResourceManager {

    private final File resDir;

    public ResourceManager(File projectDir) {
        this.resDir = new File(projectDir, "app/src/main/res");
    }

    public List<ResourceItem> listByCategory(ResourceItem.Category category) {
        List<ResourceItem> items = new ArrayList<>();
        switch (category) {
            case DRAWABLE:
                scanFolder(new File(resDir, "drawable"), category, items);
                break;
            case LAYOUT:
                scanFolder(new File(resDir, "layout"), category, items);
                break;
            case ANIM:
                scanFolder(new File(resDir, "anim"), category, items);
                break;
            case FONT:
                scanFolder(new File(resDir, "font"), category, items);
                break;
            case MENU:
                scanFolder(new File(resDir, "menu"), category, items);
                break;
            case COLOR:
                scanValueEntries(new File(resDir, "values/colors.xml"), "color", category, items);
                break;
            case STRING:
                scanValueEntries(new File(resDir, "values/strings.xml"), "string", category, items);
                break;
            case DIMEN:
                scanValueEntries(new File(resDir, "values/dimens.xml"), "dimen", category, items);
                break;
            case STYLE:
                scanValueEntries(new File(resDir, "values/styles.xml"), "style", category, items);
                break;
            case THEME:
                scanValueEntries(new File(resDir, "values/themes.xml"), "style", category, items);
                if (items.isEmpty()) {
                    scanValueEntries(new File(resDir, "values/styles.xml"), "style", category, items);
                }
                break;
        }
        return items;
    }

    private void scanFolder(File dir, ResourceItem.Category category, List<ResourceItem> out) {
        if (!dir.exists() || !dir.isDirectory()) return;
        File[] files = dir.listFiles();
        if (files == null) return;
        java.util.Arrays.sort(files);
        for (File f : files) {
            if (f.isFile()) {
                out.add(new ResourceItem(category, f.getName(), FileUtils.formatBytes(f.length()), f, false));
            }
        }
    }

    private void scanValueEntries(File file, String tagName, ResourceItem.Category category, List<ResourceItem> out) {
        if (!file.exists()) return;
        try {
            String xml = FileUtils.readText(file);
            DocumentBuilderFactory dbf = DocumentBuilderFactory.newInstance();
            Document doc = dbf.newDocumentBuilder().parse(new InputSource(new StringReader(xml)));
            NodeList list = doc.getElementsByTagName(tagName);
            for (int i = 0; i < list.getLength(); i++) {
                Element el = (Element) list.item(i);
                String name = el.getAttribute("name");
                String val = tagName.equals("style")
                        ? "parent=" + el.getAttribute("parent")
                        : el.getTextContent().trim();
                out.add(new ResourceItem(category, name, val, file, true));
            }
        } catch (Exception ignored) {}
    }

    public void addOrUpdateValueEntry(ResourceItem.Category category, String name, String value) throws IOException {
        File target;
        String tag;
        switch (category) {
            case COLOR: target = new File(resDir, "values/colors.xml"); tag = "color"; break;
            case STRING: target = new File(resDir, "values/strings.xml"); tag = "string"; break;
            case DIMEN: target = new File(resDir, "values/dimens.xml"); tag = "dimen"; break;
            case THEME: target = new File(resDir, "values/themes.xml"); tag = "style"; break;
            case STYLE:
            default: target = new File(resDir, "values/styles.xml"); tag = "style"; break;
        }

        String xml = target.exists() ? FileUtils.readText(target)
                : "<?xml version=\"1.0\" encoding=\"utf-8\"?>\n<resources>\n</resources>\n";

        if ("style".equals(tag)) {
            String parentAttr = value.isEmpty() ? "android:Theme.Material.Light" : value;
            String block = "    <style name=\"" + name + "\" parent=\"" + parentAttr + "\">\n    </style>";
            Pattern p = Pattern.compile("<style\\s+name=\"" + Pattern.quote(name) + "\"[\\s\\S]*?</style>");
            Matcher m = p.matcher(xml);
            if (m.find()) {
                xml = m.replaceFirst(Matcher.quoteReplacement(block));
            } else {
                xml = xml.replace("</resources>", block + "\n</resources>");
            }
        } else {
            String escaped = value.replace("&", "&amp;").replace("<", "&lt;");
            String entry = "    <" + tag + " name=\"" + name + "\">" + escaped + "</" + tag + ">";
            Pattern p = Pattern.compile("<" + tag + "\\s+name=\"" + Pattern.quote(name) + "\"[^>]*>[^<]*</" + tag + ">");
            Matcher m = p.matcher(xml);
            if (m.find()) {
                xml = m.replaceFirst(Matcher.quoteReplacement(entry));
            } else {
                xml = xml.replace("</resources>", entry + "\n</resources>");
            }
        }
        FileUtils.writeText(target, xml);
    }

    public void deleteValueEntry(ResourceItem item) throws IOException {
        if (!item.file.exists()) return;
        String xml = FileUtils.readText(item.file);
        String tag = item.category == ResourceItem.Category.COLOR ? "color"
                : item.category == ResourceItem.Category.STRING ? "string"
                : item.category == ResourceItem.Category.DIMEN ? "dimen" : "style";
        if ("style".equals(tag)) {
            xml = xml.replaceAll("\\s*<style\\s+name=\"" + Pattern.quote(item.name) + "\"[\\s\\S]*?</style>", "");
        } else {
            xml = xml.replaceAll("\\s*<" + tag + "\\s+name=\"" + Pattern.quote(item.name) + "\"[^>]*>[^<]*</" + tag + ">", "");
        }
        FileUtils.writeText(item.file, xml);
    }

    public void createXmlResourceFile(ResourceItem.Category category, String fileName) throws IOException {
        String clean = fileName.endsWith(".xml") ? fileName : fileName + ".xml";
        clean = clean.toLowerCase().replaceAll("[^a-z0-9_.]", "_");
        File dir;
        String template;
        switch (category) {
            case LAYOUT:
                dir = new File(resDir, "layout");
                template = "<?xml version=\"1.0\" encoding=\"utf-8\"?>\n" +
                        "<LinearLayout xmlns:android=\"http://schemas.android.com/apk/res/android\"\n" +
                        "    android:layout_width=\"match_parent\"\n" +
                        "    android:layout_height=\"match_parent\"\n" +
                        "    android:orientation=\"vertical\"\n" +
                        "    android:padding=\"16dp\" />\n";
                break;
            case ANIM:
                dir = new File(resDir, "anim");
                template = "<?xml version=\"1.0\" encoding=\"utf-8\"?>\n" +
                        "<alpha xmlns:android=\"http://schemas.android.com/apk/res/android\"\n" +
                        "    android:fromAlpha=\"0.0\"\n" +
                        "    android:toAlpha=\"1.0\"\n" +
                        "    android:duration=\"300\" />\n";
                break;
            case MENU:
                dir = new File(resDir, "menu");
                template = "<?xml version=\"1.0\" encoding=\"utf-8\"?>\n" +
                        "<menu xmlns:android=\"http://schemas.android.com/apk/res/android\">\n" +
                        "    <item\n" +
                        "        android:id=\"@+id/action_item\"\n" +
                        "        android:title=\"Action\" />\n" +
                        "</menu>\n";
                break;
            case DRAWABLE:
            default:
                dir = new File(resDir, "drawable");
                template = "<?xml version=\"1.0\" encoding=\"utf-8\"?>\n" +
                        "<shape xmlns:android=\"http://schemas.android.com/apk/res/android\"\n" +
                        "    android:shape=\"rectangle\">\n" +
                        "    <solid android:color=\"#38BDF8\" />\n" +
                        "    <corners android:radius=\"12dp\" />\n" +
                        "</shape>\n";
                break;
        }
        FileUtils.writeText(new File(dir, clean), template);
    }

    public File getCategoryDir(ResourceItem.Category category) {
        switch (category) {
            case LAYOUT: return new File(resDir, "layout");
            case ANIM: return new File(resDir, "anim");
            case FONT: return new File(resDir, "font");
            case MENU: return new File(resDir, "menu");
            case DRAWABLE:
            default: return new File(resDir, "drawable");
        }
    }
}
