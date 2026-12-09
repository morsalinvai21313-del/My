package com.example.ide.editor;

import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageButton;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.core.content.ContextCompat;
import androidx.recyclerview.widget.RecyclerView;

import com.example.R;
import com.example.ide.model.EditorTab;

import java.util.List;

/**
 * Horizontal tab strip adapter for open files inside the IDE workspace.
 */
public class EditorTabsAdapter extends RecyclerView.Adapter<EditorTabsAdapter.TabVH> {

    public interface OnTabActionListener {
        void onTabSelected(int position);
        void onTabClosed(int position);
    }

    private final List<EditorTab> tabs;
    private int activeIndex = 0;
    private final OnTabActionListener listener;

    public EditorTabsAdapter(List<EditorTab> tabs, OnTabActionListener listener) {
        this.tabs = tabs;
        this.listener = listener;
    }

    public void setActiveIndex(int activeIndex) {
        this.activeIndex = activeIndex;
        notifyDataSetChanged();
    }

    @NonNull
    @Override
    public TabVH onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        View v = LayoutInflater.from(parent.getContext()).inflate(R.layout.item_editor_tab, parent, false);
        return new TabVH(v);
    }

    @Override
    public void onBindViewHolder(@NonNull TabVH holder, int position) {
        EditorTab tab = tabs.get(position);
        boolean active = position == activeIndex;
        String title = tab.isDirty() ? "• " + tab.getTitle() : tab.getTitle();
        holder.tvTitle.setText(title);
        holder.tvTitle.setTextColor(ContextCompat.getColor(holder.itemView.getContext(),
                active ? R.color.ide_primary : R.color.ide_text_secondary));
        holder.indicator.setVisibility(active ? View.VISIBLE : View.INVISIBLE);
        holder.itemView.setBackgroundColor(ContextCompat.getColor(holder.itemView.getContext(),
                active ? R.color.ide_surface_elevated : R.color.ide_surface));

        holder.itemView.setOnClickListener(v -> {
            int pos = holder.getBindingAdapterPosition();
            if (pos != RecyclerView.NO_POSITION) listener.onTabSelected(pos);
        });
        holder.btnClose.setOnClickListener(v -> {
            int pos = holder.getBindingAdapterPosition();
            if (pos != RecyclerView.NO_POSITION) listener.onTabClosed(pos);
        });
    }

    @Override
    public int getItemCount() {
        return tabs.size();
    }

    static class TabVH extends RecyclerView.ViewHolder {
        final TextView tvTitle;
        final ImageButton btnClose;
        final View indicator;

        TabVH(@NonNull View itemView) {
            super(itemView);
            tvTitle = itemView.findViewById(R.id.tvTabTitle);
            btnClose = itemView.findViewById(R.id.btnCloseTab);
            indicator = itemView.findViewById(R.id.tabActiveIndicator);
        }
    }
}
