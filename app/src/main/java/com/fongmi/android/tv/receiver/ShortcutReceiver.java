package com.fongmi.android.tv.receiver;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.widget.Toast;

import com.fongmi.android.tv.R;

/**
 * 快捷方式广播：只弹一条确认 Toast。
 *
 * <p>ADR-0048：原先调 {@code utils.Notify.show(R.string.shortcut)}。为了断开
 * {@code receiver <-> utils} 这对双向依赖，这里直接用 {@code Toast}。
 *
 * <p><b>与 Notify 的差异</b>：{@code Notify.show(String)} 走的是
 * {@code get().makeText(...)}（一个可复用的单例 Toast），本类是
 * {@code Toast.makeText(...)}。在本类的使用场景（用户点一次快捷方式、弹一次提示）
 * 两者行为相同：都是短 Toast、都在主线程。复用单例在这里反而没有收益——
 * 广播接收器的存活周期短，持有一个静态 Toast 实例只会延长 Context 引用。
 */
public class ShortcutReceiver extends BroadcastReceiver {

    public static final String ACTION = ShortcutReceiver.class.getSimpleName();

    @Override
    public void onReceive(Context context, Intent intent) {
        Toast.makeText(context, R.string.shortcut, Toast.LENGTH_SHORT).show();
    }
}
