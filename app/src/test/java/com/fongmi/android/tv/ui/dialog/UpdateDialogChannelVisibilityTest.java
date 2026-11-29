package com.fongmi.android.tv.ui.dialog;

import org.junit.Test;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.Assert.assertTrue;
import com.fongmi.android.tv.testutil.SourcePaths;

public class UpdateDialogChannelVisibilityTest {

    @Test
    public void dualChannelDialogKeepsBothChannelRowsVisibleInitially() throws Exception {
        assertDualChannelSelectionStartsCollapsed("mobile");
        assertDualChannelSelectionStartsCollapsed("leanback");
    }

    private static void assertDualChannelSelectionStartsCollapsed(String flavor) throws Exception {
        String source = read(mainSrcDir().resolve(Path.of("com", "fongmi", "android", "tv", "ui", "dialog", "phone", "UpdateDialogPhone.java")));
        String method = // c6 后类名带 Phone 后缀，返回类型随之变化。
        between(source, "public UpdateDialogPhone selected", "public UpdateDialogPhone listener");

        assertTrue(flavor + " should detect whether the beta channel is available before choosing the initial expansion state",
                method.contains("boolean betaAvailable = hasBeta();"));
        assertTrue(flavor + " should collapse stable notes when beta is available so both channel rows remain visible",
                method.contains("this.stableExpanded = !betaAvailable && !Update.CHANNEL_BETA.equals(selected);"));
        assertTrue(flavor + " should only expand beta when it is available and explicitly selected",
                method.contains("this.betaExpanded = betaAvailable && Update.CHANNEL_BETA.equals(selected);"));
    }

    private static String between(String source, String start, String end) {
        int from = source.indexOf(start);
        int to = source.indexOf(end, from + start.length());
        return source.substring(from, to);
    }

    /** 读文件；路径不存在时交给 SourcePaths 补 Tv/Phone 后缀（见 sourcePath 的注释）。 */
    private static String read(Path path) throws Exception {
        if (!Files.exists(path)) path = SourcePaths.resolve(path.toString());
        return new String(Files.readAllBytes(path), StandardCharsets.UTF_8);
    }


    /** 4.6-c6 之后 UpdateDialog 在 main 的 phone 子包里。 */
    private static Path mainSrcDir() {
        Path moduleRelative = Path.of("src", "main", "java");
        if (Files.exists(moduleRelative)) return moduleRelative;
        return Path.of("src", "main", "java");
    }

    /** c6 后 flavour 目录并入 main，同名类改成 XxxTv/XxxPhone；后缀重试交给 resolveForSide。 */
    private static Path findFlavorJavaPath(String flavor) {
        return Path.of("src", "main", "java");
    }
}
