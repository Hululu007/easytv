package com.fongmi.android.tv.ui.adapter;

import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;

import androidx.appcompat.app.AppCompatActivity;
import androidx.appcompat.content.res.AppCompatResources;

import com.fongmi.android.tv.App;
import com.fongmi.android.tv.R;
import com.fongmi.android.tv.theme.ThemeController;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNotNull;

/**
 * 电视版站点卡片的焦点态与选中态，必须分别落在可读的语义角色上。
 *
 * <p>历史缺陷：焦点态填充用 colorPrimary，环色若也是浅色前景就是「浅底 + 浅环」，
 * 焦点几乎看不出来；选中态曾残留一个写死的紫色 #381E72，不跟随主题。
 *
 * <p>本测试原先是读 shape_site_item_*.xml 的源码文本。现在改为在 Robolectric 里
 * 真正解析这两个 drawable，读出解析后的填充色，与 ThemeController 当前生效的
 * 调色板比对——属性名改对了但解析结果错了会被抓住；格式化与注释变化不会误红。
 *
 * <p>只断言<b>填充色</b>：GradientDrawable 的描边（getStroke / getStrokeWidth）在
 * compileSdk 37 下不是可用的公开 API（已实测报「找不到符号」）。描边颜色由
 * TvCardBadgeContrastTest 那类对比度测试在主题层覆盖。
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28, application = App.class)
public class SiteAdapterSelectionTest {

    public static class Host extends AppCompatActivity {
        @Override
        protected void onCreate(android.os.Bundle state) {
            setTheme(R.style.Theme_App);
            super.onCreate(state);
        }
    }

    /** 读出 shape 的 solid 填充色；解析不出来时返回 0（断言会因此变红）。 */
    private static int fill(Drawable drawable) {
        assertNotNull("drawable must resolve", drawable);
        if (drawable instanceof GradientDrawable shape && shape.getColor() != null) {
            return shape.getColor().getDefaultColor();
        }
        return 0;
    }

    @Test
    public void focusedSiteCardUsesReadableFillInsteadOfThemePrimaryWhite() {
        try (var host = Robolectric.buildActivity(Host.class).setup()) {
            ThemeController.applyFromPreferences(host.get());

            Drawable focused = AppCompatResources.getDrawable(host.get(), R.drawable.shape_site_item_focused);
            assertEquals("focused site card fill must be the active primary role",
                    ThemeController.current().colorPrimary(), fill(focused));
        }
    }

    @Test
    public void selectedSiteCardUsesPrimaryContainerInsteadOfAHardCodedPurple() {
        try (var host = Robolectric.buildActivity(Host.class).setup()) {
            ThemeController.applyFromPreferences(host.get());

            Drawable selected = AppCompatResources.getDrawable(host.get(), R.drawable.shape_site_item_selected);
            int selectedFill = fill(selected);
            assertEquals("selected site card fill must be the active primary container role",
                    ThemeController.current().colorPrimaryContainer(), selectedFill);
            assertNotEquals("the hard-coded purple #381E72 must not survive",
                    0xFF381E72, selectedFill);
        }
    }

    /** 焦点态与选中态必须落在不同的语义角色上，否则两态在屏幕上不可区分。 */
    @Test
    public void focusAndSelectionDoNotShareTheSameFill() {
        try (var host = Robolectric.buildActivity(Host.class).setup()) {
            ThemeController.applyFromPreferences(host.get());

            Drawable focused = AppCompatResources.getDrawable(host.get(), R.drawable.shape_site_item_focused);
            Drawable selected = AppCompatResources.getDrawable(host.get(), R.drawable.shape_site_item_selected);
            assertNotEquals("focus and selection must not resolve to the same fill",
                    fill(focused), fill(selected));
        }
    }
}
