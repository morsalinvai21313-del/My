package com.example.ide.model;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Tree node representing a View or ViewGroup inside an Android XML layout file.
 */
public class LayoutNode {
    private String tagName; // e.g., LinearLayout, Button, TextView
    private final Map<String, String> attributes = new LinkedHashMap<>();
    private final List<LayoutNode> children = new ArrayList<>();
    private LayoutNode parent;

    public LayoutNode(String tagName) {
        this.tagName = tagName;
    }

    public String getTagName() { return tagName; }
    public void setTagName(String tagName) { this.tagName = tagName; }

    public Map<String, String> getAttributes() { return attributes; }

    public String getAttr(String key) {
        return attributes.get(key);
    }

    public void setAttr(String key, String value) {
        if (value == null || value.trim().isEmpty()) {
            attributes.remove(key);
        } else {
            attributes.put(key, value.trim());
        }
    }

    public List<LayoutNode> getChildren() { return children; }

    public LayoutNode getParent() { return parent; }
    public void setParent(LayoutNode parent) { this.parent = parent; }

    public void addChild(LayoutNode child) {
        child.setParent(this);
        children.add(child);
    }

    public void addChild(int index, LayoutNode child) {
        child.setParent(this);
        children.add(index, child);
    }

    public void removeChild(LayoutNode child) {
        children.remove(child);
        child.setParent(null);
    }

    public boolean isContainer() {
        return tagName.endsWith("Layout")
                || tagName.equals("ScrollView")
                || tagName.equals("HorizontalScrollView")
                || tagName.contains("CardView")
                || tagName.contains("RecyclerView");
    }

    public String getDisplayId() {
        String id = getAttr("android:id");
        if (id != null && !id.isEmpty()) {
            return id.replace("@+id/", "").replace("@id/", "");
        }
        return tagName;
    }

    public LayoutNode deepCopy() {
        LayoutNode copy = new LayoutNode(this.tagName);
        copy.attributes.putAll(this.attributes);
        for (LayoutNode child : this.children) {
            copy.addChild(child.deepCopy());
        }
        return copy;
    }
}
