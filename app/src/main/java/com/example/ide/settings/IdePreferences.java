package com.example.ide.settings;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Color;

/**
 * Persistent preferences manager for DroidForge IDE.
 */
public class IdePreferences {
    private static final String PREFS_NAME = "droidforge_prefs";

    public static final int THEME_SYSTEM = 0;
    public static final int THEME_DARK = 1;
    public static final int THEME_LIGHT = 2;

    public static final int SYNTAX_DARCULA = 0;
    public static final int SYNTAX_STUDIO_LIGHT = 1;
    public static final int SYNTAX_CYBER_SLATE = 2;
    public static final int SYNTAX_EMERALD_NIGHT = 3;

    public static final String FONT_JETBRAINS_MONO = "jetbrains_mono";
    public static final String FONT_MONOSPACE = "monospace";
    public static final String FONT_SANS = "sans";
    public static final String FONT_SERIF = "serif";

    private static IdePreferences instance;
    private final SharedPreferences prefs;

    private IdePreferences(Context context) {
        this.prefs = context.getApplicationContext().getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
    }

    public static synchronized IdePreferences getInstance(Context context) {
        if (instance == null) {
            instance = new IdePreferences(context);
        }
        return instance;
    }

    public int getThemeMode() { return prefs.getInt("theme_mode", THEME_DARK); }
    public void setThemeMode(int mode) { prefs.edit().putInt("theme_mode", mode).apply(); }

    public int getEditorFontSizeSp() { return prefs.getInt("editor_font_size", 13); }
    public void setEditorFontSizeSp(int sp) { prefs.edit().putInt("editor_font_size", Math.max(10, Math.min(24, sp))).apply(); }

    public String getEditorFontFamily() { return prefs.getString("editor_font_family", FONT_JETBRAINS_MONO); }
    public void setEditorFontFamily(String family) { prefs.edit().putString("editor_font_family", family).apply(); }

    public int getSyntaxTheme() { return prefs.getInt("syntax_theme", SYNTAX_DARCULA); }
    public void setSyntaxTheme(int theme) { prefs.edit().putInt("syntax_theme", theme).apply(); }

    public boolean isAutoSaveEnabled() { return prefs.getBoolean("auto_save", true); }
    public void setAutoSaveEnabled(boolean enabled) { prefs.edit().putBoolean("auto_save", enabled).apply(); }

    public boolean isAutoCloseBrackets() { return prefs.getBoolean("auto_close_brackets", true); }
    public void setAutoCloseBrackets(boolean enabled) { prefs.edit().putBoolean("auto_close_brackets", enabled).apply(); }

    public boolean isShowLineNumbers() { return prefs.getBoolean("show_line_numbers", true); }
    public void setShowLineNumbers(boolean enabled) { prefs.edit().putBoolean("show_line_numbers", enabled).apply(); }

    public boolean isWordWrap() { return prefs.getBoolean("word_wrap", false); }
    public void setWordWrap(boolean enabled) { prefs.edit().putBoolean("word_wrap", enabled).apply(); }

    public int getTabSize() { return prefs.getInt("tab_size", 4); }
    public void setTabSize(int size) { prefs.edit().putInt("tab_size", size == 2 ? 2 : 4).apply(); }

    public String getJavaSourceTarget() { return prefs.getString("java_target", "1.8"); }
    public void setJavaSourceTarget(String target) { prefs.edit().putString("java_target", target).apply(); }

    public boolean isVerboseBuildLogs() { return prefs.getBoolean("verbose_build_logs", true); }
    public void setVerboseBuildLogs(boolean enabled) { prefs.edit().putBoolean("verbose_build_logs", enabled).apply(); }

    public String getLanguageCode() { return prefs.getString("language_code", "en"); }
    public void setLanguageCode(String code) { prefs.edit().putString("language_code", code).apply(); }

    public String getLastOpenedProjectPath() { return prefs.getString("last_project_path", null); }
    public void setLastOpenedProjectPath(String path) { prefs.edit().putString("last_project_path", path).apply(); }

    // Custom syntax color overrides (0 = use preset)
    public int getCustomKeywordColor() { return prefs.getInt("custom_keyword_color", 0); }
    public void setCustomKeywordColor(int color) { prefs.edit().putInt("custom_keyword_color", color).apply(); }

    public int getCustomStringColor() { return prefs.getInt("custom_string_color", 0); }
    public void setCustomStringColor(int color) { prefs.edit().putInt("custom_string_color", color).apply(); }

    public int getCustomCommentColor() { return prefs.getInt("custom_comment_color", 0); }
    public void setCustomCommentColor(int color) { prefs.edit().putInt("custom_comment_color", color).apply(); }

    public void resetCustomSyntaxColors() {
        prefs.edit()
                .remove("custom_keyword_color")
                .remove("custom_string_color")
                .remove("custom_comment_color")
                .apply();
    }

    public static class SyntaxPalette {
        public final int background;
        public final int text;
        public final int keyword;
        public final int type;
        public final int string;
        public final int number;
        public final int comment;
        public final int annotation;
        public final int xmlTag;
        public final int xmlAttr;
        public final int lineNumber;
        public final int gutterBg;
        public final int currentLine;

        public SyntaxPalette(int background, int text, int keyword, int type, int string,
                             int number, int comment, int annotation, int xmlTag, int xmlAttr,
                             int lineNumber, int gutterBg, int currentLine) {
            this.background = background;
            this.text = text;
            this.keyword = keyword;
            this.type = type;
            this.string = string;
            this.number = number;
            this.comment = comment;
            this.annotation = annotation;
            this.xmlTag = xmlTag;
            this.xmlAttr = xmlAttr;
            this.lineNumber = lineNumber;
            this.gutterBg = gutterBg;
            this.currentLine = currentLine;
        }
    }

    public SyntaxPalette getSyntaxPalette() {
        int theme = getSyntaxTheme();
        SyntaxPalette base;
        switch (theme) {
            case SYNTAX_STUDIO_LIGHT:
                base = new SyntaxPalette(
                        Color.parseColor("#FFFFFF"),
                        Color.parseColor("#0F172A"),
                        Color.parseColor("#0033B3"),
                        Color.parseColor("#00627A"),
                        Color.parseColor("#067D17"),
                        Color.parseColor("#1750EB"),
                        Color.parseColor("#8C8C8C"),
                        Color.parseColor("#9E880D"),
                        Color.parseColor("#0033B3"),
                        Color.parseColor("#174AD4"),
                        Color.parseColor("#94A3B8"),
                        Color.parseColor("#F8FAFC"),
                        Color.parseColor("#EFF6FF")
                );
                break;
            case SYNTAX_CYBER_SLATE:
                base = new SyntaxPalette(
                        Color.parseColor("#090E1A"),
                        Color.parseColor("#E2E8F0"),
                        Color.parseColor("#38BDF8"),
                        Color.parseColor("#818CF8"),
                        Color.parseColor("#34D399"),
                        Color.parseColor("#F472B6"),
                        Color.parseColor("#64748B"),
                        Color.parseColor("#FBBF24"),
                        Color.parseColor("#38BDF8"),
                        Color.parseColor("#A78BFA"),
                        Color.parseColor("#475569"),
                        Color.parseColor("#0D1424"),
                        Color.parseColor("#162036")
                );
                break;
            case SYNTAX_EMERALD_NIGHT:
                base = new SyntaxPalette(
                        Color.parseColor("#0A1412"),
                        Color.parseColor("#ECFDF5"),
                        Color.parseColor("#10B981"),
                        Color.parseColor("#2DD4BF"),
                        Color.parseColor("#FCD34D"),
                        Color.parseColor("#FB923C"),
                        Color.parseColor("#52796F"),
                        Color.parseColor("#60A5FA"),
                        Color.parseColor("#34D399"),
                        Color.parseColor("#93C5FD"),
                        Color.parseColor("#4B6B62"),
                        Color.parseColor("#0E1C19"),
                        Color.parseColor("#142824")
                );
                break;
            case SYNTAX_DARCULA:
            default:
                base = new SyntaxPalette(
                        Color.parseColor("#0F1624"),
                        Color.parseColor("#E2E8F0"),
                        Color.parseColor("#CF8E6D"),
                        Color.parseColor("#6AAB73"),
                        Color.parseColor("#6AAB73"),
                        Color.parseColor("#2AACB8"),
                        Color.parseColor("#7A7E85"),
                        Color.parseColor("#B3AE60"),
                        Color.parseColor("#D5B778"),
                        Color.parseColor("#BABABA"),
                        Color.parseColor("#4E5D78"),
                        Color.parseColor("#0B111E"),
                        Color.parseColor("#182238")
                );
                break;
        }
        int kw = getCustomKeywordColor() != 0 ? getCustomKeywordColor() : base.keyword;
        int str = getCustomStringColor() != 0 ? getCustomStringColor() : base.string;
        int cmt = getCustomCommentColor() != 0 ? getCustomCommentColor() : base.comment;
        return new SyntaxPalette(
                base.background, base.text, kw, base.type, str, base.number, cmt,
                base.annotation, base.xmlTag, base.xmlAttr, base.lineNumber, base.gutterBg, base.currentLine
        );
    }
}
