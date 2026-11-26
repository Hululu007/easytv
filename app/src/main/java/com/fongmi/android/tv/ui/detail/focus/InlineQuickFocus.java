package com.fongmi.android.tv.ui.detail.focus;

import android.graphics.Rect;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;

import androidx.recyclerview.widget.RecyclerView;

import com.fongmi.android.tv.bean.Episode;
import com.fongmi.android.tv.utils.KeyUtil;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/**
 * 内联播放 LUT 快捷面板的焦点几何（阶段 3.2 · S1 第一个 slice）。
 *
 * <p>只承接零宿主依赖的部分：纯几何与控件树遍历，不读 Activity 字段、不调 Activity 方法，
 * 因此不需要宿主接口（§4.6.2 纪律 4）。S1 无法一次搬完的实测理由见
 * {@code docs/tasks/T5-stage3-god-class-slices.md}。
 */
public final class InlineQuickFocus {

    private InlineQuickFocus() {
    }

    public static boolean isDirectionKey(KeyEvent e) {
        return KeyUtil.isUpKey(e) || KeyUtil.isDownKey(e) || KeyUtil.isLeftKey(e) || KeyUtil.isRightKey(e);
    }

    /** 收集可见、可用、可获焦的叶子控件；RecyclerView 视为容器继续下钻。 */
    public static void collectFocusables(View view, List<View> out) {
        collectFocusables(view, out, false);
    }

    /**
     * @param requireShown 为 true 时额外要求 {@link View#isShown()}——详情区块用它排除
     *                     「可见但被祖先裁掉」的行，避免焦点落到屏外
     */
    public static void collectFocusables(View view, List<View> out, boolean requireShown) {
        if (view == null || view.getVisibility() != View.VISIBLE || !view.isEnabled()) return;
        if (requireShown && !view.isShown()) return;
        if (view instanceof RecyclerView recycler) {
            for (int i = 0; i < recycler.getChildCount(); i++) collectFocusables(recycler.getChildAt(i), out, requireShown);
            return;
        }
        if (view instanceof ViewGroup group) {
            for (int i = 0; i < group.getChildCount(); i++) collectFocusables(group.getChildAt(i), out, requireShown);
            return;
        }
        if (view.isFocusable()) out.add(view);
    }

    /** {@code child} 是否在 {@code parent} 的子树里（含自身）。 */
    public static boolean isInside(View parent, View child) {
        if (parent == null || child == null) return false;
        for (View view = child; view != null; ) {
            if (view == parent) return true;
            if (!(view.getParent() instanceof View next)) return false;
            view = next;
        }
        return false;
    }

    /** 从 {@code view} 到根路径上每一层都可见；任一层 GONE/INVISIBLE 即 false。 */
    public static boolean isVisibleInHierarchy(View view) {
        for (View current = view; current != null; current = current.getParent() instanceof View parent ? parent : null) {
            if (current.getVisibility() != View.VISIBLE) return false;
        }
        return true;
    }

    /** 子控件树里是否有任意一层持有焦点。 */
    public static boolean hasFocusedChild(View view) {
        if (view == null) return false;
        if (view.hasFocus()) return true;
        if (!(view instanceof ViewGroup group)) return false;
        for (int i = 0; i < group.getChildCount(); i++) if (hasFocusedChild(group.getChildAt(i))) return true;
        return false;
    }

    /** 候选是否与当前焦点在同一视觉行/列；容差取两者较高者的高度。 */
    public static boolean isSameRow(Rect current, Rect candidate) {
        return Math.abs(candidate.centerY() - current.centerY()) <= Math.max(current.height(), candidate.height());
    }

    /** 主轴距离优先；乘 1,000 让主轴 1px 的差值永远压过次轴上的任何差值。 */
    public static long score(Rect current, Rect candidate, KeyEvent event) {
        long dx = Math.abs(candidate.centerX() - current.centerX());
        long dy = Math.abs(candidate.centerY() - current.centerY());
        boolean horizontal = KeyUtil.isLeftKey(event) || KeyUtil.isRightKey(event);
        return (horizontal ? dx : dy) * 1000 + (horizontal ? dy : dx);
    }

    /** 候选是否落在 {@code event} 的方向上；横向额外要求同行。 */
    public static boolean isCandidate(Rect current, Rect candidate, KeyEvent event) {
        int dx = candidate.centerX() - current.centerX();
        int dy = candidate.centerY() - current.centerY();
        if (KeyUtil.isLeftKey(event)) return dx < 0 && isSameRow(current, candidate);
        if (KeyUtil.isRightKey(event)) return dx > 0 && isSameRow(current, candidate);
        if (KeyUtil.isUpKey(event)) return dy < 0;
        if (KeyUtil.isDownKey(event)) return dy > 0;
        return false;
    }

    /** 挑出移动方向上的最佳目标；当前焦点不可见时返回 {@code null}，由调用方回退。 */
    public static View findTarget(View focus, List<View> focusables, KeyEvent event) {
        Rect current = new Rect();
        if (focus == null || !focus.getGlobalVisibleRect(current)) return null;
        View target = null;
        long bestScore = Long.MAX_VALUE;
        for (View item : focusables) {
            if (item == focus) continue;
            Rect candidate = new Rect();
            if (!item.getGlobalVisibleRect(candidate) || !isCandidate(current, candidate, event)) continue;
            long score = score(current, candidate, event);
            if (score < bestScore) {
                bestScore = score;
                target = item;
            }
        }
        return target;
    }

    /** 在 {@code container} 内按方向找目标并交出焦点。 */
    public static boolean moveFocus(View container, View focus, KeyEvent event) {
        List<View> focusables = new ArrayList<>();
        collectFocusables(container, focusables);
        View target = findTarget(focus, focusables, event);
        return target != null && target.requestFocus();
    }

    /** 深度优先找出第一个 {@link RecyclerView}；找不到返回 {@code null}。 */
    public static RecyclerView findRecyclerView(View view) {
        if (view instanceof RecyclerView recycler) return recycler;
        if (!(view instanceof ViewGroup group)) return null;
        for (int i = 0; i < group.getChildCount(); i++) {
            RecyclerView recycler = findRecyclerView(group.getChildAt(i));
            if (recycler != null) return recycler;
        }
        return null;
    }

    /** 回溯到 {@code recycler} 的直接子项；不在该列表内返回 {@code null}（必须规整后才能取 adapter position）。 */
    public static View directChild(RecyclerView recycler, View focus) {
        for (View view = focus; view != null && view != recycler; ) {
            if (view.getParent() == recycler) return view;
            if (!(view.getParent() instanceof View next)) return null;
            view = next;
        }
        return null;
    }
}
