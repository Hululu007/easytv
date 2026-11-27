package com.fongmi.android.tv.ui.detail.focus;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.graphics.Rect;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.widget.FrameLayout;

import androidx.fragment.app.FragmentActivity;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;

import java.util.ArrayList;
import java.util.List;
import com.fongmi.android.tv.bean.Episode;

/**
 * {@link InlineQuickFocus} 的行为契约（阶段 3.2 S1 第一个 slice 的回归闸门）。
 *
 * <p><b>这是行为断言，不是源码文本断言。</b>抽离焦点几何时有四类错误会静默改变遥控器手感：
 * 主轴/次轴映射反了、方向判定少了同行约束、同行容差基准写反、候选为空时误返回非空。
 * 下面每条用例都能独立抓出其中一类。
 *
 * <p><b>夹具约束（踩过两次）。</b>①视图必须真正挂进窗口，{@code getGlobalVisibleRect}
 * 才有与布局位置一致的矩形；②位置必须由 {@code leftMargin/topMargin + TOP|LEFT} 表达，
 * 不能在 {@code root.layout()} 之后逐个 {@code child.layout()}——FrameLayout 会在下一次
 * 布局时把所有无 gravity 的子视图摆回 (0,0)，那样所有候选会叠在原点，几何断言失去意义。
 */
@RunWith(RobolectricTestRunner.class)
public class InlineQuickFocusTest {

    private FragmentActivity activity;
    private FrameLayout root;

    @Before
    public void setUp() {
        activity = Robolectric.buildActivity(FragmentActivity.class).setup().get();
        root = new FrameLayout(activity);
        activity.setContentView(root);
    }

    @After
    public void tearDown() {
        activity.finish();
    }

    private static Rect rect(int left, int top, int right, int bottom) {
        return new Rect(left, top, right, bottom);
    }

    private static KeyEvent key(int keyCode) {
        return new KeyEvent(KeyEvent.ACTION_DOWN, keyCode);
    }

    /** 在 root 里按边距摆放一个可见、可获焦的 View；必须在 {@link #layoutRoot()} 之前调用。 */
    private View addAt(int left, int top, int right, int bottom) {
        View view = new View(activity);
        view.setFocusable(true);
        FrameLayout.LayoutParams params = new FrameLayout.LayoutParams(right - left, bottom - top);
        params.gravity = Gravity.TOP | Gravity.START;
        params.leftMargin = left;
        params.topMargin = top;
        root.addView(view, params);
        return view;
    }

    private void layoutRoot() {
        root.measure(View.MeasureSpec.makeMeasureSpec(2000, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(2000, View.MeasureSpec.EXACTLY));
        root.layout(0, 0, 2000, 2000);
    }

    private static Rect visibleRect(View view) {
        Rect r = new Rect();
        assertTrue("test fixture view must report a visible rect", view.getGlobalVisibleRect(r));
        return r;
    }

    @Test
    public void fixturePlacesViewsAtTheirRequestedRect() {
        View a = addAt(20, 0, 30, 10);
        View b = addAt(200, 0, 210, 10);
        layoutRoot();
        assertEquals(rect(20, 0, 30, 10), visibleRect(a));
        assertEquals(rect(200, 0, 210, 10), visibleRect(b));
    }

    @Test
    public void sameRowAcceptsVerticalOverlapAndRejectsFarApart() {
        Rect a = rect(0, 0, 10, 10);
        assertTrue(InlineQuickFocus.isSameRow(a, rect(100, 2, 110, 12)));
        assertFalse(InlineQuickFocus.isSameRow(a, rect(100, 40, 110, 50)));
    }

    @Test
    public void sameRowToleranceUsesTheTallerOfTheTwo() {
        // 中心差 11 <= max(10, 20)：候选更高时容忍度随之放宽
        assertTrue(InlineQuickFocus.isSameRow(rect(0, 0, 10, 10), rect(0, 11, 10, 31)));
        // 中心差 11 > max(10, 10)：两者一样高时不容忍
        assertFalse(InlineQuickFocus.isSameRow(rect(0, 0, 10, 10), rect(0, 11, 10, 21)));
    }

    @Test
    public void horizontalMoveRanksByPrimaryAxisFirst() {
        Rect current = rect(0, 0, 10, 10);
        long near = InlineQuickFocus.score(current, rect(100, 1, 110, 11), key(KeyEvent.KEYCODE_DPAD_RIGHT));
        long far = InlineQuickFocus.score(current, rect(100, 2, 110, 12), key(KeyEvent.KEYCODE_DPAD_RIGHT));
        assertTrue("主轴相同应按次轴排序", near < far);

        long closerPrimary = InlineQuickFocus.score(current, rect(1, 999, 11, 1009), key(KeyEvent.KEYCODE_DPAD_RIGHT));
        assertTrue("主轴更近的必须更优，哪怕次轴差得多", closerPrimary < near);
    }

    @Test
    public void verticalMoveSwapsPrimaryAndSecondaryAxes() {
        Rect current = rect(0, 0, 10, 10);
        long near = InlineQuickFocus.score(current, rect(50, 1, 60, 11), key(KeyEvent.KEYCODE_DPAD_DOWN));
        long other = InlineQuickFocus.score(current, rect(1, 2, 11, 12), key(KeyEvent.KEYCODE_DPAD_DOWN));
        assertTrue(near < other);
    }

    @Test
    public void directionIsExclusivePerAxis() {
        Rect current = rect(100, 100, 110, 110);
        Rect leftItem = rect(0, 100, 10, 110);
        Rect rightItem = rect(200, 100, 210, 110);
        assertTrue(InlineQuickFocus.isCandidate(current, leftItem, key(KeyEvent.KEYCODE_DPAD_LEFT)));
        assertFalse(InlineQuickFocus.isCandidate(current, rightItem, key(KeyEvent.KEYCODE_DPAD_LEFT)));
        assertTrue(InlineQuickFocus.isCandidate(current, rightItem, key(KeyEvent.KEYCODE_DPAD_RIGHT)));
        assertFalse(InlineQuickFocus.isCandidate(current, leftItem, key(KeyEvent.KEYCODE_DPAD_RIGHT)));
    }

    @Test
    public void horizontalCandidateMustAlsoShareTheRow() {
        Rect current = rect(0, 0, 10, 10);
        assertFalse(InlineQuickFocus.isCandidate(current, rect(200, 500, 210, 510), key(KeyEvent.KEYCODE_DPAD_RIGHT)));
    }

    @Test
    public void unknownKeyIsNeverACandidate() {
        Rect current = rect(0, 0, 10, 10);
        assertFalse(InlineQuickFocus.isCandidate(current, rect(50, 0, 60, 10), key(KeyEvent.KEYCODE_ENTER)));
    }

    @Test
    public void findTargetReturnsNullForMissingFocus() {
        List<View> focusables = new ArrayList<>();
        focusables.add(addAt(0, 0, 10, 10));
        layoutRoot();
        assertNull(InlineQuickFocus.findTarget(null, focusables, key(KeyEvent.KEYCODE_DPAD_RIGHT)));
    }

    @Test
    public void findTargetPicksTheNearestCandidateInTheRequestedDirection() {
        View focus = addAt(0, 0, 10, 10);
        View near = addAt(20, 0, 30, 10);
        View far = addAt(200, 0, 210, 10);
        layoutRoot();
        List<View> focusables = new ArrayList<>();
        focusables.add(focus);
        focusables.add(far);
        focusables.add(near);
        assertEquals(near, InlineQuickFocus.findTarget(focus, focusables, key(KeyEvent.KEYCODE_DPAD_RIGHT)));
        assertEquals(far, InlineQuickFocus.findTarget(near, focusables, key(KeyEvent.KEYCODE_DPAD_RIGHT)));
    }

    @Test
    public void findTargetSkipsTheFocusedViewItself() {
        View focus = addAt(0, 0, 10, 10);
        layoutRoot();
        List<View> focusables = new ArrayList<>();
        focusables.add(focus);
        assertNull(InlineQuickFocus.findTarget(focus, focusables, key(KeyEvent.KEYCODE_DPAD_RIGHT)));
    }

    @Test
    public void findTargetReturnsNullWhenOnlyWrongDirectionCandidatesExist() {
        View focus = addAt(100, 0, 110, 10);
        View left = addAt(0, 0, 10, 10);
        layoutRoot();
        List<View> focusables = new ArrayList<>();
        focusables.add(focus);
        focusables.add(left);
        assertNull(InlineQuickFocus.findTarget(focus, focusables, key(KeyEvent.KEYCODE_DPAD_RIGHT)));
    }

    @Test
    public void collectFocusablesWalksTheTreeAndSkipsHiddenAndDisabled() {
        FrameLayout panel = new FrameLayout(activity);
        View shown = new View(activity);
        shown.setFocusable(true);
        View hidden = new View(activity);
        hidden.setFocusable(true);
        hidden.setVisibility(View.GONE);
        View disabled = new View(activity);
        disabled.setFocusable(true);
        disabled.setEnabled(false);
        panel.addView(shown);
        panel.addView(hidden);
        panel.addView(disabled);

        List<View> out = new ArrayList<>();
        InlineQuickFocus.collectFocusables(panel, out);
        assertEquals("只有可见且启用的可获焦控件被收集", 1, out.size());
        assertEquals(shown, out.get(0));
    }

    @Test
    public void collectFocusablesDescendsIntoRecyclerViewChildren() {
        RecyclerView recycler = new RecyclerView(activity);
        // RecyclerView 没有 LayoutManager 时 addView 会抛 IllegalStateException
        recycler.setLayoutManager(new LinearLayoutManager(activity));
        View child = new View(activity);
        child.setFocusable(true);
        recycler.addView(child);

        List<View> out = new ArrayList<>();
        InlineQuickFocus.collectFocusables(recycler, out);
        assertEquals(1, out.size());
        assertEquals(child, out.get(0));
    }

    /**
     * 全屏隐藏控制条时的按键接管判定。
     *
     * <p>这里断言的是<b>行为</b>而不是源码文本——原来的等价断言在
     * {@code PlayerControlFocusIntegrationTest} 里靠 {@code indexOf} 在源码中找六个子串，
     * 一旦方法被搬动就会误红。这个谓词抽成纯静态函数后可以直接喂参数验证。
     */
    @Test
    public void fullscreenHiddenPlaybackKeyRequiresAllThreeConditions() {
        KeyEvent up = new KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_UP);
        assertTrue("全屏 + 控制条隐藏 + 播放模式 + 方向键 应当接管",
                InlineQuickFocus.isFullscreenHiddenPlaybackKey(up, true, true, false));
        assertFalse("控制条可见时不得接管", InlineQuickFocus.isFullscreenHiddenPlaybackKey(up, true, true, true));
        assertFalse("非全屏不得接管", InlineQuickFocus.isFullscreenHiddenPlaybackKey(up, true, false, false));
        assertFalse("非播放模式不得接管", InlineQuickFocus.isFullscreenHiddenPlaybackKey(up, false, true, false));
        assertFalse("空事件不得接管", InlineQuickFocus.isFullscreenHiddenPlaybackKey(null, true, true, false));
    }

    @Test
    public void fullscreenHiddenPlaybackKeyAcceptsOnlyNavigationKeys() {
        assertTrue(InlineQuickFocus.isFullscreenHiddenPlaybackKey(
                new KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_ENTER), true, true, false));
        assertTrue(InlineQuickFocus.isFullscreenHiddenPlaybackKey(
                new KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_DOWN), true, true, false));
        assertTrue(InlineQuickFocus.isFullscreenHiddenPlaybackKey(
                new KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_LEFT), true, true, false));
        assertTrue(InlineQuickFocus.isFullscreenHiddenPlaybackKey(
                new KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_RIGHT), true, true, false));
        assertFalse("菜单键不属于接管集合", InlineQuickFocus.isFullscreenHiddenPlaybackKey(
                new KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_MENU), true, true, false));
    }

    /**
     * 控制条焦点记忆——Host 接口第一刀的验收。
     *
     * <p>原实现是 Activity 里的两行，读 {@code getCurrentFocus()} 与 {@code inlineControlsView()}。
     * 抽成参数后，这里可以覆盖它的三个分支：容器缺失、焦点在容器内、焦点在容器外。
     */
    @Test
    public void rememberFocusKeepsPreviousOutsideTheControlBar() {
        FragmentActivity activity = Robolectric.buildActivity(FragmentActivity.class).setup().get();
        FrameLayout container = new FrameLayout(activity);
        View inside = new View(activity);
        View outside = new View(activity);
        View previous = new View(activity);
        container.addView(inside);

        assertNull("没有容器时不该记住任何焦点", InlineQuickFocus.rememberFocus(null, inside, null));
        assertTrue("焦点在控制条内时应当记住它",
                inside == InlineQuickFocus.rememberFocus(container, inside, previous));
        assertTrue("焦点在控制条外时应当保留上一次的值",
                previous == InlineQuickFocus.rememberFocus(container, outside, previous));
        assertNull("无焦点时不该记住任何东西", InlineQuickFocus.rememberFocus(container, null, null));
    }

    /** 起播去重判定的四个分支。 */
    @Test
    public void samePendingEpisodeRequiresPendingFlagAndEqualEpisode() {
        Episode first = Episode.create("第01集", "https://example.com/1.m3u8");
        Episode same = Episode.create("第01集", "https://example.com/1.m3u8");
        Episode other = Episode.create("第02集", "https://example.com/2.m3u8");

        assertTrue("同一集且确实在等待起播时应判为重复",
                InlineQuickFocus.isSamePendingEpisode(true, first, same));
        assertFalse("没有等待中的起播时不判重复",
                InlineQuickFocus.isSamePendingEpisode(false, first, same));
        assertFalse("当前无选中剧集时不判重复",
                InlineQuickFocus.isSamePendingEpisode(true, null, same));
        assertFalse("不同剧集不判重复",
                InlineQuickFocus.isSamePendingEpisode(true, first, other));
    }

    /** 起播切换的三种早退条件。 */
    @Test
    public void shouldSkipInlineToggleCoversAllThreeEarlyExits() {
        assertFalse(InlineQuickFocus.shouldSkipInlineToggle(true, false, false));
        assertTrue(InlineQuickFocus.shouldSkipInlineToggle(false, false, false));
        assertTrue(InlineQuickFocus.shouldSkipInlineToggle(true, true, false));
        assertTrue(InlineQuickFocus.shouldSkipInlineToggle(true, false, true));
    }
}
