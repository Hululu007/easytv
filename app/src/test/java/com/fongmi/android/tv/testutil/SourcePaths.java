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
    /** 段式调用 join 后没有 src/ 前缀，形如 {@code leanback/java/com/...}。 */
    private static final Pattern LOOSE_FLAVOUR =
            Pattern.compile("(?:^|/)(leanback|mobile)/(?:main/)?((?:java|res)/.*)$");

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
        while (normalised.startsWith("./")) normalised = normalised.substring(2);
        if (normalised.startsWith("app/")) normalised = normalised.substring(4);

        List<String> candidates = new ArrayList<>();
        // c4 池化 / c6 拆名后裸名可能不存在（activity_home.xml -> _tv/_phone），
        // 而调用点无从得知要哪一侧，所以两种后缀都试一遍，命中即可。
        String bare = null;
        if (normalised.startsWith("main/")) bare = "src/main/" + normalised.substring("main/".length());
        else if (normalised.startsWith("src/main/")) bare = normalised;
        if (bare != null) {
            int d = bare.lastIndexOf('.');
            if (d > 0) {
                String stem = bare.substring(0, d);
                String ext = bare.substring(d);
                int slash = stem.lastIndexOf('/');
                String dir = stem.substring(0, slash);
                String name = stem.substring(slash + 1);
                for (String suffix : new String[]{"_tv", "_phone", "Tv", "Phone"}) {
                    candidates.add(stem + suffix + ext);
                }
                // 部分类型拆进了 tv/ 与 phone/ 子包，同目录探测找不到。
                for (String sub : new String[]{"tv", "phone"}) {
                    for (String suffix : new String[]{"Tv", "Phone", ""}) {
                        candidates.add(dir + "/" + sub + "/" + name + suffix + ext);
                    }
                }
            }
            candidates.add(bare);
        }
        // 先按 src/<flavour>/... 匹配；段式调用（source("leanback", "java", ...)
        // join 之后没有 src/ 前缀）再用宽松模式匹配 <flavour>/(java|res)/...
        Matcher matcher = FLAVOUR.matcher(normalised);
        if (!matcher.find()) matcher = LOOSE_FLAVOUR.matcher(normalised);
        boolean matched = matcher.reset().find();
        if (matched) {
            // 含 flavour 段的调用点明确表达了「某侧的实现」这一意图，而 src/main 下的
            // 裸名是只做 isTv() 分派的转发壳。所以带后缀的实现必须排在最前，否则
            // 候选链第一次就命中壳，断言会去问「壳里有没有这个方法」。
            String side = "leanback".equals(matcher.group(1)) ? "Tv" : "Phone";
            String tail = matcher.group(2);
            int dot = tail.lastIndexOf('.');
            if (dot > 0) {
                String stem = tail.substring(0, dot);
                String ext = tail.substring(dot);
                // 资源在 c4 池化时用下划线后缀（activity_home_tv.xml），
                // Java 类在 c6 拆名时用驼峰后缀（VideoActivityTv.java），两种都要试。
                candidates.add("src/main/" + stem + "_" + side.toLowerCase() + ext);
                candidates.add("src/main/" + stem + side + ext);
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

    /** 按侧解析：NameTv/NamePhone（含 phone|tv 子包）优先，再退回原名。 */
    public static Path resolveForSide(String relative, String side) {
        String rel = relative.replace('\\', '/');
        if (rel.startsWith("app/")) rel = rel.substring(4);
        if (rel.startsWith("src/leanback/") || rel.startsWith("src/mobile/")) {
            rel = "src/main/" + rel.split("/", 3)[3];
        }
        // 裸相对路径默认按 Java 源码处理；res 资源调用方会自带 src/main/res 前缀。
        if (!rel.startsWith("src/")) rel = "src/main/java/" + rel;
        String suffix = "leanback".equals(side) ? "Tv" : "Phone";
        String sub = "leanback".equals(side) ? "tv" : "phone";
        int dot = rel.lastIndexOf('.');
        String stem = dot > 0 ? rel.substring(0, dot) : rel;
        String ext = dot > 0 ? rel.substring(dot) : "";
        int slash = stem.lastIndexOf('/');
        String dir = stem.substring(0, slash);
        String name = stem.substring(slash + 1);
        for (String candidate : new String[]{
                stem + suffix + ext,
                stem + "_" + sub + ext,
                rel,
                dir + "/" + sub + "/" + name + suffix + ext,
                dir + "/" + sub + "/" + name + ext}) {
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
