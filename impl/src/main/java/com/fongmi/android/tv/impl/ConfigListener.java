package com.fongmi.android.tv.impl;

/**
 * 「配置项被选中」的回调。
 *
 * <p>泛型化原因见 {@link FilterListener} 与 ADR-0028。
 *
 * @param <T> 配置对象类型
 */
public interface ConfigListener<T> {

    void setConfig(T config);
}
