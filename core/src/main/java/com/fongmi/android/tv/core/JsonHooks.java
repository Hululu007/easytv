package com.fongmi.android.tv.core;

import com.google.gson.Gson;

/**
 * 下层模块需要的共享 {@link Gson} 实例。
 *
 * <p><b>存在理由。</b>`gitcloud` 包有 3 处 `App.gson()`（仓库列表与账户的
 * JSON 序列化），构成它唯一的 `gitcloud → App` 出边。把「一个配置好的 Gson 实例」
 * 收进本契约后，`gitcloud` 只依赖 `:core`（ADR-0033）。
 *
 * <p><b>为什么不直接 `new Gson()`。</b>`App.gson()` 带注册的自定义适配器
 * （日期、枚举、可能存在的 `@SerializedName` 兼容层）。用裸 `new Gson()` 会让
 * 已持久化的 JSON 在读写两侧口径不一致——那是静默的数据兼容性缺陷，不是重构。
 *
 * <p>与 {@link AppContext#current()} / {@link ThreadingHooks} 同一性质：`App` 注册，
 * 下层调用。未注册时回落到裸 {@code new Gson()}，保证单测不需要启动 Application。
 */
public final class JsonHooks {

    private static volatile Gson gson;

    private JsonHooks() {
    }

    public static void install(Gson value) {
        gson = value;
    }

    /** 共享 Gson；未注册时返回一个裸实例（等价于旧代码在无 App 环境下的行为）。 */
    public static Gson gson() {
        Gson value = gson;
        return value != null ? value : new Gson();
    }
}
