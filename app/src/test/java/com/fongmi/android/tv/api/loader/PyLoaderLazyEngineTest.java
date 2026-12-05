package com.fongmi.android.tv.api.loader;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;

import com.github.catvod.Init;
import com.github.catvod.crawler.Spider;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.Implementation;
import org.robolectric.annotation.Implements;

import java.util.concurrent.atomic.AtomicInteger;

/**
 * 方案 B 的站源侧契约：{@code new Loader()}（= 启动 CPython / 初始化 QuickJS）必须
 * <b>每个 loader 实例只发生一次</b>，而且<b>第一次真正取站源时才发生</b>。
 *
 * <p>这条契约同时覆盖任务书 §2.4 点名的隐蔽坑：{@code SpiderInit.load} 的 factory
 * 按 siteKey 各调用一次。若把判空写在 factory 里（而不是 loader 内部），连续打开 3 个
 * py 站就会 {@code new Loader()} 三次——Python 侧 {@code startPythonOnce()} 幂等会掩盖
 * 症状，但 {@code getModule("app")} 与模块导入会被重复执行。
 *
 * <p>用 Robolectric shadow 把两个原生 {@code Loader} 换掉，构造次数用静态计数器记录，
 * 因此断言的是真实构造次数，不是源码字符串。
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28, shadows = {
        PyLoaderLazyEngineTest.PythonEngine.class,
        PyLoaderLazyEngineTest.JavaScriptEngine.class})
public class PyLoaderLazyEngineTest {

    @Before
    public void reset() {
        Init.set(RuntimeEnvironment.getApplication());
        PythonEngine.constructions.set(0);
        JavaScriptEngine.constructions.set(0);
    }

    @Test
    public void constructingTheLoadersDoesNotStartEitherEngine() {
        new PyLoader();
        new JsLoader();
        assertEquals("构造 PyLoader 不得启动 CPython", 0, PythonEngine.constructions.get());
        assertEquals("构造 JsLoader 不得初始化 QuickJS", 0, JavaScriptEngine.constructions.get());
    }

    @Test
    public void threeDifferentPythonSitesShareOneEngineConstruction() {
        PyLoader loader = new PyLoader();
        for (String key : new String[]{"pyalpha", "pybeta", "pygamma"}) {
            assertNotNull(loader.getSpider(key, "fixture.py", "{}"));
        }
        assertEquals("连续打开 3 个 py 站只允许构造一次 native Loader",
                1, PythonEngine.constructions.get());
    }

    @Test
    public void threeDifferentJavaScriptSitesShareOneEngineConstruction() {
        JsLoader loader = new JsLoader();
        for (String key : new String[]{"jsalpha", "jsbeta", "jsgamma"}) {
            assertNotNull(loader.getSpider(key, "fixture.js", "{}", ""));
        }
        assertEquals("连续打开 3 个 js 站只允许构造一次 native Loader",
                1, JavaScriptEngine.constructions.get());
    }

    @Test
    public void proxyAndActiveKeysDoNotStartTheEngines() throws Exception {
        PyLoader py = new PyLoader();
        JsLoader js = new JsLoader();
        // 未创建时这两条路径都必须只看已存在实例
        py.setRecent("pyalpha");
        js.setRecent("jsalpha");
        assertEquals("未创建时 ?do=py 必须落空而不是启动 CPython", null, py.proxy(java.util.Map.of()));
        assertEquals("未创建时 ?do=js 必须落空而不是启动 QuickJS", null, js.proxy(java.util.Map.of()));
        assertEquals(0, py.activeKeys().size());
        assertEquals(0, js.activeKeys().size());
        assertEquals(0, PythonEngine.constructions.get());
        assertEquals(0, JavaScriptEngine.constructions.get());
    }

    /**
     * recent 是硬契约：{@code Site.recent()} 先于 {@code Site.spider()} 发生，而 {@code ?do=py}
     * 子路由只靠 recent 定位 spider。这条用例锁住「先 setRecent、再首次 getSpider」这个真实顺序
     * 下 recent 不会丢——若把延迟写在 BaseLoader 的字段上并让 setRecent 跳过未创建的 loader，
     * 这里就会退化成 null 并导致子路由 500。
     */
    @Test
    public void recentSurvivesTheFirstLazyEngineConstruction() {
        PyLoader loader = new PyLoader();
        loader.setRecent("cfgAlpha", "same");
        assertNotNull(loader.getSpider("cfgAlpha", "same", "fixture.py", "{}"));
        assertEquals("首次构造 native Loader 之后，先前记录的 recent 必须仍在",
                "cfgAlpha@@@same", recentOf(loader));
        assertEquals(1, PythonEngine.constructions.get());
    }

    private static String recentOf(PyLoader loader) {
        try {
            java.lang.reflect.Field field = PyLoader.class.getDeclaredField("recent");
            field.setAccessible(true);
            return (String) field.get(loader);
        } catch (ReflectiveOperationException e) {
            throw new AssertionError(e);
        }
    }

    @Implements(com.fongmi.chaquo.Loader.class)
    public static class PythonEngine {
        static final AtomicInteger constructions = new AtomicInteger();

        @Implementation
        protected void __constructor__() {
            constructions.incrementAndGet();
        }

        @Implementation
        protected com.fongmi.chaquo.Spider spider(String api) {
            return new com.fongmi.chaquo.Spider(null, null, api);
        }
    }

    @Implements(com.fongmi.quickjs.crawler.Loader.class)
    public static class JavaScriptEngine {
        static final AtomicInteger constructions = new AtomicInteger();

        @Implementation
        protected void __constructor__() {
            constructions.incrementAndGet();
        }

        @Implementation
        protected com.fongmi.quickjs.crawler.Spider spider(String api, dalvik.system.DexClassLoader dex) {
            return new com.fongmi.quickjs.crawler.Spider(api, dex);
        }
    }
}
