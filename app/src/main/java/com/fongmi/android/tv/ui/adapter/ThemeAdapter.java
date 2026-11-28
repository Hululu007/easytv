package com.fongmi.android.tv.ui.adapter;


import androidx.appcompat.widget.AppCompatImageView;
import android.graphics.drawable.GradientDrawable;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;

import android.view.View;
import com.fongmi.android.tv.databinding.AdapterThemeTvBinding;
import com.fongmi.android.tv.databinding.AdapterThemePhoneBinding;
import com.fongmi.android.tv.device.DeviceModePolicy;
import com.fongmi.android.tv.setting.Setting;
import com.github.bassaer.library.MDColor;

public class ThemeAdapter extends RecyclerView.Adapter<ThemeAdapter.ViewHolder> {

    private final OnClickListener listener;
    private int selected;
    private final int[] mItems;

    public ThemeAdapter(OnClickListener listener, int[] items, int selected) {
        this.listener = listener;
        this.selected = selected;
        this.mItems = items;
    }

    public void setSelected(int color) {
        selected = color;
        notifyDataSetChanged();
    }

    public interface OnClickListener {

        void onItemClick(int color);
    }

    @Override
    public int getItemCount() {
        return mItems.length;
    }

    @NonNull
    @Override
    public ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        return inflate(parent);
    }

    @Override
    public void onBindViewHolder(@NonNull ViewHolder holder, int position) {
        int color = mItems[position];
        holder.circle.setBackground(getCircle(color));
        holder.itemView.setOnClickListener(v -> listener.onItemClick(color));
        holder.check.setVisibility(selected == color ? View.VISIBLE : View.INVISIBLE);
        holder.close.setVisibility(selected != color && color == -1 ? View.VISIBLE : View.GONE);
    }

    private GradientDrawable getCircle(int color) {
        GradientDrawable circle = new GradientDrawable();
        circle.setShape(GradientDrawable.OVAL);
        if (color == 0) circle.setColor(Setting.getWallColor());
        else if (color == -1) circle.setColor(MDColor.GREY_500);
        else circle.setColor(color);
        return circle;
    }

    public class ViewHolder extends RecyclerView.ViewHolder {

        private final AppCompatImageView check; private final View circle; private final AppCompatImageView close;

        ViewHolder(@NonNull android.view.View root, AppCompatImageView check, View circle, AppCompatImageView close) {
        super(root);
        this.check = check;
        this.circle = circle;
        this.close = close;
    }
    }
    private ViewHolder inflate(@NonNull ViewGroup parent) {
        LayoutInflater inflater = LayoutInflater.from(parent.getContext());
        if (DeviceModePolicy.current().isTv()) {
            AdapterThemeTvBinding b = AdapterThemeTvBinding.inflate(inflater, parent, false);
            return new ViewHolder(b.getRoot(), b.check, b.circle, b.close);
        }
        AdapterThemePhoneBinding b = AdapterThemePhoneBinding.inflate(inflater, parent, false);
        return new ViewHolder(b.getRoot(), b.check, b.circle, b.close);
    }
}
