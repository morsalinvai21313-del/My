package com.example.ide.designer;

import android.content.ClipData;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;

import com.example.R;

import java.util.Arrays;
import java.util.List;

/**
 * Palette of UI widgets & ViewGroup containers supporting both tap-to-add and drag-and-drop placement.
 */
public class ComponentPaletteAdapter extends RecyclerView.Adapter<ComponentPaletteAdapter.PaletteVH> {

    public interface OnPaletteClickListener {
        void onComponentClicked(String tagName);
    }

    public static final List<String> COMPONENTS = Arrays.asList(
            "TextView",
            "Button",
            "EditText",
            "ImageView",
            "CardView",
            "LinearLayout",
            "RelativeLayout",
            "FrameLayout",
            "ScrollView",
            "RecyclerView",
            "ConstraintLayout"
    );

    private final OnPaletteClickListener listener;

    public ComponentPaletteAdapter(OnPaletteClickListener listener) {
        this.listener = listener;
    }

    @NonNull
    @Override
    public PaletteVH onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        View v = LayoutInflater.from(parent.getContext()).inflate(R.layout.item_palette_widget, parent, false);
        return new PaletteVH(v);
    }

    @Override
    public void onBindViewHolder(@NonNull PaletteVH holder, int position) {
        String tag = COMPONENTS.get(position);
        holder.tvLabel.setText(tag);
        holder.itemView.setOnClickListener(v -> listener.onComponentClicked(tag));
        holder.itemView.setOnLongClickListener(v -> {
            ClipData data = ClipData.newPlainText("widget_tag", tag);
            View.DragShadowBuilder shadow = new View.DragShadowBuilder(v);
            v.startDragAndDrop(data, shadow, tag, 0);
            return true;
        });
    }

    @Override
    public int getItemCount() {
        return COMPONENTS.size();
    }

    static class PaletteVH extends RecyclerView.ViewHolder {
        final TextView tvLabel;

        PaletteVH(@NonNull View itemView) {
            super(itemView);
            tvLabel = itemView.findViewById(R.id.tvPaletteName);
        }
    }
}
