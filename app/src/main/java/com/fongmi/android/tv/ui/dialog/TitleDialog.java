package com.fongmi.android.tv.ui.dialog;

import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;
import androidx.fragment.app.FragmentActivity;
import androidx.media3.common.MediaEdition;
import androidx.recyclerview.widget.RecyclerView;
import androidx.viewbinding.ViewBinding;

import com.fongmi.android.tv.databinding.DialogTitlePhoneBinding;
import com.fongmi.android.tv.databinding.DialogTitleTvBinding;
import com.fongmi.android.tv.device.DeviceModePolicy;
import com.fongmi.android.tv.player.PlayerManager;
import com.fongmi.android.tv.ui.adapter.TitleAdapter;
import com.fongmi.android.tv.ui.custom.SpaceItemDecoration;
import com.fongmi.android.tv.device.DeviceModePolicy;

public final class TitleDialog extends BaseBottomSheetDialog implements TitleAdapter.OnClickListener {

    private final TitleAdapter adapter;
    private ViewBinding binding;
    private RecyclerView recycler;
    private android.widget.TextView title;
    private PlayerManager player;

    public static TitleDialog create() {
        return new TitleDialog();
    }

    public TitleDialog() {
        this.adapter = new TitleAdapter(this);
    }

    public TitleDialog player(PlayerManager player) {
        this.player = player;
        return this;
    }

    public void show(FragmentActivity activity) {
        for (Fragment f : activity.getSupportFragmentManager().getFragments()) if (f instanceof TitleDialog) return;
        show(activity.getSupportFragmentManager(), null);
    }

    @Override
    protected ViewBinding getBinding(@NonNull LayoutInflater inflater, @Nullable ViewGroup container) {
        if (DeviceModePolicy.current().isTv()) {
            DialogTitleTvBinding tv = DialogTitleTvBinding.inflate(inflater, container, false);
            recycler = tv.recycler; title = tv.title; return binding = tv;
        }
        DialogTitlePhoneBinding phone = DialogTitlePhoneBinding.inflate(inflater, container, false);
        recycler = phone.recycler; title = phone.title; return binding = phone;
    }

    @Override
    protected void initView() {
        recycler.setItemAnimator(null);
        recycler.setHasFixedSize(true);
        recycler.addItemDecoration(new SpaceItemDecoration(1, 16));
        recycler.setAdapter(adapter.addAll(player.getCurrentMediaEditions()));
        recycler.post(() -> recycler.scrollToPosition(adapter.getSelected()));
        recycler.setVisibility(adapter.getItemCount() == 0 ? View.GONE : View.VISIBLE);
    }

    @Override
    public void onItemClick(MediaEdition item) {
        player.setTitle(item);
        dismiss();
    }

    @Override
    protected boolean transparent() {
        return !DeviceModePolicy.current().isTv();
    }

    @Override
    protected boolean stableOverlay() {
        return !DeviceModePolicy.current().isTv();
    }
}
