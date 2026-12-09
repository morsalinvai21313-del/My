package com.example.ide.model;

/**
 * Available V3 Android project templates—each generates a complete, compilable Java + XML project.
 */
public enum ProjectTemplate {
    EMPTY_ACTIVITY(
            "empty_activity",
            "Empty Activity",
            "Clean Android Activity with Constraint/Linear XML layout, resources, and Gradle config."
    ),
    BASIC_ACTIVITY(
            "basic_activity",
            "Basic Activity",
            "App header bar, interactive action card, floating '+' action button, and click counter."
    ),
    FULLSCREEN_ACTIVITY(
            "fullscreen_activity",
            "Fullscreen Activity",
            "Immersive fullscreen display that toggles system UI and floating overlay controls on tap."
    ),
    LOGIN_ACTIVITY(
            "login_activity",
            "Login Activity",
            "Sign-in form with email/password validation, loading indicator, and authenticated welcome view."
    ),
    NAVIGATION_DRAWER(
            "navigation_drawer",
            "Navigation Drawer Activity",
            "Slide-out navigation menu switching cleanly between Home, Gallery, and Tools sections."
    ),
    BOTTOM_NAVIGATION(
            "bottom_navigation",
            "Bottom Navigation Activity",
            "Bottom tab bar switching smoothly across Home, Dashboard, and Notifications views."
    ),
    SETTINGS_ACTIVITY(
            "settings_activity",
            "Settings Activity",
            "Preferences screen with toggles, sliders, and theme selection backed by SharedPreferences."
    ),
    CUSTOM_PROJECT(
            "custom_project",
            "Custom Java/XML Project",
            "Modular multi-class architecture with helper utilities, custom drawables, and strings/colors."
    );

    public final String id;
    public final String title;
    public final String description;

    ProjectTemplate(String id, String title, String description) {
        this.id = id;
        this.title = title;
        this.description = description;
    }

    public static ProjectTemplate fromId(String id) {
        if (id == null) return EMPTY_ACTIVITY;
        for (ProjectTemplate t : values()) {
            if (t.id.equals(id)) return t;
        }
        // Legacy V2 template mappings
        if ("material_dashboard".equals(id)) return BASIC_ACTIVITY;
        if ("calculator_utility".equals(id)) return CUSTOM_PROJECT;
        if ("todo_planner".equals(id)) return BOTTOM_NAVIGATION;
        if ("multi_screen".equals(id)) return NAVIGATION_DRAWER;
        return EMPTY_ACTIVITY;
    }
}
