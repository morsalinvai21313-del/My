package com.example.ide.resources;

import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;

import com.example.R;
import com.example.ide.model.ResourceItem;

import java.util.List;

/**
 * RecyclerView adapter displaying resource previews (images, color swatches, fonts, XMLs, strings).
 */
public class ResourceAdapter extends RecyclerView.Adapter<ResourceAdapter.ResVH> {

    public interface Listener {
        void onItemClick(ResourceItem item);
        void onReplaceClick(ResourceItem item);
        void onRenameClick(ResourceItem item);
        void onDeleteClick(ResourceItem item);
    }

    private final List<ResourceItem> items;
    private final Listener listener;

    public ResourceAdapter(List<ResourceItem> items, Listener listener) {
        this.items = items;
        this.listener = listener;
    }

    @NonNull
    @Override
    public ResVH onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        View v = LayoutInflater.from(parent.getContext()).inflate(R.layout.item_resource, parent, false);
        return new ResVH(v);
    }

    @Override
    public void onBindViewHolder(@NonNull ResVH holder, int position) {
        ResourceItem item = items.get(position);
        holder.tvName.setText(item.name);
        holder.tvPreview.setText(item.valuePreview);
        holder.colorSwatch.setVisibility(View.GONE);
        holder.ivThumb.setVisibility(View.VISIBLE);

        if (item.category == ResourceItem.Category.COLOR) {
            holder.ivThumb.setVisibility(View.GONE);
            holder.colorSwatch.setVisibility(View.VISIBLE);
            try {
                holder.colorSwatch.setBackgroundColor(Color.parseColor(item.valuePreview));
            } catch (Exception e) {
                holder.colorSwatch.setBackgroundColor(Color.GRAY);
            }
        } else if (item.category == ResourceItem.Category.DRAWABLE && !item.isValueEntry
                && (item.name.endsWith(".png") || item.name.endsWith(".jpg")
                || item.name.endsWith(".webp") || item.name.endsWith(".gif"))) {
            holder.ivThumb.setImageBitmap(BitmapFactory.decodeFile(item.file.getAbsolutePath()));
        } else if (item.category == ResourceItem.Category.LAYOUT) {
            holder.ivThumb.setImageResource(R.drawable.ic_design_layout);
        } else if (item.category == ResourceItem.Category.FONT) {
            holder.ivThumb.setImageResource(R.drawable.ic_code);
        } else {
            holder.ivThumb.setImageResource(R.drawable.ic_resources);
        }

        holder.itemView.setOnClickListener(v -> listener.onItemClick(item));
        holder.btnReplace.setVisibility(item.isValueEntry ? View.GONE : View.VISIBLE);
        holder.btnReplace.setOnClickListener(v -> listener.onReplaceClick(item));
        holder.btnRename.setVisibility(item.isValueEntry ? View.GONE : View.VISIBLE);
        holder.btnRename.setOnClickListener(v -> listener.onRenameClick(item));
        holder.btnDelete.setOnClickListener(v -> listener.onDeleteClick(item));
    }

    @Override
    public int getItemCount() {
        return items.size();
    }

    static class ResVH extends RecyclerView.ViewHolder {
        final ImageView ivThumb;
        final View colorSwatch;
        final TextView tvName;
        final TextView tvPreview;
        final ImageButton btnReplace;
        final ImageButton btnRename;
        final ImageButton btnDelete;

        ResVH(@NonNull View itemView) {
            super(itemView);
            ivThumb = itemView.findViewById(R.id.ivResThumb);
            colorSwatch = itemView.findViewById(R.id.viewColorSwatch);
            tvName = itemView.findViewById(R.id.tvResName);
            tvPreview = itemView.findViewById(R.id.tvResPreview);
            btnReplace = itemView.findViewById(R.id.btnResReplace);
            btnRename = itemView.findViewById(R.id.btnResRename);
            btnDelete = itemView.findViewById(R.id.btnResDelete);
        }
    }
}
