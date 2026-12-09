package com.example.ide.builder;

import android.content.Context;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.util.HashMap;
import java.util.Map;

/**
 * Provides official Android framework attribute resource IDs (0x0101xxxx)
 * loaded from assets/sdk/android_attrs.txt with core fallback defaults.
 */
public final class AndroidAttrRegistry {

    private static Map<String, Integer> attrMap;

    private AndroidAttrRegistry() {}

    public static synchronized Map<String, Integer> getAttrMap(Context context) {
        if (attrMap != null) return attrMap;
        Map<String, Integer> map = new HashMap<>();
        if (context != null) {
            try (BufferedReader br = new BufferedReader(
                    new InputStreamReader(context.getAssets().open("sdk/android_attrs.txt")))) {
                String line;
                while ((line = br.readLine()) != null) {
                    int eq = line.indexOf('=');
                    if (eq > 0) {
                        String name = line.substring(0, eq).trim();
                        String hex = line.substring(eq + 1).trim();
                        if (hex.startsWith("0x")) hex = hex.substring(2);
                        int val = (int) Long.parseLong(hex, 16);
                        map.put(name, val);
                    }
                }
            } catch (Exception ignored) {}
        }
        seedCoreFallbacks(map);
        attrMap = map;
        return attrMap;
    }

    private static void seedCoreFallbacks(Map<String, Integer> m) {
        m.putIfAbsent("theme", 0x01010000);
        m.putIfAbsent("label", 0x01010001);
        m.putIfAbsent("icon", 0x01010002);
        m.putIfAbsent("name", 0x01010003);
        m.putIfAbsent("exported", 0x01010010);
        m.putIfAbsent("authorities", 0x01010018);
        m.putIfAbsent("launchMode", 0x0101001d);
        m.putIfAbsent("orientation", 0x010100c4);
        m.putIfAbsent("id", 0x010100d0);
        m.putIfAbsent("background", 0x010100d4);
        m.putIfAbsent("padding", 0x010100d5);
        m.putIfAbsent("paddingLeft", 0x010100d6);
        m.putIfAbsent("paddingTop", 0x010100d7);
        m.putIfAbsent("paddingRight", 0x010100d8);
        m.putIfAbsent("paddingBottom", 0x010100d9);
        m.putIfAbsent("gravity", 0x010100af);
        m.putIfAbsent("textSize", 0x01010095);
        m.putIfAbsent("textColor", 0x01010098);
        m.putIfAbsent("layout_width", 0x010100f4);
        m.putIfAbsent("layout_height", 0x010100f5);
        m.putIfAbsent("layout_margin", 0x010100f6);
        m.putIfAbsent("layout_marginLeft", 0x010100f7);
        m.putIfAbsent("layout_marginTop", 0x010100f8);
        m.putIfAbsent("layout_marginRight", 0x010100f9);
        m.putIfAbsent("layout_marginBottom", 0x010100fa);
        m.putIfAbsent("src", 0x01010119);
        m.putIfAbsent("text", 0x0101014f);
        m.putIfAbsent("hint", 0x01010150);
        m.putIfAbsent("layout_weight", 0x01010181);
        m.putIfAbsent("minSdkVersion", 0x0101020c);
        m.putIfAbsent("versionCode", 0x0101021b);
        m.putIfAbsent("versionName", 0x0101021c);
        m.putIfAbsent("targetSdkVersion", 0x01010270);
        m.putIfAbsent("allowBackup", 0x01010280);
        m.putIfAbsent("supportsRtl", 0x010103af);
        m.putIfAbsent("elevation", 0x01010440);
    }
}
