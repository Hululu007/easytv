package com.fongmi.android.tv.ui.adapter;

import android.view.View;
import android.view.LayoutInflater;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.appcompat.widget.AppCompatImageView;
import androidx.recyclerview.widget.RecyclerView;

import com.fongmi.android.tv.R;
import com.fongmi.android.tv.bean.Device;
import com.google.android.material.textview.MaterialTextView;
import com.fongmi.android.tv.databinding.AdapterDeviceTvBinding;
import com.fongmi.android.tv.databinding.AdapterDevicePhoneBinding;
import com.fongmi.android.tv.device.DeviceModePolicy;

import java.util.ArrayList;
import java.util.List;

public class DeviceAdapter extends BaseDiffAdapter<Device, DeviceAdapter.ViewHolder> {

    private final OnClickListener listener;

    public DeviceAdapter(OnClickListener listener) {
        this.listener = listener;
    }

    public interface OnClickListener {

        void onItemClick(Device item);

        boolean onLongClick(Device item);
    }

    public List<String> getIps() {
        List<String> ips = new ArrayList<>();
        for (Device item : getItems()) if (item.isApp()) ips.add(item.getIp());
        return ips;
    }

    @NonNull
    @Override
    public ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        return inflate(parent);
    }

    @Override
    public void onBindViewHolder(@NonNull ViewHolder holder, int position) {
        Device item = getItem(position);
        holder.name.setText(item.getName());
        holder.host.setText(item.getHost());
        holder.type.setImageResource(getIcon(item));
        holder.itemView.setOnClickListener(v -> listener.onItemClick(item));
        holder.itemView.setOnLongClickListener(v -> listener.onLongClick(item));
    }

    private int getIcon(Device item) {
        return item.isMobile() ? R.drawable.ic_cast_mobile : R.drawable.ic_cast_tv;
    }

    public class ViewHolder extends RecyclerView.ViewHolder {

        private final MaterialTextView host;
        private final MaterialTextView name;
        private final AppCompatImageView type;

        ViewHolder(@NonNull android.view.View root, MaterialTextView host, MaterialTextView name, AppCompatImageView type) {
            super(root);
            this.host = host;
            this.name = name;
            this.type = type;
        }
    }
    private ViewHolder inflate(@NonNull ViewGroup parent) {
        LayoutInflater inflater = LayoutInflater.from(parent.getContext());
        if (DeviceModePolicy.current().isTv()) {
            AdapterDeviceTvBinding b = AdapterDeviceTvBinding.inflate(inflater, parent, false);
            return new ViewHolder(b.getRoot(), b.host, b.name, b.type);
        }
        AdapterDevicePhoneBinding b = AdapterDevicePhoneBinding.inflate(inflater, parent, false);
        return new ViewHolder(b.getRoot(), b.host, b.name, b.type);
    }
}
