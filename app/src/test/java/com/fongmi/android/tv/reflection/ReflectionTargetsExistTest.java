package com.fongmi.android.tv.reflection;

import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import org.junit.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * 项目内 {@code Class.forName("...")} 的目标类必须真实存在。
 *
 * <p><b>为什么需要它。</b>2026-12 实测缺陷：4.6-c6 把 {@code ControlDialog} 拆成
 * {@code dialog/tv|phone} 下的 {@code ControlDialogTv}/{@code ControlDialogPhone} 后，
 * {@code TmdbDetailActivity.showInlineControlDialog()} 里的类名字符串没跟着改。后果是
 * {@code ClassNotFoundException} 被 {@code catch (Throwable ignored)} 吞掉、静默回退到
 * {@code showInlineDisplay()}——内嵌播放器的「设置」按钮点开的是显示设置而不是播放设置，
 * 且没有任何报错。同一个 {@code refreshInlineControlDialog()} 同样失效。
 *
 * <p>这类故障编译器看不见：类名是字符串，IDE 也不会在改名时重命名它。而
 * {@code ForwardingShellManifestSmokeTest} 只验 manifest 组件、
 * {@code ForwardingShellFlagsTest} 只验转发壳的 flag，都覆盖不到。
 *
 * <p><b>判定方式。</b>扫 {@code app/src/main/java} 下所有源码里的
 * {@code Class.forName("com.fongmi.android.tv.…")}，把类名换成相对路径，断言
 * {@code app/src/main/java/**}、{@code app/src/full/java/**} 里至少有一份存在。
 * 平台类（{@code android.*}）与第三方类不在本测试职责内，跳过。
 *
 * <p><b>已实测能抓到回归</b>：把 {@code ControlDialogPhone} 的引用改回
 * {@code ...dialog.ControlDialog} 后本用例变红。
 */
public class ReflectionTargetsExistTest {

    /** 只校验本仓库自己的类；android.* / 第三方由编译器与运行时各自负责。 */
    private static final String OWN_PACKAGE = "com.fongmi.android.tv.";

    private static final Pattern FOR_NAME =
            Pattern.compile("Class\\.forName\\(\\s*\"([^\"]+)\"");

    private static Path srcRoot() {
        // 单元测试的 cwd 是模块根（app/），但个别 Runner 下是仓库根，两条都试。
        for (String candidate : new String[]{
                "src/main/java",
                "app/src/main/java"}) {
            Path path = Path.of(candidate);
            if (Files.isDirectory(path)) return path;
        }
        throw new IllegalStateException("找不到 app/src/main/java，无法校验反射目标");
    }

    /** full 版才有的类（如 BasicPitch）也一并接受，否则 lite 构建会误报。 */
    private static boolean classFileExists(String fqn, Path repoRoot) {
        String relative = fqn.replace('.', '/') + ".java";
        List<Path> candidates = List.of(
                repoRoot.resolve("app/src/main/java").resolve(relative),
                repoRoot.resolve("app/src/full/java").resolve(relative),
                // 拆出去的模块（core/device/cache/...）也允许。
                repoRoot.resolve(relative));
        for (Path candidate : candidates) {
            if (Files.isRegularFile(candidate)) return true;
        }
        // 模块化后类可能在任何子项目的 src/main/java 下，做一次有界回退查找。
        try (Stream<Path> stream = Files.walk(repoRoot.resolve("app"), 6)) {
            return stream.anyMatch(p -> p.endsWith(relative));
        } catch (IOException e) {
            return false;
        }
    }

    /** 仓库根：{@code app/src/main/java} -> 上溯两级；{@code src/main/java}（cwd=app）-> 上溯三级。 */
    private static Path repoRootOf(Path main) {
        Path absolute = main.toAbsolutePath().normalize();
        // 从 main 往上找含 app/ 或 settings.gradle 的那一级。
        for (Path cursor = absolute; cursor != null; cursor = cursor.getParent()) {
            if (Files.isRegularFile(cursor.resolve("settings.gradle"))) return cursor;
        }
        throw new IllegalStateException("找不到仓库根（没有 settings.gradle）");
    }

    @Test
    public void everyOwnClassNamedInClassForNameExists() throws IOException {
        List<Path> sources;
        try (Stream<Path> stream = Files.walk(srcRoot())) {
            sources = stream.filter(p -> p.toString().endsWith(".java")).collect(Collectors.toList());
        }

        Set<String> targets = new LinkedHashSet<>();
        for (Path source : sources) {
            String text = new String(Files.readAllBytes(source), StandardCharsets.UTF_8);
            Matcher matcher = FOR_NAME.matcher(text);
            while (matcher.find()) {
                String fqn = matcher.group(1);
                if (fqn.startsWith(OWN_PACKAGE)) targets.add(fqn);
            }
        }

        assertTrue("没有扫到任何项目内 Class.forName，扫描逻辑可能失效了", !targets.isEmpty());

        Path repo = repoRootOf(srcRoot());
        List<String> missing = new ArrayList<>();
        for (String fqn : targets) {
            if (!classFileExists(fqn, repo)) missing.add(fqn);
        }

        if (!missing.isEmpty()) {
            fail("这些 Class.forName 目标在源码里不存在（运行时会被 catch 吞掉、静默降级）：\n  "
                    + String.join("\n  ", missing)
                    + "\n修法：改到实际的类名，或把目标类补回来。");
        }
    }
}
