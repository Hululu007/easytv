package com.fongmi.android.tv.ui.activity;

import android.content.Intent;
import android.os.Bundle;

import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;

import com.fongmi.android.tv.device.DeviceModePolicy;

/**
 * 首页。设备形态在运行期决定，编译期不再分 flavour。
 *
 * <p><b>为什么是这个形状。</b>4.6-c6 要删掉 {@code mode} flavor 维度，但首页的 TV 与触屏两套实现
 * 早已分叉：方法共享率仅 12.4%（143 个 TV 方法 / 51 个触屏方法，同名同体只有 4 个），接口集合
 * 也几乎不重叠。合并类体等于把 2,300 行重写成一份新的混合实现，风险与收益不成比例。
 *
 * <p>所以两套实现原样保留、各自改名迁入 {@code main}（{@link HomeActivityTv} /
 * {@link HomeActivityPhone}），本类只做一件事：把启动 Intent 转发给当前设备形态对应的实现。
 *
 * <p><b>为什么不能直接继承其中一侧。</b>{@code HomeActivity} 是 Manifest 组件（main 清单
 * 声明 {@code .ui.activity.HomeActivity}，也被 {@code activity-alias} 的 {@code targetActivity} 指向），
 * 类名和 FQN 都不能变，所以它必须存在于 {@code main} 且是具体类。
 *
 * <p><b>为什么继承 {@code AppCompatActivity} 而不是 {@code BaseActivity}。</b>本类不渲染任何界面：
 * {@code BaseActivity} 的 {@code attachBaseContext} 会做语言/显示包装、{@code onCreate} 会绑主题、
 * 注册事件订阅并调用 {@code initView}，这些副作用对一次纯转发的 Activity 全是浪费，而且会让
 * 主题绑定作用在一个马上被 {@code finish()} 的实例上。转发目标自己继承 {@code BaseActivity}，
 * 该做的初始化一步不少。
 */
public class HomeActivity extends AppCompatActivity {

    /**
     * 首页底部导航的初始下标。触屏实现在自己的 Intent 里读它，而 {@code LiveActivity} 等
     * 调用方写的是 {@code HomeActivity.EXTRA_NAV_POSITION}，所以壳类必须原样暴露同一个常量值，
     * 否则转发时会丢掉「打开首页并定位到某个 tab」的语义。
     */
    public static final String EXTRA_NAV_POSITION = "nav_position";

    /** 目标实现类名以字符串给出：两侧实现都在同一 APK 里，但只有一侧与当前设备匹配。 */
    private static final String TV_IMPL = "com.fongmi.android.tv.ui.activity.HomeActivityTv";
    private static final String PHONE_IMPL = "com.fongmi.android.tv.ui.activity.HomeActivityPhone";

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        dispatchToImpl();
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        dispatchToImpl();
    }

    /**
     * 把当前 Intent（含 extras、action、data、flags）转交给真实实现后结束自己。
     *
     * <p>转发后立即 {@code finish()}，原实例不复用，因此不会出现「壳类与实现类同时存活」的
     * 双实例；两套实现各自拿到完整 Intent，行为与原先「直接启动那一侧的 HomeActivity」等价。
     *
     * <p><b>必须剥掉 {@code FLAG_ACTIVITY_RESET_TASK_IF_NEEDED}。</b>桌面图标发出的 Intent 带
     * {@code 0x10200000}（{@code NEW_TASK | RESET_TASK_IF_NEEDED}），壳原样复制后，系统在冷启动
     * 时会把这次转发当成「重置任务栈」处理：真身的启动请求被丢弃，壳自己 {@code finish()} 后
     * task 变空被移除，表现为点图标闪一下就回桌面（进程还活着，所以没有 FATAL）。
     * task 仍在后台（暖启动）时不触发，因此这个 bug 只在划掉后台之后出现。
     * 其余 flags（{@code NEW_TASK} / {@code CLEAR_TOP} / {@code SINGLE_TOP} 等）语义有效，保留。
     */
    private void dispatchToImpl() {
        String impl = DeviceModePolicy.current().isTv() ? TV_IMPL : PHONE_IMPL;
        Intent intent = new Intent(getIntent()).setClassName(this, impl);
        intent.setFlags(getIntent().getFlags() & ~Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED);
        startActivity(intent);
        finish();
    }
}
