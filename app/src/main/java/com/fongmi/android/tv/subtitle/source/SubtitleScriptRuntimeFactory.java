package com.fongmi.android.tv.subtitle.source;

public final class SubtitleScriptRuntimeFactory {

    /** 延迟创建：PythonSubtitleScriptRuntime 的构造会启动 CPython。synchronized 防重复启动。 */
    private SubtitleScriptRuntime pythonRuntime;

    public SubtitleScriptRuntimeFactory() {
    }

    SubtitleScriptRuntimeFactory(SubtitleScriptRuntime pythonRuntime) {
        this.pythonRuntime = pythonRuntime;
    }

    public SubtitleScriptRuntime create(String api) {
        String value = api == null ? "" : api.trim().toLowerCase();
        if ("py".equals(value) || "python".equals(value)) return python();
        throw new IllegalArgumentException("Unsupported subtitle runtime: " + api);
    }

    private synchronized SubtitleScriptRuntime python() {
        if (pythonRuntime == null) pythonRuntime = new PythonSubtitleScriptRuntime();
        return pythonRuntime;
    }
}
