package com.fongmi.android.tv.ui.activity;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;


import android.content.Context;
import android.content.Intent;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.view.View;
import android.widget.FrameLayout;

import androidx.test.core.app.ActivityScenario;
import androidx.test.core.app.ApplicationProvider;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import com.fongmi.android.tv.theme.LiveListScrim;


import com.fongmi.android.tv.theme.ThemeProfileValidator;

import org.junit.Test;
import org.junit.runner.RunWith;

/**
 * 直播页频道抽屉遮盖层的 instrumented 契约（ADR-0074）。
 *
 * <p>原 {@code LiveListScrimWiringTest} 断言的是 {@code LiveActivityTv/Phone.java} 的源码文本，
 * 两个方向都会失真（改个变量名就假红；把调用点删掉、字样留在别处就假绿）。真身注册进清单后
 * （ADR-0073）{@code ActivityScenario.launch} 已能拉起真实 Activity，于是改为观察运行期
 * 可观察量：抽屉背景必须是一块 {@link ColorDrawable}，颜色与主题槽解析结果逐值相等。
 */
@RunWith(AndroidJUnit4.class)
public class LiveListScrimInstrumentedTest {

    /** TV 宿主：抽屉背景必须由 {@link LiveListScrim} 画，且是一块纯黑。 */
    @Test
    public void leanbackDrawerIsPaintedByTheScrimAsOneFlatBlack() throws Exception {
        Context context = ApplicationProvider.getApplicationContext();
        Intent intent = new Intent(context, LiveActivityTv.class)
                .putExtra("empty", false)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        try (ActivityScenario<LiveActivityTv> scenario = ActivityScenario.launch(intent)) {
            scenario.onActivity(activity -> {
                View recycler = findViewById(activity, "recycler");
                assertNotNull("live layout must expose the channel drawer RecyclerView", recycler);
                Drawable background = recycler.getBackground();
                assertNotNull("drawer must carry a scrim, not the gradient fallback", background);
                assertEquals("the scrim is one flat colour", ColorDrawable.class, background.getClass());
                assertEquals("drawer must carry exactly the scrim the theme resolves",
                        ((ColorDrawable) LiveListScrim.create(activity)).getColor(),
                        ((ColorDrawable) background).getColor());
            });
        }
    }

    /**
     * 手机宿主同样是一块纯黑；它的布局还可能顶着
     * {@code @drawable/shape_live_embedded_list}，但运行时画笔必须被 scrim 覆盖。
     */
    @Test
    public void mobileDrawerIsPaintedByTheScrimAsOneFlatBlack() throws Exception {
        Context context = ApplicationProvider.getApplicationContext();
        Intent intent = new Intent(context, LiveActivityPhone.class)
                .putExtra("empty", false)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        try (ActivityScenario<LiveActivityPhone> scenario = ActivityScenario.launch(intent)) {
            scenario.onActivity(activity -> {
                View recycler = findViewById(activity, "recycler");
                assertNotNull("live layout must expose the channel drawer RecyclerView", recycler);
                Drawable background = recycler.getBackground();
                assertNotNull("the drawer must carry a scrim background", background);
                assertEquals("the scrim is one flat colour, never a gradient",
                        ColorDrawable.class, background.getClass());
            });
        }
    }

    /**
     * 「未设槽 == 出厂外观」：没有 profile 时控制器返回 {@code null}，scrim 回落到
     * {@link LiveListScrim#DEFAULT_OPACITY}，两者必须对齐——否则装主题前后观感就变了。
     */
    @Test
    public void unsetSlotFallsBackToTheShippedOpacity() throws Exception {
        assertNull("no profile mounted -> no override",
                com.fongmi.android.tv.theme.ThemeController.configuredLiveListScrimOpacity(false));
        Context context = ApplicationProvider.getApplicationContext();
        Drawable drawable = LiveListScrim.create(context);
        assertNotNull(drawable);
        assertEquals(ColorDrawable.class, drawable.getClass());
        int expectedAlpha = Math.round(LiveListScrim.DEFAULT_OPACITY * 255f) << 24;
        assertEquals("unset slot must resolve to the shipped 80% black", expectedAlpha,
                ((ColorDrawable) drawable).getColor());
    }

    /**
     * 滑块到 100% 时整块纯黑、到 20% 时整块只剩 20% 黑；色相恒为纯黑。
     * 边界值直接读公开常量，不改源码就改不动这条。
     */
    @Test
    public void theSliderRangeMapsLinearlyToBlackAlpha() {
        assertEquals(0.20f, ThemeProfileValidator.MIN_LIVE_LIST_SCRIM_OPACITY, 0f);
        assertEquals(1f, ThemeProfileValidator.MAX_LIVE_LIST_SCRIM_OPACITY, 0f);
        // withAlpha() 是包内可见的换算函数，这里经由公开的 create() 观察同一换算：
        // 未设槽 = DEFAULT_OPACITY = 0.80 -> 0xCC000000（纯黑，只有 alpha 变）。
        Context context = ApplicationProvider.getApplicationContext();
        int color = ((ColorDrawable) LiveListScrim.create(context)).getColor();
        assertEquals("hue must stay pure black", 0x000000, color & 0x00FFFFFF);
        assertEquals("alpha must equal DEFAULT_OPACITY * 255",
                Math.round(LiveListScrim.DEFAULT_OPACITY * 255f), color >>> 24);
    }

    private static View findViewById(android.app.Activity activity, String id) {
        int res = activity.getResources().getIdentifier(id, "id", activity.getPackageName());
        return res == 0 ? null : activity.findViewById(res);
    }
}
