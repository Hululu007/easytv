package com.fongmi.android.tv.impl;

/**
 * 「直播源被选中」的回调。
 *
 * <p>泛型化原因见 {@link FilterListener} 与 ADR-0028。
 *
 * @param <T> 直播对象类型
 */
public interface LiveListener<T> {

    void setLive(T item);
}
