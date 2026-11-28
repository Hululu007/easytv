package com.fongmi.android.tv.ui.dialog.tv;

import android.app.Dialog;
import android.os.Bundle;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.FragmentActivity;
import androidx.viewbinding.ViewBinding;

import com.fongmi.android.tv.databinding.DialogSpeedTvBinding;
import com.fongmi.android.tv.databinding.DialogSpeedPhoneBinding;
import com.fongmi.android.tv.device.DeviceModePolicy;
import com.fongmi.android.tv.impl.SpeedListener;
import com.fongmi.android.tv.setting.PlayerSetting;
import com.fongmi.android.tv.utils.KeyUtil;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.fongmi.android.tv.ui.dialog.BaseAlertDialog;
import com.fongmi.android.tv.ui.dialog.LightDialog;

public class SpeedDialog extends BaseAlertDialog {

    private ViewBinding binding;
    private android.view.ViewGroup root;
    private com.google.android.material.slider.Slider slider;

    public static void show(FragmentActivity activity) {
        new SpeedDialog().show(activity.getSupportFragmentManager(), null);
    }

    @Override
    @NonNull
    public Dialog onCreateDialog(@Nullable Bundle savedInstanceState) {
        Dialog dialog = LightDialog.create(requireContext(), getString(com.fongmi.android.tv.R.string.player_speed), getBinding().getRoot());
        initView();
        initEvent();
        return dialog;
    }

    @Override
    protected ViewBinding getBinding() {
        if (DeviceModePolicy.current().isTv()) {
            DialogSpeedTvBinding tv = DialogSpeedTvBinding.inflate(getLayoutInflater());
            slider = tv.slider; root = tv.getRoot(); return binding = tv;
        }
        DialogSpeedPhoneBinding phone = DialogSpeedPhoneBinding.inflate(getLayoutInflater());
        slider = phone.slider; root = phone.getRoot(); return binding = phone;
    }

    @Override
    protected MaterialAlertDialogBuilder getBuilder() {
        return builder().setView(getBinding().getRoot());
    }

    @Override
    protected void initView() {
        this.slider.setValue(PlayerSetting.getSpeed());
    }

    @Override
    protected void initEvent() {
        this.slider.addOnChangeListener((slider, value, fromUser) -> ((SpeedListener) requireActivity()).setSpeed(value));
        this.slider.setOnKeyListener((view, keyCode, event) -> {
            boolean enter = KeyUtil.isEnterKey(event);
            if (enter) dismiss();
            return enter;
        });
    }

}
