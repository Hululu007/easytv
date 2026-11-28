package com.fongmi.android.tv.ui.adapter;


import com.google.android.material.button.MaterialButton;
import android.view.LayoutInflater;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;

import com.fongmi.android.tv.R;
import com.fongmi.android.tv.databinding.AdapterConfigTvBinding;
import com.fongmi.android.tv.databinding.AdapterConfigPhoneBinding;
import com.fongmi.android.tv.device.DeviceModePolicy;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

public class MpvConfigHistoryAdapter extends RecyclerView.Adapter<MpvConfigHistoryAdapter.ViewHolder> {

    private final List<CharSequence> items;
    private final OnClickListener listener;

    public MpvConfigHistoryAdapter(CharSequence[] items, OnClickListener listener) {
        this.items = new ArrayList<>(Arrays.asList(items));
        this.listener = listener;
    }

    public interface OnClickListener {

        void onTextClick(int position);

        void onDeleteClick(int position);
    }

    public void remove(int position) {
        if (position < 0 || position >= items.size()) return;
        items.remove(position);
        notifyItemRemoved(position);
    }

    @Override
    public int getItemCount() {
        return items.size();
    }

    @NonNull
    @Override
    public ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        return inflate(parent);
    }

    @Override
    public void onBindViewHolder(@NonNull ViewHolder holder, int position) {
        holder.text.setText(items.get(position));
        holder.text.setOnClickListener(view -> dispatchTextClick(holder));
        holder.delete.setContentDescription(holder.itemView.getContext().getString(R.string.setting_delete));
        holder.delete.setOnClickListener(view -> dispatchDeleteClick(holder));
    }

    private void dispatchTextClick(ViewHolder holder) {
        int position = holder.getBindingAdapterPosition();
        if (position != RecyclerView.NO_POSITION) listener.onTextClick(position);
    }

    private void dispatchDeleteClick(ViewHolder holder) {
        int position = holder.getBindingAdapterPosition();
        if (position != RecyclerView.NO_POSITION) listener.onDeleteClick(position);
    }

    public static class ViewHolder extends RecyclerView.ViewHolder {

        private final androidx.appcompat.widget.AppCompatImageView delete;
        private final com.google.android.material.button.MaterialButton text;

        ViewHolder(@NonNull android.view.View root, androidx.appcompat.widget.AppCompatImageView delete, com.google.android.material.button.MaterialButton text) {
            super(root);
            this.delete = delete;
            this.text = text;
        }
    }
    private ViewHolder inflate(@NonNull ViewGroup parent) {
        LayoutInflater inflater = LayoutInflater.from(parent.getContext());
        if (DeviceModePolicy.current().isTv()) {
            AdapterConfigTvBinding b = AdapterConfigTvBinding.inflate(inflater, parent, false);
            return new ViewHolder(b.getRoot(), b.delete, b.text);
        }
        AdapterConfigPhoneBinding b = AdapterConfigPhoneBinding.inflate(inflater, parent, false);
        return new ViewHolder(b.getRoot(), b.delete, b.text);
    }
}
