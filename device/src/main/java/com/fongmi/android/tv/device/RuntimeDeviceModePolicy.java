package com.fongmi.android.tv.device;

import android.content.Context;

import com.fongmi.android.tv.core.AppContext;

/**
 * 带缓存的 {@link DeviceModePolicy} 实现。
 *
 * <p>判定本体在 {@link DeviceModePolicy#resolve(Context)}（全仓唯一读系统能力的地方，ADR-0003），
 * 本类只负责缓存：结果在首次成功解析后缓存，{@link DeviceMode} 在进程生命周期内不会改变，
 * 而 {@code PackageManager}/{@code UiModeManager} 查询都是 IPC，{@link #mode()} 位于布局初始化
 * 热路径上。上下文尚未就绪时<b>不缓存</b>，让下一次调用重试——否则一次过早的查询会把形态
 * 永久钉死为 PHONE。
 */
public final class RuntimeDeviceModePolicy implements DeviceModePolicy {

    private volatile DeviceMode resolved;

    @Override
    public DeviceMode mode() {
        DeviceMode cached = resolved;
        if (cached != null) return cached;
        Context context = AppContext.current().context();
        if (context == null) return DeviceMode.PHONE;
        return resolved = DeviceModePolicy.resolve(context);
    }

    @Override
    public boolean wantsFocusNavigation() {
        return isTv();
    }

    @Override
    public boolean wantsTouchScroll() {
        return !isTv();
    }

    @Override
    public boolean isWideScreen(Context context) {
        return DeviceModePolicy.isWideScreenContext(context);
    }
}
