package com.fongmi.android.tv.core;

/**
 * 「把一个 GitHub 原始地址改写成可用地址」的契约。
 *
 * <p><b>存在理由。</b>`update.UpdateRoutePlanner` 只需要 {@code GithubProxy.Config}
 * 的一个方法 {@code rewrite(String)}，却因此 import 整个 {@code utils.GithubProxy}
 * （`update → utils` 出边）。把这一件事提成接口后，`update` 不再需要认识 `utils`
 * （ADR-0031）。
 *
 * <p>实现由 {@code utils.GithubProxy.Config} 提供；`App` 侧不做注册，由调用方直接传入
 * —— 它是有状态的配置对象，不是全局服务。
 */
public interface GithubRewrite {

    /** 把 {@code url} 改写成经代理/直连后的最终地址；失败时抛异常由调用方兜住。 */
    String rewrite(String url);
}
