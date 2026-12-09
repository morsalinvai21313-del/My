package com.example.ide;

import android.app.Application;
import androidx.appcompat.app.AppCompatDelegate;
import com.example.ide.settings.IdePreferences;

/**
 * Application entry point for DroidForge IDE.
 * Applies user-selected theme and language preferences cleanly on startup.
 */
public class DroidForgeApp extends Application {

    @Override
    public void onCreate() {
        super.onCreate();
        IdePreferences prefs = IdePreferences.getInstance(this);
        applyThemeMode(prefs.getThemeMode());
    }

    public static void applyThemeMode(int mode) {
        switch (mode) {
            case IdePreferences.THEME_LIGHT:
                AppCompatDelegate.setDefaultNightMode(AppCompatDelegate.MODE_NIGHT_NO);
                break;
            case IdePreferences.THEME_DARK:
                AppCompatDelegate.setDefaultNightMode(AppCompatDelegate.MODE_NIGHT_YES);
                break;
            default:
                AppCompatDelegate.setDefaultNightMode(AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM);
                break;
        }
    }
}
