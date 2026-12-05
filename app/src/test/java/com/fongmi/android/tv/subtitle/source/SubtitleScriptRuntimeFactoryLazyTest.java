package com.fongmi.android.tv.subtitle.source;

import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.lang.reflect.Field;

/**
 * 方案 B（完全按需）的字幕侧契约：{@link SubtitleScriptRuntimeFactory} 构造时**不得**
 * 创建 Python 运行时。它的默认构造器过去直接 {@code new PythonSubtitleScriptRuntime()}，
 * 而那个构造器会 {@code new com.fongmi.chaquo.Loader()} —— 也就是同步启动 CPython 并
 * import {@code webhtv_logging} / {@code app}（设备实测约 0.9s）。
 *
 * <p>工厂由 {@link SubtitleSourceManager} 在注册表构造时创建，所以「构造即启动」等于
 * 任何一条走到字幕注册表的路径都要无条件付掉这笔开销，哪怕一个 py 源都没用到。
 */
public class SubtitleScriptRuntimeFactoryLazyTest {

    @Test
    public void constructingTheFactoryDoesNotCreateThePythonRuntime() throws Exception {
        SubtitleScriptRuntimeFactory factory = new SubtitleScriptRuntimeFactory();
        assertTrue("构造工厂时 pythonRuntime 必须仍为 null（否则已经在启动 CPython）",
                pythonRuntime(factory) == null);
    }

    @Test
    public void thePythonRuntimeIsCreatedOnFirstPyRequestOnly() throws Exception {
        SubtitleScriptRuntimeFactory factory = new SubtitleScriptRuntimeFactory();
        assertTrue(pythonRuntime(factory) == null);

        SubtitleScriptRuntime runtime = factory.create("py");
        assertTrue("首次 py 请求必须真的创建运行时", runtime != null);
        assertSame("第二次请求必须复用同一个运行时（不能重复启动 CPython）",
                runtime, factory.create("py"));
        assertSame("python 别名必须命中同一个实例", runtime, factory.create("python"));
        assertSame("大小写不敏感", runtime, factory.create("PY"));
    }

    @Test
    public void theInjectedRuntimeStillWinsForTests() throws Exception {
        RecordingRuntime injected = new RecordingRuntime();
        SubtitleScriptRuntimeFactory factory = new SubtitleScriptRuntimeFactory(injected);
        assertSame("单测注入的替身必须原样返回，且不触发真实运行时构造",
                injected, factory.create("py"));
        assertSame(injected, pythonRuntime(factory));
    }

    @Test
    public void nonPythonApisAreStillRejected() throws Exception {
        SubtitleScriptRuntimeFactory factory = new SubtitleScriptRuntimeFactory();
        for (String api : new String[]{"", null, "js", "jar", "csp_demo"}) {
            try {
                factory.create(api);
                throw new AssertionError("expected IllegalArgumentException for api=" + api);
            } catch (IllegalArgumentException expected) {
                assertTrue("拒绝信息应带上原始 api",
                        expected.getMessage().contains("Unsupported subtitle runtime"));
            }
        }
        // 拒绝路径不能顺手把 Python 运行时造出来。
        assertTrue(pythonRuntime(factory) == null);
    }

    private static SubtitleScriptRuntime pythonRuntime(SubtitleScriptRuntimeFactory factory) throws Exception {
        Field field = SubtitleScriptRuntimeFactory.class.getDeclaredField("pythonRuntime");
        field.setAccessible(true);
        return (SubtitleScriptRuntime) field.get(factory);
    }

    /** 替身：只记录调用，不启动任何原生运行时。 */
    private static final class RecordingRuntime implements SubtitleScriptRuntime {

        @Override
        public String init(String sourceKey, String scriptPath, String config) {
            return "ok";
        }

        @Override
        public String search(String sourceKey, String request) {
            return "[]";
        }

        @Override
        public String resolve(String sourceKey, String request) {
            return "{}";
        }

        @Override
        public void destroy(String sourceKey) {
        }
    }
}
