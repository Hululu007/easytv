package com.fongmi.android.tv.ui.dialog;

import android.content.res.ColorStateList;
import android.view.View;
import android.view.ViewGroup;
import android.widget.CompoundButton;
import android.widget.TextView;

import androidx.media3.ui.danmaku.DanmakuConfig;

import com.fongmi.android.tv.R;
import com.fongmi.android.tv.databinding.DialogDanmakuSettingPhoneBinding;
import com.fongmi.android.tv.databinding.DialogDanmakuSettingTvBinding;
import com.fongmi.android.tv.databinding.ViewDanmakuAppearancePhoneBinding;
import com.fongmi.android.tv.databinding.ViewDanmakuAppearanceTvBinding;
import com.fongmi.android.tv.databinding.ViewDanmakuTimingPhoneBinding;
import com.fongmi.android.tv.databinding.ViewDanmakuTimingTvBinding;
import androidx.viewbinding.ViewBinding;
import com.fongmi.android.tv.device.DeviceModePolicy;
import com.fongmi.android.tv.player.PlayerManager;
import com.fongmi.android.tv.setting.DanmakuSetting;
import com.fongmi.android.tv.utils.ResUtil;
import com.google.android.material.button.MaterialButton;
import com.google.android.material.slider.Slider;

import java.util.Locale;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.IntConsumer;
import java.util.function.IntUnaryOperator;
import java.util.function.LongConsumer;

final class DanmakuSettingPanel {

    private final ViewBinding binding;
    private final Object appearance;
    private final Object timing;
    private final android.widget.TextView tabAppearance;
    private final android.widget.TextView tabTiming;
    private final android.view.View reset;
    private final PlayerManager player;
    private int currentTab;

    DanmakuSettingPanel(ViewBinding binding, PlayerManager player) {
        this.binding = binding;
        this.player = player;
        // 两个子布局也按形态拆过，binding.appearance / binding.timing 的具体类型不同；
        // 这里统一保存为 Object，再用下面两个访问器在需要处按形态取字段。
        if (binding instanceof DialogDanmakuSettingTvBinding tv) {
            this.appearance = tv.appearance; this.timing = tv.timing;
            this.tabAppearance = tv.tabAppearance; this.tabTiming = tv.tabTiming; this.reset = tv.reset;
        } else {
            DialogDanmakuSettingPhoneBinding phone = (DialogDanmakuSettingPhoneBinding) binding;
            this.appearance = phone.appearance; this.timing = phone.timing;
            this.tabAppearance = phone.tabAppearance; this.tabTiming = phone.tabTiming; this.reset = phone.reset;
        }
    }

    private ViewDanmakuAppearanceTvBinding appearanceTv() { return (ViewDanmakuAppearanceTvBinding) appearance; }
    private ViewDanmakuAppearancePhoneBinding appearancePhone() { return (ViewDanmakuAppearancePhoneBinding) appearance; }
    private ViewDanmakuTimingTvBinding timingTv() { return (ViewDanmakuTimingTvBinding) timing; }
    private ViewDanmakuTimingPhoneBinding timingPhone() { return (ViewDanmakuTimingPhoneBinding) timing; }

    void bind() {
        bindAppearance();
        bindTiming();
        bindTabs();
        applySheetColors();
        showTab(0);
        tabAppearance.requestFocus();
        reset.setOnClickListener(this::onReset);
    }

    private void bindAppearance() {
        var appearance = appearanceTv();
        setupSwitch(appearance.textBoldSwitch, DanmakuSetting.isTextBold(), DanmakuSetting::putTextBold);
        setupFloat(appearance.textSizeSlider, appearance.textSizeValue, DanmakuSetting.getTextScale(), "%.1f", DanmakuSetting::putTextScale);
        setupFloat(appearance.alphaSlider, appearance.alphaValue, DanmakuSetting.getTransparency(), "%.2f", DanmakuSetting::putTransparency);
        setupFloat(appearance.shadowAlphaSlider, appearance.shadowAlphaValue, DanmakuSetting.getShadowTransparency(), "%.2f", DanmakuSetting::putShadowTransparency);
        setupFloat(appearance.strokeWidthSlider, appearance.strokeWidthValue, DanmakuSetting.getStrokeWidthMultiplier(), "%.2f", DanmakuSetting::putStrokeWidthMultiplier);
        setupFloat(appearance.projectionOffsetXSlider, appearance.projectionOffsetXValue, DanmakuSetting.getProjectionOffsetX(), "%.2f", DanmakuSetting::putProjectionOffsetX);
        setupFloat(appearance.projectionOffsetYSlider, appearance.projectionOffsetYValue, DanmakuSetting.getProjectionOffsetY(), "%.2f", DanmakuSetting::putProjectionOffsetY);
        setupFloat(appearance.projectionAlphaSlider, appearance.projectionAlphaValue, DanmakuSetting.getProjectionTransparency(), "%.2f", DanmakuSetting::putProjectionTransparency);
        setupSlider(appearance.lineCountSlider, appearance.lineCountValue, DanmakuSetting.getDisplayLines(), value -> lineCountText(value.intValue()), value -> DanmakuSetting.putDisplayLines(value.intValue()));
        setupFloat(appearance.scrollGapSlider, appearance.scrollGapValue, DanmakuSetting.getScrollGapRatio(), "%.1f", DanmakuSetting::putScrollGapRatio);
        setupFloat(appearance.lineSpacingSlider, appearance.lineSpacingValue, DanmakuSetting.getLineSpacing(), "%.1f", DanmakuSetting::putLineSpacing);
        setupChoice(DanmakuSetting.getStyleMode(), this::styleChipForMode, this::styleModeForChip, this::onStyleModeChanged, appearance.styleNone, appearance.styleShadow, appearance.styleStroke, appearance.styleProjection);
        setupChoice(DanmakuSetting.getColorMode(), this::colorChipForMode, this::colorModeForChip, this::onColorModeChanged, appearance.colorDefault, appearance.colorColorful, appearance.colorGradient);
        updateStyleSubSettings(DanmakuSetting.getStyleMode());
        updateColorOverrideHint(DanmakuSetting.getColorMode());
    }

    private void bindTiming() {
        var timing = timingTv();
        setupMs(timing.timeOffsetSlider, timing.timeOffsetValue, DanmakuSetting.getTimeOffsetMs(), DanmakuSetting::putTimeOffsetMs);
        setupMs(timing.durationSlider, timing.durationValue, DanmakuSetting.getDurationMs(), DanmakuSetting::putDurationMs);
        setupMs(timing.fixedDurationSlider, timing.fixedDurationValue, DanmakuSetting.getFixedDurationMs(), DanmakuSetting::putFixedDurationMs);
    }

    private void bindTabs() {
        TextView[] tabs = {tabAppearance, tabTiming};
        for (TextView tab : tabs) {
            checkOnFocus(tab);
        }
        for (int i = 0; i < tabs.length; i++) {
            int index = i;
            tabs[i].setOnClickListener(view -> showTab(index));
        }
    }

    private void applySheetColors() {
        tintText(binding.getRoot());
        tintSlider(appearanceTv().textSizeSlider);
        tintSlider(appearanceTv().alphaSlider);
        tintSlider(appearanceTv().shadowAlphaSlider);
        tintSlider(appearanceTv().strokeWidthSlider);
        tintSlider(appearanceTv().projectionOffsetXSlider);
        tintSlider(appearanceTv().projectionOffsetYSlider);
        tintSlider(appearanceTv().projectionAlphaSlider);
        tintSlider(appearanceTv().lineCountSlider);
        tintSlider(appearanceTv().scrollGapSlider);
        tintSlider(appearanceTv().lineSpacingSlider);
        tintSlider(timingTv().timeOffsetSlider);
        tintSlider(timingTv().durationSlider);
        tintSlider(timingTv().fixedDurationSlider);
    }

    private void tintText(View view) {
        if (view == reset || view == tabAppearance || view == tabTiming) return;
        if (view instanceof MaterialButton) return;
        if (view instanceof TextView) ((TextView) view).setTextColor(ResUtil.getColor(R.color.white_90));
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) tintText(group.getChildAt(i));
        }
    }

    private void tintSlider(Slider slider) {
        ColorStateList active = ColorStateList.valueOf(0xCC6F86E8);
        slider.setTrackActiveTintList(active);
        slider.setTrackInactiveTintList(ColorStateList.valueOf(0x24FFFFFF));
        slider.setThumbTintList(active);
        slider.setHaloTintList(ColorStateList.valueOf(0x226F86E8));
    }

    private void checkOnFocus(TextView button) {
        button.setOnFocusChangeListener((v, focused) -> {
            if (!focused) return;
            if (button == tabAppearance) showTab(0);
            else if (button == tabTiming) showTab(1);
        });
    }

    private void onReset(View view) {
        switch (currentTab) {
            case 0:
                DanmakuSetting.resetAppearance();
                DanmakuSetting.resetDisplay();
                bindAppearance();
                applyConfig();
                break;
            case 1:
                DanmakuSetting.resetTiming();
                bindTiming();
                applyConfig();
                break;
        }
    }

    private void showTab(int index) {
        View[] roots = {appearanceTv().getRoot(), timingTv().getRoot()};
        TextView[] tabs = {tabAppearance, tabTiming};
        for (int i = 0; i < roots.length; i++) roots[i].setVisibility(visibleIf(index == i));
        for (int i = 0; i < tabs.length; i++) tabs[i].setSelected(index == i);
        reset.setNextFocusDownId(tabs[currentTab = index].getId());
    }

    private void updateStyleSubSettings(int mode) {
        var appearance = appearanceTv();
        applyVisible(mode == DanmakuConfig.STYLE_SHADOW, appearance.shadowAlphaRow, appearance.shadowAlphaSlider);
        applyVisible(mode == DanmakuConfig.STYLE_STROKE, appearance.strokeWidthRow, appearance.strokeWidthSlider);
        applyVisible(mode == DanmakuConfig.STYLE_PROJECTION, appearance.projectionOffsetXRow, appearance.projectionOffsetXSlider, appearance.projectionOffsetYRow, appearance.projectionOffsetYSlider, appearance.projectionAlphaRow, appearance.projectionAlphaSlider);
    }

    private void applyVisible(boolean visible, View... views) {
        int visibility = visibleIf(visible);
        for (View view : views) view.setVisibility(visibility);
    }

    private void updateColorOverrideHint(int mode) {
        appearanceTv().colorOverrideHint.setVisibility(visibleIf(mode != DanmakuConfig.COLOR_MODE_DEFAULT));
    }

    private void onStyleModeChanged(int mode) {
        DanmakuSetting.putStyleMode(mode);
        updateStyleSubSettings(mode);
    }

    private void onColorModeChanged(int mode) {
        DanmakuSetting.putColorMode(mode);
        updateColorOverrideHint(mode);
    }

    private void applyConfig() {
        if (player != null) player.setDanmakuConfig(DanmakuSetting.getConfig());
    }

    private int styleChipForMode(int mode) {
        var appearance = appearanceTv();
        if (mode == DanmakuConfig.STYLE_NONE) return appearance.styleNone.getId();
        if (mode == DanmakuConfig.STYLE_SHADOW) return appearance.styleShadow.getId();
        if (mode == DanmakuConfig.STYLE_PROJECTION) return appearance.styleProjection.getId();
        return appearance.styleStroke.getId();
    }

    private int styleModeForChip(int chipId) {
        var appearance = appearanceTv();
        if (chipId == appearance.styleNone.getId()) return DanmakuConfig.STYLE_NONE;
        if (chipId == appearance.styleShadow.getId()) return DanmakuConfig.STYLE_SHADOW;
        if (chipId == appearance.styleProjection.getId()) return DanmakuConfig.STYLE_PROJECTION;
        return DanmakuConfig.STYLE_STROKE;
    }

    private int colorChipForMode(int mode) {
        var appearance = appearanceTv();
        if (mode == DanmakuConfig.COLOR_MODE_COLORFUL) return appearance.colorColorful.getId();
        if (mode == DanmakuConfig.COLOR_MODE_GRADIENT) return appearance.colorGradient.getId();
        return appearance.colorDefault.getId();
    }

    private int colorModeForChip(int chipId) {
        var appearance = appearanceTv();
        if (chipId == appearance.colorColorful.getId()) return DanmakuConfig.COLOR_MODE_COLORFUL;
        if (chipId == appearance.colorGradient.getId()) return DanmakuConfig.COLOR_MODE_GRADIENT;
        return DanmakuConfig.COLOR_MODE_DEFAULT;
    }

    private void setupFloat(Slider slider, TextView label, float value, String format, FloatSetter setter) {
        setupSlider(slider, label, value, sliderValue -> String.format(Locale.getDefault(), format, sliderValue), setter::set);
    }

    private void setupMs(Slider slider, TextView label, long valueMs, LongConsumer setter) {
        setupSlider(slider, label, valueMs, sliderValue -> String.format(Locale.getDefault(), "%.1fs", sliderValue / 1000f), sliderValue -> setter.accept(sliderValue.longValue()));
    }

    private void setupSlider(Slider slider, TextView label, float initial, Function<Float, String> formatter, Consumer<Float> setter) {
        float clamped = Math.max(slider.getValueFrom(), Math.min(slider.getValueTo(), initial));
        slider.clearOnChangeListeners();
        slider.setLabelFormatter(formatter::apply);
        slider.setValue(clamped);
        label.setText(formatter.apply(clamped));
        slider.addOnChangeListener((source, value, fromUser) -> {
            if (!fromUser) return;
            setter.accept(value);
            label.setText(formatter.apply(value));
            applyConfig();
        });
    }

    private void setupSwitch(CompoundButton button, boolean value, Consumer<Boolean> setter, Runnable after) {
        button.setOnCheckedChangeListener(null);
        button.setChecked(value);
        button.setOnCheckedChangeListener((source, checked) -> {
            setter.accept(checked);
            if (after != null) after.run();
            applyConfig();
        });
    }

    private void setupSwitch(CompoundButton button, boolean value, Consumer<Boolean> setter) {
        setupSwitch(button, value, setter, null);
    }

    private void setupChoice(int initialMode, IntUnaryOperator viewForMode, IntUnaryOperator modeForView, IntConsumer onChange, TextView... choices) {
        int selectedId = viewForMode.applyAsInt(initialMode);
        for (TextView choice : choices) {
            setChoiceSelected(choice, choice.getId() == selectedId);
            choice.setOnClickListener(view -> {
                for (TextView item : choices) setChoiceSelected(item, item == view);
                onChange.accept(modeForView.applyAsInt(view.getId()));
                applyConfig();
            });
        }
    }

    private void setChoiceSelected(TextView choice, boolean selected) {
        choice.setSelected(selected);
        if (choice instanceof CompoundButton button) button.setChecked(selected);
    }

    private String lineCountText(int value) {
        return switch (Math.max(1, Math.min(5, value))) {
            case 1 -> binding.getRoot().getContext().getString(R.string.danmaku_rows_1);
            case 2 -> binding.getRoot().getContext().getString(R.string.danmaku_rows_2);
            case 3 -> binding.getRoot().getContext().getString(R.string.danmaku_rows_3);
            case 4 -> binding.getRoot().getContext().getString(R.string.danmaku_rows_4);
            default -> binding.getRoot().getContext().getString(R.string.danmaku_rows_5);
        };
    }

    private int visibleIf(boolean condition) {
        return condition ? View.VISIBLE : View.GONE;
    }

    @FunctionalInterface
    private interface FloatSetter {
        void set(float value);
    }
}
