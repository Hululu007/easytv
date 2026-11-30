package com.fongmi.android.tv.impl;

/**
 * 「站点被选中」的回调。
 *
 * <p>泛型化原因见 {@link FilterListener} 与 ADR-0028。
 *
 * @param <T> 站点对象类型
 */
public interface SiteListener<T> {

    void setSite(T item);
}
