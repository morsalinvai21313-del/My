package com.example.ide.editor;

import android.content.Context;

import java.io.BufferedInputStream;
import java.io.DataInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/**
 * Indexes all classes & packages from bundled assets/sdk/android-36.jar
 * and extracts real method/field signatures via Class reflection or JVM bytecode inspection.
 */
public final class SdkClassIndex {

    public static class MemberInfo {
        public final boolean isMethod;
        public final String name;
        public final String signature;
        public final String returnType;
        public final String paramList;

        public MemberInfo(boolean isMethod, String name, String signature, String returnType, String paramList) {
            this.isMethod = isMethod;
            this.name = name;
            this.signature = signature;
            this.returnType = returnType;
            this.paramList = paramList;
        }
    }

    private static volatile boolean indexed = false;
    private static final Map<String, List<String>> simpleNameToFqns = new HashMap<>();
    private static final Map<String, Set<String>> packageToSubpackages = new HashMap<>();
    private static final Map<String, List<String>> packageToClasses = new HashMap<>();
    private static final Map<String, List<MemberInfo>> memberCache = new HashMap<>();

    private SdkClassIndex() {}

    public static void ensureIndexed(Context context) {
        if (indexed || context == null) return;
        synchronized (SdkClassIndex.class) {
            if (indexed) return;
            try (InputStream raw = context.getAssets().open("sdk/android-36.jar");
                 ZipInputStream zis = new ZipInputStream(new BufferedInputStream(raw, 32768))) {
                ZipEntry entry;
                while ((entry = zis.getNextEntry()) != null) {
                    String name = entry.getName();
                    if (!name.endsWith(".class") || name.contains("$")) continue;
                    String fqn = name.substring(0, name.length() - 6).replace('/', '.');
                    int lastDot = fqn.lastIndexOf('.');
                    if (lastDot <= 0) continue;
                    String pkg = fqn.substring(0, lastDot);
                    String simple = fqn.substring(lastDot + 1);

                    simpleNameToFqns.computeIfAbsent(simple, k -> new ArrayList<>()).add(fqn);
                    packageToClasses.computeIfAbsent(pkg, k -> new ArrayList<>()).add(simple);

                    // Register parent package hierarchy
                    String cur = pkg;
                    while (true) {
                        int d = cur.lastIndexOf('.');
                        if (d <= 0) break;
                        String parent = cur.substring(0, d);
                        String child = cur.substring(d + 1);
                        packageToSubpackages.computeIfAbsent(parent, k -> new TreeSet<>()).add(child);
                        cur = parent;
                    }
                }
                indexed = true;
            } catch (Exception ignored) {
                seedMinimalFallback();
                indexed = true;
            }
        }
    }

    public static List<String> searchClassesByPrefix(Context context, String prefix) {
        ensureIndexed(context);
        if (prefix == null || prefix.isEmpty()) return Collections.emptyList();
        String lower = prefix.toLowerCase();
        List<String> exactStarts = new ArrayList<>();
        List<String> contains = new ArrayList<>();

        for (Map.Entry<String, List<String>> e : simpleNameToFqns.entrySet()) {
            String simple = e.getKey();
            String sLow = simple.toLowerCase();
            if (sLow.startsWith(lower)) {
                for (String fqn : e.getValue()) {
                    exactStarts.add(fqn);
                }
            } else if (lower.length() >= 3 && sLow.contains(lower)) {
                for (String fqn : e.getValue()) {
                    contains.add(fqn);
                }
            }
        }

        Collections.sort(exactStarts, (a, b) -> {
            int pa = scorePackagePriority(a);
            int pb = scorePackagePriority(b);
            if (pa != pb) return Integer.compare(pa, pb);
            return a.length() != b.length() ? Integer.compare(a.length(), b.length()) : a.compareTo(b);
        });
        Collections.sort(contains, (a, b) -> Integer.compare(scorePackagePriority(a), scorePackagePriority(b)));

        List<String> out = new ArrayList<>();
        out.addAll(exactStarts);
        for (String c : contains) {
            if (out.size() >= 24) break;
            out.add(c);
        }
        return out.size() > 24 ? out.subList(0, 24) : out;
    }

    public static List<String> getSubpackagesAndClasses(Context context, String packagePrefix) {
        ensureIndexed(context);
        String pkg = packagePrefix.endsWith(".") ? packagePrefix.substring(0, packagePrefix.length() - 1) : packagePrefix;
        String filter = "";
        int lastDot = pkg.lastIndexOf('.');
        List<String> results = new ArrayList<>();

        // Exact package match first
        Set<String> subs = packageToSubpackages.get(pkg);
        if (subs != null) {
            List<String> sortedSubs = new ArrayList<>(subs);
            if ("android".equals(pkg)) {
                Collections.sort(sortedSubs, (a, b) -> {
                    int pa = coreAndroidPkgOrder(a);
                    int pb = coreAndroidPkgOrder(b);
                    return pa != pb ? Integer.compare(pa, pb) : a.compareTo(b);
                });
            }
            for (String s : sortedSubs) results.add(pkg + "." + s + ".");
        }
        List<String> classes = packageToClasses.get(pkg);
        if (classes != null) {
            List<String> sorted = new ArrayList<>(classes);
            Collections.sort(sorted);
            for (String c : sorted) results.add(pkg + "." + c);
        }

        // Partial subpackage/class match if exact was empty
        if (results.isEmpty() && lastDot > 0) {
            String parent = pkg.substring(0, lastDot);
            filter = pkg.substring(lastDot + 1).toLowerCase();
            Set<String> parentSubs = packageToSubpackages.get(parent);
            if (parentSubs != null) {
                for (String s : parentSubs) {
                    if (s.toLowerCase().startsWith(filter)) results.add(parent + "." + s + ".");
                }
            }
            List<String> parentClasses = packageToClasses.get(parent);
            if (parentClasses != null) {
                for (String c : parentClasses) {
                    if (c.toLowerCase().startsWith(filter)) results.add(parent + "." + c);
                }
            }
        }
        return results.size() > 60 ? results.subList(0, 60) : results;
    }

    private static int coreAndroidPkgOrder(String sub) {
        switch (sub) {
            case "widget": return 0;
            case "view": return 1;
            case "app": return 2;
            case "os": return 3;
            case "content": return 4;
            case "graphics": return 5;
            case "util": return 6;
            case "text": return 7;
            default: return 10;
        }
    }

    public static String resolveFirstFqn(Context context, String simpleName, List<String> imports) {
        ensureIndexed(context);
        if (simpleName == null || simpleName.isEmpty()) return null;
        if (simpleName.contains(".")) return simpleName;

        if (imports != null) {
            for (String imp : imports) {
                if (imp.endsWith("." + simpleName)) return imp;
                if (imp.endsWith(".*")) {
                    String pkg = imp.substring(0, imp.length() - 2);
                    List<String> cls = packageToClasses.get(pkg);
                    if (cls != null && cls.contains(simpleName)) {
                        return pkg + "." + simpleName;
                    }
                }
            }
        }
        List<String> javaLang = packageToClasses.get("java.lang");
        if (javaLang != null && javaLang.contains(simpleName)) {
            return "java.lang." + simpleName;
        }
        List<String> candidates = simpleNameToFqns.get(simpleName);
        if (candidates != null && !candidates.isEmpty()) {
            List<String> sorted = new ArrayList<>(candidates);
            Collections.sort(sorted, (a, b) -> Integer.compare(scorePackagePriority(a), scorePackagePriority(b)));
            return sorted.get(0);
        }
        return null;
    }

    public static synchronized List<MemberInfo> getClassMembers(Context context, String fqn) {
        if (fqn == null || fqn.isEmpty()) return Collections.emptyList();
        List<MemberInfo> cached = memberCache.get(fqn);
        if (cached != null) return cached;

        List<MemberInfo> list = new ArrayList<>();
        Set<String> seen = new HashSet<>();

        // Strategy 1: Runtime class reflection (covers Android framework & java.* cleanly)
        try {
            Class<?> cls = Class.forName(fqn, false, SdkClassIndex.class.getClassLoader());
            for (Method m : cls.getMethods()) {
                if (m.getDeclaringClass() == Object.class && !"toString".equals(m.getName()) && !"equals".equals(m.getName())) {
                    continue;
                }
                Class<?>[] pTypes = m.getParameterTypes();
                StringBuilder params = new StringBuilder();
                for (int i = 0; i < pTypes.length; i++) {
                    if (i > 0) params.append(", ");
                    params.append(pTypes[i].getSimpleName());
                }
                String sig = m.getName() + "(" + params + ")";
                if (seen.add(sig)) {
                    list.add(new MemberInfo(true, m.getName(), sig, m.getReturnType().getSimpleName(), params.toString()));
                }
            }
            for (Field f : cls.getFields()) {
                if (Modifier.isPublic(f.getModifiers())) {
                    String sig = f.getName();
                    if (seen.add("F:" + sig)) {
                        list.add(new MemberInfo(false, f.getName(), sig, f.getType().getSimpleName(), ""));
                    }
                }
            }
        } catch (Throwable ignored) {
            // Strategy 2: Parse bytecode entry directly from bundled assets/sdk/android-36.jar
            if (context != null) {
                readMembersFromSdkJar(context, fqn, list, seen);
            }
        }

        Collections.sort(list, (a, b) -> {
            if (a.isMethod != b.isMethod) return a.isMethod ? 1 : -1;
            return a.name.compareTo(b.name);
        });
        memberCache.put(fqn, list);
        return list;
    }

    private static void readMembersFromSdkJar(Context context, String fqn,
                                              List<MemberInfo> out, Set<String> seen) {
        String entryPath = fqn.replace('.', '/') + ".class";
        try (InputStream raw = context.getAssets().open("sdk/android-36.jar");
             ZipInputStream zis = new ZipInputStream(new BufferedInputStream(raw, 32768))) {
            ZipEntry entry;
            while ((entry = zis.getNextEntry()) != null) {
                if (entryPath.equals(entry.getName())) {
                    parseClassFileMembers(zis, out, seen);
                    break;
                }
            }
        } catch (Exception ignored) {}
    }

    private static void parseClassFileMembers(InputStream in, List<MemberInfo> out, Set<String> seen) throws IOException {
        DataInputStream dis = new DataInputStream(in);
        int magic = dis.readInt();
        if (magic != 0xCAFEBABE) return;
        dis.readUnsignedShort(); // minor
        dis.readUnsignedShort(); // major
        int cpCount = dis.readUnsignedShort();
        String[] utf8 = new String[cpCount];
        for (int i = 1; i < cpCount; i++) {
            int tag = dis.readUnsignedByte();
            switch (tag) {
                case 1: // Utf8
                    utf8[i] = dis.readUTF();
                    break;
                case 3:
                case 4:
                    dis.readInt();
                    break;
                case 5:
                case 6:
                    dis.readLong();
                    i++;
                    break;
                case 7:
                case 8:
                case 16:
                case 19:
                case 20:
                    dis.readUnsignedShort();
                    break;
                case 15:
                    dis.readUnsignedByte();
                    dis.readUnsignedShort();
                    break;
                case 9:
                case 10:
                case 11:
                case 12:
                case 17:
                case 18:
                    dis.readUnsignedShort();
                    dis.readUnsignedShort();
                    break;
                default:
                    return;
            }
        }
        dis.readUnsignedShort(); // access_flags
        dis.readUnsignedShort(); // this_class
        dis.readUnsignedShort(); // super_class
        int ifaceCount = dis.readUnsignedShort();
        for (int i = 0; i < ifaceCount; i++) dis.readUnsignedShort();

        // Fields
        int fieldsCount = dis.readUnsignedShort();
        for (int i = 0; i < fieldsCount; i++) {
            int acc = dis.readUnsignedShort();
            int nameIdx = dis.readUnsignedShort();
            int descIdx = dis.readUnsignedShort();
            skipAttributes(dis);
            if ((acc & 0x0001) != 0 && nameIdx < cpCount && descIdx < cpCount && utf8[nameIdx] != null) {
                String fname = utf8[nameIdx];
                String ftype = decodeSingleType(utf8[descIdx]);
                if (seen.add("F:" + fname)) {
                    out.add(new MemberInfo(false, fname, fname, ftype, ""));
                }
            }
        }

        // Methods
        int methodsCount = dis.readUnsignedShort();
        for (int i = 0; i < methodsCount; i++) {
            int acc = dis.readUnsignedShort();
            int nameIdx = dis.readUnsignedShort();
            int descIdx = dis.readUnsignedShort();
            skipAttributes(dis);
            if ((acc & 0x0001) != 0 && nameIdx < cpCount && descIdx < cpCount && utf8[nameIdx] != null && utf8[descIdx] != null) {
                String mname = utf8[nameIdx];
                if (mname.startsWith("<")) continue;
                String desc = utf8[descIdx];
                int close = desc.indexOf(')');
                if (close > 0) {
                    String params = decodeParamList(desc.substring(1, close));
                    String ret = decodeSingleType(desc.substring(close + 1));
                    String sig = mname + "(" + params + ")";
                    if (seen.add(sig)) {
                        out.add(new MemberInfo(true, mname, sig, ret, params));
                    }
                }
            }
        }
    }

    private static void skipAttributes(DataInputStream dis) throws IOException {
        int attrCount = dis.readUnsignedShort();
        for (int a = 0; a < attrCount; a++) {
            dis.readUnsignedShort();
            int len = dis.readInt();
            int skipped = 0;
            while (skipped < len) {
                int s = dis.skipBytes(len - skipped);
                if (s <= 0) {
                    if (dis.read() < 0) break;
                    skipped++;
                } else {
                    skipped += s;
                }
            }
        }
    }

    private static String decodeParamList(String raw) {
        List<String> list = new ArrayList<>();
        int i = 0;
        while (i < raw.length()) {
            int arr = 0;
            while (i < raw.length() && raw.charAt(i) == '[') { arr++; i++; }
            if (i >= raw.length()) break;
            char c = raw.charAt(i++);
            String base;
            if (c == 'L') {
                int semi = raw.indexOf(';', i);
                if (semi < 0) break;
                String cls = raw.substring(i, semi);
                int sl = cls.lastIndexOf('/');
                base = sl >= 0 ? cls.substring(sl + 1) : cls;
                i = semi + 1;
            } else {
                base = primitiveName(c);
            }
            StringBuilder sb = new StringBuilder(base);
            for (int a = 0; a < arr; a++) sb.append("[]");
            list.add(sb.toString());
        }
        return String.join(", ", list);
    }

    private static String decodeSingleType(String raw) {
        if (raw == null || raw.isEmpty()) return "Object";
        int arr = 0;
        int i = 0;
        while (i < raw.length() && raw.charAt(i) == '[') { arr++; i++; }
        if (i >= raw.length()) return "Object";
        char c = raw.charAt(i);
        String base;
        if (c == 'L') {
            int semi = raw.indexOf(';', i);
            String cls = semi > i ? raw.substring(i + 1, semi) : raw.substring(i + 1);
            int sl = cls.lastIndexOf('/');
            base = sl >= 0 ? cls.substring(sl + 1) : cls;
        } else {
            base = primitiveName(c);
        }
        StringBuilder sb = new StringBuilder(base);
        for (int a = 0; a < arr; a++) sb.append("[]");
        return sb.toString();
    }

    private static String primitiveName(char c) {
        switch (c) {
            case 'V': return "void";
            case 'Z': return "boolean";
            case 'I': return "int";
            case 'J': return "long";
            case 'F': return "float";
            case 'D': return "double";
            case 'B': return "byte";
            case 'C': return "char";
            case 'S': return "short";
            default: return "Object";
        }
    }

    private static int scorePackagePriority(String fqn) {
        if (fqn.startsWith("android.widget.")) return 0;
        if (fqn.startsWith("android.view.")) return 1;
        if (fqn.startsWith("android.app.")) return 2;
        if (fqn.startsWith("android.content.")) return 3;
        if (fqn.startsWith("android.os.")) return 4;
        if (fqn.startsWith("android.graphics.")) return 5;
        if (fqn.startsWith("java.lang.")) return 6;
        if (fqn.startsWith("java.util.")) return 7;
        if (fqn.startsWith("android.")) return 8;
        if (fqn.startsWith("androidx.")) return 9;
        return 12;
    }

    private static void seedMinimalFallback() {
        String[] core = {
                "android.app.Activity", "android.os.Bundle", "android.view.View",
                "android.widget.TextView", "android.widget.Button", "android.widget.EditText",
                "android.widget.ImageView", "android.widget.LinearLayout", "android.widget.Toast",
                "android.content.Intent", "android.content.Context", "android.util.Log",
                "java.lang.String", "java.util.List", "java.util.ArrayList"
        };
        for (String fqn : core) {
            int dot = fqn.lastIndexOf('.');
            String pkg = fqn.substring(0, dot);
            String simple = fqn.substring(dot + 1);
            simpleNameToFqns.computeIfAbsent(simple, k -> new ArrayList<>()).add(fqn);
            packageToClasses.computeIfAbsent(pkg, k -> new ArrayList<>()).add(simple);
        }
        packageToSubpackages.computeIfAbsent("android", k -> new TreeSet<>()).add("app");
        packageToSubpackages.computeIfAbsent("android", k -> new TreeSet<>()).add("os");
        packageToSubpackages.computeIfAbsent("android", k -> new TreeSet<>()).add("view");
        packageToSubpackages.computeIfAbsent("android", k -> new TreeSet<>()).add("widget");
        packageToSubpackages.computeIfAbsent("android", k -> new TreeSet<>()).add("content");
        packageToSubpackages.computeIfAbsent("android", k -> new TreeSet<>()).add("util");
    }
}
