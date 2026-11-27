package com.fongmi.android.tv.ui.helper;

import com.fongmi.android.tv.setting.Setting;

public final class TmdbCinemaTheme {

    private TmdbCinemaTheme() {
    }

    public static boolean resolveLight(int detailThemeMode, boolean systemNight) {
        return Setting.resolveTmdbDetailLightTheme(detailThemeMode, systemNight);
    }

    public static Palette palette(boolean light) {
        return light ? light() : dark();
    }

    private static Palette dark() {
        return new Palette(
                0xFF090B0F,
                0xC914171C,
                0xFF252A32,
                0x40252A32,
                0x664B8F72,
                0x24FFFFFF,
                0x42FFFFFF,
                0xFFFFFFFF,
                0xD9FFFFFF,
                0x99FFFFFF,
                0xE6FFFFFF,
                0xFF8FE7B6,
                0xFF2DBA76,
                0xB3090B0F,
                0xB314202A,
                0x33FFFFFF,
                0x26FFFFFF,
                0x40000000
        );
    }

    private static Palette light() {
        return new Palette(
                0xFFEBE3DA,
                0x99FFFFFF,
                0xFFF6F1EA,
                0xD9FFFFFF,
                0xFFFFE9CC,
                0x33806E5F,
                0x66806E5F,
                0xFF12202D,
                0xCC1D2A38,
                0x991D2A38,
                0xE61D2A38,
                0xFFA8702F,
                0xFFB7802F,
                0xBFEBE3DA,
                0xD9FFFFFF,
                0x33806E5F,
                0x1F1D2A38,
                0xD9FFFFFF
        );
    }

    public record Palette(int background, int panel, int control, int chip, int chipActive, int line, int lineStrong,
                          int primary, int secondary, int muted, int body, int accent, int play, int backdropShade,
                          int card, int cardStroke, int imagePlaceholder, int ratingChip) {
    }

    /**
     * 详情页使用的主题配色。
     *
     * <p>字段是 {@link Palette} 前 14 项的精确子集（同名同序），{@link #cinema(boolean)}
     * 就是从 Palette 投影过来的。原本是 {@code TmdbDetailActivity} 的 private record，
     * 阶段 3 把它提出来，让 slice 不必再持有 Activity 才能配色。
     *
     * <p>为什么不直接改用 {@link Palette}：Palette 多 4 个字段（card / cardStroke /
     * imagePlaceholder / ratingChip），详情页的 46 处调用全部只读前 14 项，
     * 一次性替换会把改动面从「移动一个类型」扩大到「改写 46 处 + 3 条源码断言」。
     * 这里先做等价搬迁，合并留给后续。
     */
    public static final class ThemeColors {

        public final int background, panel, control, chip, chipActive, line, lineStrong;
        public final int primary, secondary, muted, body, accent, play, backdropShade;

        private ThemeColors(int background, int panel, int control, int chip, int chipActive, int line, int lineStrong,
                            int primary, int secondary, int muted, int body, int accent, int play, int backdropShade) {
            this.background = background; this.panel = panel; this.control = control; this.chip = chip;
            this.chipActive = chipActive; this.line = line; this.lineStrong = lineStrong;
            this.primary = primary; this.secondary = secondary; this.muted = muted; this.body = body;
            this.accent = accent; this.play = play; this.backdropShade = backdropShade;
        }

        public int background() { return background; }
        public int panel() { return panel; }
        public int control() { return control; }
        public int chip() { return chip; }
        public int chipActive() { return chipActive; }
        public int line() { return line; }
        public int lineStrong() { return lineStrong; }
        public int primary() { return primary; }
        public int secondary() { return secondary; }
        public int muted() { return muted; }
        public int body() { return body; }
        public int accent() { return accent; }
        public int play() { return play; }
        public int backdropShade() { return backdropShade; }

        public static ThemeColors dark() {
            return new ThemeColors(
                    0xFF0F141A, 0xA6141B23, 0xFF2B3743, 0x332B3743, 0x6630A86B, 0x26FFFFFF, 0x4DFFFFFF,
                    0xFFFFFFFF, 0xCCFFFFFF, 0x99FFFFFF, 0xE6FFFFFF, 0xFF7EE7A2, 0xFF2CC56F, 0x180F141A
            );
        }

        public static ThemeColors light() {
            return new ThemeColors(
                    0xFFF3F6F9, 0xAFFFFFFF, 0xFFE7EDF3, 0xFFEAF0F5, 0xFFE5F7EC, 0x33424B57, 0x66424B57,
                    0xFF12202D, 0xCC12202D, 0x9912202D, 0xE612202D, 0xFF1D8F5A, 0xFF20B866, 0x00F7FAFC
            );
        }

        public static ThemeColors cinema(boolean light) {
            Palette p = TmdbCinemaTheme.palette(light);
            return new ThemeColors(p.background(), p.panel(), p.control(), p.chip(), p.chipActive(),
                    p.line(), p.lineStrong(), p.primary(), p.secondary(), p.muted(), p.body(),
                    p.accent(), p.play(), p.backdropShade());
        }
    }
}
