package com.example.ide.editor;

import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.core.content.ContextCompat;
import androidx.recyclerview.widget.RecyclerView;

import com.example.R;

import java.io.File;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Expandable project file explorer tree adapter for the IDE navigation drawer.
 */
public class ProjectFileTreeAdapter extends RecyclerView.Adapter<ProjectFileTreeAdapter.FileVH> {

    public static class TreeNode {
        public final File file;
        public final int depth;
        public final boolean isDirectory;
        public boolean expanded;

        public TreeNode(File file, int depth, boolean isDirectory, boolean expanded) {
            this.file = file;
            this.depth = depth;
            this.isDirectory = isDirectory;
            this.expanded = expanded;
        }
    }

    public interface OnFileTreeListener {
        void onFileClicked(File file);
        void onFileLongClicked(File file);
    }

    private File rootDir;
    private final List<TreeNode> visibleNodes = new ArrayList<>();
    private final Set<String> expandedPaths = new HashSet<>();
    private final OnFileTreeListener listener;
    private String filterQuery = "";

    public ProjectFileTreeAdapter(OnFileTreeListener listener) {
        this.listener = listener;
    }

    public void setRootDirectory(File rootDir) {
        this.rootDir = rootDir;
        if (rootDir != null) {
            expandedPaths.add(rootDir.getAbsolutePath());
            expandedPaths.add(new File(rootDir, "app").getAbsolutePath());
            expandedPaths.add(new File(rootDir, "app/src").getAbsolutePath());
            expandedPaths.add(new File(rootDir, "app/src/main").getAbsolutePath());
            expandedPaths.add(new File(rootDir, "app/src/main/res").getAbsolutePath());
            expandedPaths.add(new File(rootDir, "app/src/main/res/layout").getAbsolutePath());
            expandedPaths.add(new File(rootDir, "app/src/main/java").getAbsolutePath());
        }
        rebuildTree();
    }

    public void setFilterQuery(String query) {
        this.filterQuery = query == null ? "" : query.trim().toLowerCase();
        rebuildTree();
    }

    public void rebuildTree() {
        visibleNodes.clear();
        if (rootDir != null && rootDir.exists()) {
            if (!filterQuery.isEmpty()) {
                collectMatchingFiles(rootDir, 0);
            } else {
                collectTree(rootDir, 0);
            }
        }
        notifyDataSetChanged();
    }

    private void collectTree(File dir, int depth) {
        File[] children = dir.listFiles();
        if (children == null) return;
        Arrays.sort(children, (a, b) -> {
            if (a.isDirectory() != b.isDirectory()) return a.isDirectory() ? -1 : 1;
            return a.getName().compareToIgnoreCase(b.getName());
        });
        for (File child : children) {
            String name = child.getName();
            if (name.equals("build") || name.equals("droidforge.json")) continue;
            boolean isDir = child.isDirectory();
            boolean exp = isDir && expandedPaths.contains(child.getAbsolutePath());
            visibleNodes.add(new TreeNode(child, depth, isDir, exp));
            if (isDir && exp) {
                collectTree(child, depth + 1);
            }
        }
    }

    private void collectMatchingFiles(File dir, int depth) {
        File[] children = dir.listFiles();
        if (children == null) return;
        for (File child : children) {
            if (child.getName().equals("build")) continue;
            if (child.isDirectory()) {
                collectMatchingFiles(child, depth);
            } else if (child.getName().toLowerCase().contains(filterQuery)) {
                visibleNodes.add(new TreeNode(child, 0, false, false));
            }
        }
    }

    @NonNull
    @Override
    public FileVH onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        View v = LayoutInflater.from(parent.getContext()).inflate(R.layout.item_file_tree, parent, false);
        return new FileVH(v);
    }

    @Override
    public void onBindViewHolder(@NonNull FileVH holder, int position) {
        TreeNode node = visibleNodes.get(position);
        float density = holder.itemView.getResources().getDisplayMetrics().density;
        holder.itemView.setPadding((int) ((12 + node.depth * 16) * density), 0, (int) (12 * density), 0);
        holder.tvName.setText(node.file.getName());

        String lowerName = node.file.getName().toLowerCase();
        if (node.isDirectory) {
            holder.ivIcon.setImageResource(R.drawable.ic_folder);
            holder.ivIcon.setColorFilter(ContextCompat.getColor(holder.itemView.getContext(), R.color.ide_warning));
        } else if (lowerName.endsWith(".java")) {
            holder.ivIcon.setImageResource(R.drawable.ic_code);
            holder.ivIcon.setColorFilter(ContextCompat.getColor(holder.itemView.getContext(), R.color.ide_primary));
        } else if ("androidmanifest.xml".equals(lowerName)) {
            holder.ivIcon.setImageResource(R.drawable.ic_manifest);
            holder.ivIcon.setColorFilter(ContextCompat.getColor(holder.itemView.getContext(), R.color.ide_error));
        } else if (lowerName.endsWith(".xml")) {
            holder.ivIcon.setImageResource(R.drawable.ic_design_layout);
            holder.ivIcon.setColorFilter(ContextCompat.getColor(holder.itemView.getContext(), R.color.ide_secondary));
        } else if (lowerName.endsWith(".png") || lowerName.endsWith(".jpg")
                || lowerName.endsWith(".jpeg") || lowerName.endsWith(".webp") || lowerName.endsWith(".gif")) {
            holder.ivIcon.setImageResource(R.drawable.ic_resources);
            holder.ivIcon.setColorFilter(ContextCompat.getColor(holder.itemView.getContext(), R.color.ide_secondary));
        } else if (lowerName.endsWith(".gradle") || lowerName.endsWith(".properties")
                || lowerName.endsWith(".json") || lowerName.endsWith(".pro")) {
            holder.ivIcon.setImageResource(R.drawable.ic_settings);
            holder.ivIcon.setColorFilter(ContextCompat.getColor(holder.itemView.getContext(), R.color.ide_primary));
        } else {
            holder.ivIcon.setImageResource(R.drawable.ic_manifest);
            holder.ivIcon.setColorFilter(ContextCompat.getColor(holder.itemView.getContext(), R.color.ide_text_secondary));
        }

        holder.itemView.setOnClickListener(v -> {
            if (node.isDirectory) {
                String p = node.file.getAbsolutePath();
                if (expandedPaths.contains(p)) expandedPaths.remove(p);
                else expandedPaths.add(p);
                rebuildTree();
            } else {
                listener.onFileClicked(node.file);
            }
        });
        holder.itemView.setOnLongClickListener(v -> {
            listener.onFileLongClicked(node.file);
            return true;
        });
    }

    @Override
    public int getItemCount() {
        return visibleNodes.size();
    }

    static class FileVH extends RecyclerView.ViewHolder {
        final ImageView ivIcon;
        final TextView tvName;

        FileVH(@NonNull View itemView) {
            super(itemView);
            ivIcon = itemView.findViewById(R.id.ivFileIcon);
            tvName = itemView.findViewById(R.id.tvFileName);
        }
    }
}
