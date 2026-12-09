package com.example.ide.editor;

import android.content.Context;

import com.example.ide.project.FileUtils;

import java.io.File;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Analyzes project Java source files and res/ directories to provide:
 * - Dynamic project resource indexing (@drawable/, @string/, @color/, @dimen/, @layout/, @id/, R.*)
 * - Variable/field/method parsing for member completion
 * - Go to Definition navigation across Java files and XML resources
 */
public final class ProjectSourceIndex {

    public static class ResourceIndex {
        public final Set<String> drawables = new LinkedHashSet<>();
        public final Set<String> layouts = new LinkedHashSet<>();
        public final Set<String> strings = new LinkedHashSet<>();
        public final Set<String> colors = new LinkedHashSet<>();
        public final Set<String> dimens = new LinkedHashSet<>();
        public final Set<String> styles = new LinkedHashSet<>();
        public final Set<String> ids = new LinkedHashSet<>();
        public final Set<String> menus = new LinkedHashSet<>();
    }

    public static class DefinitionTarget {
        public final File file;
        public final int line;
        public final String summary;

        public DefinitionTarget(File file, int line, String summary) {
            this.file = file;
            this.line = line;
            this.summary = summary;
        }
    }

    private ProjectSourceIndex() {}

    public static ResourceIndex scanResources(File projectDir) {
        ResourceIndex idx = new ResourceIndex();
        if (projectDir == null) return idx;
        File resDir = new File(projectDir, "app/src/main/res");
        if (!resDir.exists()) return idx;

        scanResFiles(new File(resDir, "drawable"), idx.drawables);
        scanResFiles(new File(resDir, "mipmap"), idx.drawables);
        scanResFiles(new File(resDir, "layout"), idx.layouts);
        scanResFiles(new File(resDir, "menu"), idx.menus);

        // Scan @+id/... in layouts and menus
        Pattern idPat = Pattern.compile("@\\+id/([A-Za-z0-9_]+)");
        scanIdsInDir(new File(resDir, "layout"), idPat, idx.ids);
        scanIdsInDir(new File(resDir, "menu"), idPat, idx.ids);

        // Scan res/values/*.xml
        File valuesDir = new File(resDir, "values");
        if (valuesDir.exists() && valuesDir.isDirectory()) {
            File[] files = valuesDir.listFiles();
            if (files != null) {
                Pattern valPat = Pattern.compile("<(string|color|dimen|style)\\s+[^>]*name\\s*=\\s*\"([^\"]+)\"");
                for (File vf : files) {
                    if (!vf.getName().endsWith(".xml")) continue;
                    try {
                        String content = FileUtils.readText(vf);
                        Matcher m = valPat.matcher(content);
                        while (m.find()) {
                            String type = m.group(1);
                            String name = m.group(2);
                            if ("string".equals(type)) idx.strings.add(name);
                            else if ("color".equals(type)) idx.colors.add(name);
                            else if ("dimen".equals(type)) idx.dimens.add(name);
                            else if ("style".equals(type)) idx.styles.add(name);
                        }
                    } catch (Exception ignored) {}
                }
            }
        }
        return idx;
    }

    private static void scanResFiles(File dir, Set<String> target) {
        if (!dir.exists() || !dir.isDirectory()) return;
        File[] files = dir.listFiles();
        if (files == null) return;
        for (File f : files) {
            if (!f.isFile()) continue;
            String n = f.getName();
            int dot = n.lastIndexOf('.');
            if (dot > 0) n = n.substring(0, dot);
            target.add(n);
        }
    }

    private static void scanIdsInDir(File dir, Pattern idPat, Set<String> out) {
        if (!dir.exists() || !dir.isDirectory()) return;
        File[] files = dir.listFiles();
        if (files == null) return;
        for (File f : files) {
            if (!f.isFile() || !f.getName().endsWith(".xml")) continue;
            try {
                Matcher m = idPat.matcher(FileUtils.readText(f));
                while (m.find()) out.add(m.group(1));
            } catch (Exception ignored) {}
        }
    }

    public static List<String> extractImports(String javaSource) {
        List<String> list = new ArrayList<>();
        if (javaSource == null) return list;
        Matcher m = Pattern.compile("^\\s*import\\s+([\\w.*]+)\\s*;", Pattern.MULTILINE).matcher(javaSource);
        while (m.find()) list.add(m.group(1));
        return list;
    }

    public static Map<String, String> extractDeclaredVariables(String javaSource) {
        Map<String, String> vars = new LinkedHashMap<>();
        if (javaSource == null) return vars;
        // Match field/local declarations & parameters: Type name (=|;|,|))
        Pattern p = Pattern.compile("\\b([A-Z][A-Za-z0-9_<>]*)\\s+([a-z_][A-Za-z0-9_]*)\\s*(?:[=;,)])");
        Matcher m = p.matcher(javaSource);
        while (m.find()) {
            String type = m.group(1).replaceAll("<.*>", "");
            String varName = m.group(2);
            if (!"return".equals(varName) && !"new".equals(varName)) {
                vars.put(varName, type);
            }
        }
        // Also extract Activity's own superclass
        Matcher ext = Pattern.compile("class\\s+([A-Za-z0-9_]+)\\s+extends\\s+([A-Za-z0-9_.]+)").matcher(javaSource);
        if (ext.find()) {
            vars.put("this", ext.group(2));
            vars.put("super", ext.group(2));
        }
        return vars;
    }

    public static List<String> extractDeclaredMethodNames(String javaSource) {
        List<String> list = new ArrayList<>();
        if (javaSource == null) return list;
        Pattern p = Pattern.compile("(?:public|private|protected|static|\\s)+[\\w<>\\[\\]]+\\s+([a-z_][A-Za-z0-9_]*)\\s*\\([^)]*\\)\\s*\\{");
        Matcher m = p.matcher(javaSource);
        while (m.find()) {
            String name = m.group(1);
            if (!list.contains(name)) list.add(name);
        }
        return list;
    }

    public static DefinitionTarget findDefinition(Context context, File projectDir, File currentFile,
                                                  String sourceText, int cursorPos) {
        if (sourceText == null || sourceText.isEmpty()) return null;
        int pos = Math.max(0, Math.min(cursorPos, sourceText.length()));

        // Check XML/Java resource reference around cursor (@layout/foo, R.layout.foo, etc.)
        int s = pos;
        while (s > 0 && isRefChar(sourceText.charAt(s - 1))) s--;
        int e = pos;
        while (e < sourceText.length() && isRefChar(sourceText.charAt(e))) e++;
        String token = sourceText.substring(s, e);

        if (projectDir != null) {
            File resDir = new File(projectDir, "app/src/main/res");
            if (token.startsWith("R.layout.") || token.startsWith("@layout/")) {
                String name = token.substring(token.lastIndexOf(token.startsWith("R.") ? '.' : '/') + 1);
                File f = new File(resDir, "layout/" + name + ".xml");
                if (f.exists()) return new DefinitionTarget(f, 1, "Layout XML: " + f.getName());
            } else if (token.startsWith("R.drawable.") || token.startsWith("@drawable/")) {
                String name = token.substring(token.lastIndexOf(token.startsWith("R.") ? '.' : '/') + 1);
                File dDir = new File(resDir, "drawable");
                if (dDir.exists()) {
                    File[] list = dDir.listFiles();
                    if (list != null) {
                        for (File f : list) {
                            String base = f.getName().contains(".")
                                    ? f.getName().substring(0, f.getName().lastIndexOf('.')) : f.getName();
                            if (base.equals(name)) return new DefinitionTarget(f, 1, "Drawable: " + f.getName());
                        }
                    }
                }
            } else if (token.startsWith("R.string.") || token.startsWith("@string/")
                    || token.startsWith("R.color.") || token.startsWith("@color/")
                    || token.startsWith("R.dimen.") || token.startsWith("@dimen/")) {
                String name = token.substring(token.lastIndexOf(token.startsWith("R.") ? '.' : '/') + 1);
                File valuesDir = new File(resDir, "values");
                DefinitionTarget resHit = searchInDirForPattern(valuesDir, ".xml", "name=\"" + name + "\"", "Resource: " + name);
                if (resHit != null) return resHit;
            } else if (token.startsWith("R.id.") || token.startsWith("@id/") || token.startsWith("@+id/")) {
                String name = token.substring(token.lastIndexOf(token.startsWith("R.") ? '.' : '/') + 1);
                DefinitionTarget idHit = searchInDirForPattern(new File(resDir, "layout"), ".xml", "@+id/" + name, "View ID: " + name);
                if (idHit != null) return idHit;
            }
        }

        // Extract simple word under cursor
        int ws = pos;
        while (ws > 0 && Character.isJavaIdentifierPart(sourceText.charAt(ws - 1))) ws--;
        int we = pos;
        while (we < sourceText.length() && Character.isJavaIdentifierPart(sourceText.charAt(we))) we++;
        String word = sourceText.substring(ws, we);
        if (word.isEmpty()) return null;

        // 1. Search current file for variable/field/method/class declaration
        int localLine = findJavaDeclarationLine(sourceText, word);
        if (localLine > 0 && currentFile != null) {
            return new DefinitionTarget(currentFile, localLine, "Declared in " + currentFile.getName() + " at line " + localLine);
        }

        // 2. Search all project Java files
        if (projectDir != null) {
            List<File> javaFiles = new ArrayList<>();
            collectJavaFiles(new File(projectDir, "app/src/main/java"), javaFiles);
            for (File jf : javaFiles) {
                try {
                    String txt = FileUtils.readText(jf);
                    int ln = findJavaDeclarationLine(txt, word);
                    if (ln > 0) {
                        return new DefinitionTarget(jf, ln, "Defined in " + jf.getName() + ":" + ln);
                    }
                } catch (Exception ignored) {}
            }
        }

        // 3. SDK class documentation lookup
        if (context != null) {
            String fqn = SdkClassIndex.resolveFirstFqn(context, word, extractImports(sourceText));
            if (fqn != null) {
                List<SdkClassIndex.MemberInfo> members = SdkClassIndex.getClassMembers(context, fqn);
                return new DefinitionTarget(null, 1, "Android SDK Class: " + fqn + " (" + members.size() + " public members)");
            }
        }

        return null;
    }

    private static boolean isRefChar(char c) {
        return Character.isLetterOrDigit(c) || c == '_' || c == '.' || c == '@' || c == '/' || c == '+';
    }

    private static DefinitionTarget searchInDirForPattern(File dir, String ext, String needle, String label) {
        if (!dir.exists() || !dir.isDirectory()) return null;
        File[] files = dir.listFiles();
        if (files == null) return null;
        for (File f : files) {
            if (!f.isFile() || !f.getName().endsWith(ext)) continue;
            try {
                String[] lines = FileUtils.readText(f).split("\n", -1);
                for (int i = 0; i < lines.length; i++) {
                    if (lines[i].contains(needle)) {
                        return new DefinitionTarget(f, i + 1, label + " in " + f.getName() + ":" + (i + 1));
                    }
                }
            } catch (Exception ignored) {}
        }
        return null;
    }

    private static int findJavaDeclarationLine(String source, String symbol) {
        String[] lines = source.split("\n", -1);
        Pattern decl = Pattern.compile(
                "(?:class|interface|enum)\\s+" + Pattern.quote(symbol) + "\\b"
                        + "|[A-Za-z0-9_<>\\[\\]]+\\s+" + Pattern.quote(symbol) + "\\s*(?:[=;,()]|\\()");
        for (int i = 0; i < lines.length; i++) {
            if (decl.matcher(lines[i]).find()) {
                return i + 1;
            }
        }
        return -1;
    }

    private static void collectJavaFiles(File dir, List<File> out) {
        if (!dir.exists() || !dir.isDirectory()) return;
        File[] files = dir.listFiles();
        if (files == null) return;
        for (File f : files) {
            if (f.isDirectory()) collectJavaFiles(f, out);
            else if (f.getName().endsWith(".java")) out.add(f);
        }
    }
}
