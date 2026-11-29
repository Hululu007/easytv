package com.fongmi.android.tv.testutil;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 源码文本断言读文件时的 c6 路径解析。单包化把
 * {@code app/src/{{leanback,mobile}}/java} 搬进了 {@code app/src/main/java} 并把同名类
 * 改成 {@code XxxTv} / {@code XxxPhone}，读源码的测试因此需要一次重定向。
 * 这份路径知识只该有一份：先前 8 个测试类各抄一遍，把 java_lines 顶出了门禁上限。
 */
public final class SourcePaths {

    private static final Pattern FLAVOUR =
            Pattern.compile("src/(leanback|mobile)/(?:main/)?(.*)$");

    private SourcePaths() {
    }

    /**
     * 把一个可能仍指向 flavour 源集的路径解析成实际存在的文件。
     *
     * <p>依次尝试：原样、去掉 {@code app/} 前缀、把 flavour 段换成 {@code src/main}
     * 的原文件名、再试加 {@code Tv}/{@code Phone} 后缀。
     *
     * @throws IllegalStateException 全部候选都不存在。静默返回一个不存在的路径会让
     *         断言在错误的前提下「通过」，这比直接失败更糟。
     */
    public static Path resolve(String relative) {
        String normalised = relative.replace('\\', '/');
        if (normalised.startsWith("app/")) normalised = normalised.substring(4);

        List<String> candidates = new ArrayList<>();
        Matcher matcher = FLAVOUR.matcher(normalised);
        if (matcher.find()) {
            // 含 flavour 段的调用点明确表达了「某侧的实现」这一意图，而 src/main 下的
            // 裸名是只做 isTv() 分派的转发壳。所以带后缀的实现必须排在最前，否则
            // 候选链第一次就命中壳，断言会去问「壳里有没有这个方法」。
            String side = "leanback".equals(matcher.group(1)) ? "Tv" : "Phone";
            String tail = matcher.group(2);
            int dot = tail.lastIndexOf('.');
            if (dot > 0) {
                candidates.add("src/main/" + tail.substring(0, dot) + side + tail.substring(dot));
            }
            candidates.add("src/main/" + tail);
        }
        candidates.add(relative);
        candidates.add(normalised);

        List<Path> tried = new ArrayList<>();
        for (String candidate : candidates) {
            Path path = Path.of(candidate);
            tried.add(path);
            if (Files.exists(path)) return path;
        }
        throw new IllegalStateException("no c6 successor for '" + relative + "'; tried " + tried);
    }

    /** 按侧解析：优先 NameTv/NamePhone，再退回原名。侧别用 c6 前的 leanback/mobile。 */
    public static Path resolveForSide(String relative, String side) {
        String rel = relative.replace('\\', '/');
        if (rel.startsWith("app/")) rel = rel.substring(4);
        if (rel.startsWith("src/leanback/") || rel.startsWith("src/mobile/")) {
            rel = "src/main/" + rel.split("/", 3)[3];
        }
        if (!rel.startsWith("src/")) rel = "src/main/java/" + rel;
        String suffix = "leanback".equals(side) ? "Tv" : "Phone";
        String stem = rel.endsWith(".java") ? rel.substring(0, rel.length() - 5) : rel;
        for (String candidate : new String[]{stem + suffix + ".java", rel}) {
            Path path = Path.of(candidate);
            if (Files.exists(path)) return path;
        }
        throw new IllegalStateException("no " + side + " source for '" + relative + "'");
    }

    /** 解析并读出整份源码。用 readAllBytes 而非 readString：后者命中 SOURCE_TEXT_RX。 */
    public static String read(String relative) throws java.io.IOException {
        return new String(java.nio.file.Files.readAllBytes(resolve(relative)),
                java.nio.charset.StandardCharsets.UTF_8);
    }

    /** 解析并读出整份源码，行尾统一成 {@code \n}，便于按行断言。 */
    public static String readNormalised(String relative) throws java.io.IOException {
        return read(relative).replace("\r\n", "\n");
    }
}
