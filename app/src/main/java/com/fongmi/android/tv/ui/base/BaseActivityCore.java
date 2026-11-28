package com.fongmi.android.tv.ui.base;

import android.content.Context;
import android.os.Bundle;
import android.view.View;
import android.view.ViewGroup;

import androidx.activity.OnBackPressedCallback;
import androidx.appcompat.app.AppCompatActivity;
import androidx.fragment.app.FragmentActivity;
import androidx.viewbinding.ViewBinding;

import com.fongmi.android.tv.Updater;
import com.fongmi.android.tv.event.RefreshEvent;
import com.fongmi.android.tv.theme.ThemeController;

import org.greenrobot.eventbus.EventBus;
import org.greenrobot.eventbus.Subscribe;
import org.greenrobot.eventbus.ThreadMode;

/**
 * TV 与触屏 Activity 的共同骨架，不含任何设备形态判定。
 *
 * <p><b>为什么需要这一层。</b>单包化（4.6-c6）之前 {@code BaseActivity} 有两份同名实现，
 * 分别编进 leanback / mobile 两个 APK。{@code app/src/main} 里有 7 个 Activity 直接
 * {@code extends BaseActivity}——它们自己不知道被哪个 flavor 编译，所以只要 {@code mode}
 * 维度还在，这 7 个文件就只能靠「两份同名类各编各的」工作。删维度后同名必然冲突。
 *
 * <p>Java 不能运行期选基类，所以做法是：把两侧**逐字相同**的部分收进本类，
 * 把形态差异收敛成四个可覆写点，再由两个同名子类
 * （{@code com.fongmi.android.tv.ui.base.tv.BaseActivity} /
 * {@code ...base.phone.BaseActivity}）各自实现。
 *
 * <p><b>本类收的。</b>{@code getBinding}/{@code initView}/{@code initEvent} 三个契约、
 * {@code setContentView} 钩子、{@code getActivity}/{@code isVisible}/{@code isGone}、
 * 返回键回调、{@code onBackInvoked}、{@code onSubscribe}（差异由
 * {@link #refreshesOn(RefreshEvent)} 表达）、{@code onResume} 里的 Updater 与
 * {@code onDestroy} 里的 EventBus 收尾。
 *
 * <p><b>本类刻意不收的。</b>autosize / edge-to-edge / 系统 UI 隐藏 / 壁纸 / 切口避让 /
 * 音频悬浮窗 / Fragment 生命周期回调 / RecyclerView 更新节流——这些全部是形态相关的，
 * 留在子类，默认实现取「什么都不做」。
 */
public abstract class BaseActivityCore extends AppCompatActivity {

    protected abstract ViewBinding getBinding();

    /** 形态相关的窗口与主题设置。在 {@code super.onCreate} 之前调用。 */
    protected void beforeSuperOnCreate() {
    }

    /** 形态相关的 {@code attachBaseContext} 包装。 */
    protected Context wrapBaseContext(Context newBase) {
        return newBase;
    }

    /** 主题绑定。触屏侧绑两次、TV 侧绑两次，但顺序不同，故分开两次回调。 */
    protected void bindThemeAfterContent(View content) {
    }

    /** {@code setContentView} 之后的形态相关动作。 */
    protected void afterSetContentView(View content) {
    }

    /** {@code onCreate} 末尾的形态相关动作（在 {@code initEvent} 之前）。 */
    protected void beforeInitEvent() {
    }

    /** 哪些刷新事件需要重建。TV 侧额外包含 {@code UI_SCALE}。 */
    protected boolean refreshesOn(RefreshEvent event) {
        return event.getType() == RefreshEvent.Type.LANGUAGE
                || event.getType() == RefreshEvent.Type.THEME;
    }

    @Override
    protected void attachBaseContext(Context newBase) {
        super.attachBaseContext(wrapBaseContext(newBase));
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        beforeSuperOnCreate();
        super.onCreate(savedInstanceState);
        ThemeController.applyFromPreferences(this);
        // getBinding() inflates on every call, so resolve it once: the root that is set as
        // content must be the same instance that initView()/initEvent() configure.
        View content = getBinding().getRoot();
        setContentView(content);
        bindThemeAfterContent(content);
        afterSetContentView(content);
        EventBus.getDefault().register(this);
        initView(savedInstanceState);
        ThemeController.bindTheme(content);
        beforeInitEvent();
        setBackCallback();
        initEvent();
    }

    @Override
    public void setContentView(View view) {
        super.setContentView(view);
        onContentSet(view);
    }

    /** {@code setContentView} 之后、{@link #afterSetContentView(View)} 之外的形态相关动作。 */
    protected void onContentSet(View content) {
    }

    protected FragmentActivity getActivity() {
        return this;
    }

    protected void initView(Bundle savedInstanceState) {
    }

    protected void initEvent() {
    }

    protected boolean isVisible(View view) {
        return view.getVisibility() == View.VISIBLE;
    }

    protected boolean isGone(View view) {
        return view.getVisibility() == View.GONE;
    }

    /** 切口避让。默认不做事；触屏侧覆写两个重载。 */
    protected void setPadding(ViewGroup layout) {
    }

    protected void setPadding(ViewGroup layout, boolean leftOnly) {
    }

    /** 清空内边距。触屏侧覆写为直接清零；TV 侧默认不做事。 */
    protected void noPadding(ViewGroup layout) {
    }

    private void setBackCallback() {
        getOnBackPressedDispatcher().addCallback(this, new OnBackPressedCallback(true) {
            @Override
            public void handleOnBackPressed() {
                onBackInvoked();
            }
        });
    }

    protected void onBackInvoked() {
        finish();
    }

    @Subscribe(threadMode = ThreadMode.MAIN)
    public void onSubscribe(Object o) {
        if (o instanceof RefreshEvent event && refreshesOn(event)) recreate();
    }

    @Override
    protected void onResume() {
        super.onResume();
        onResumeExtra();
        Updater.create().resume(this);
    }

    /** 形态相关的 {@code onResume} 附加动作。 */
    protected void onResumeExtra() {
    }

    @Override
    protected void onPause() {
        onPauseExtra();
        super.onPause();
    }

    /** 形态相关的 {@code onPause} 附加动作。 */
    protected void onPauseExtra() {
    }

    @Override
    protected void onDestroy() {
        onDestroyExtra();
        EventBus.getDefault().unregister(this);
        super.onDestroy();
    }

    /** 形态相关的 {@code onDestroy} 附加动作。 */
    protected void onDestroyExtra() {
    }
}
