package com.example.ide.model;

import java.io.File;

/**
 * Represents an Android resource file or value entry in the Resource Manager.
 */
public class ResourceItem {
    public enum Category {
        DRAWABLE,
        LAYOUT,
        COLOR,
        STRING,
        DIMEN,
        STYLE,
        THEME,
        ANIM,
        FONT,
        MENU
    }

    public final Category category;
    public final String name;
    public final String valuePreview;
    public final File file;
    public final boolean isValueEntry;

    public ResourceItem(Category category, String name, String valuePreview, File file, boolean isValueEntry) {
        this.category = category;
        this.name = name;
        this.valuePreview = valuePreview;
        this.file = file;
        this.isValueEntry = isValueEntry;
    }
}
