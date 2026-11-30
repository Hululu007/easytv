package com.fongmi.android.tv.impl;

/**
 * 「过滤器条目被选中」的回调。
 *
 * <p>泛型化原因（见 ADR-0028）：`:impl` 是一组纯回调接口，不应依赖 `bean` 的
 * 16,471 行主体。把值类型提为类型参数后，`:impl` 对 `com.fongmi.android.tv.*`
 * 的 import 归零，可以独立成模块；实现方（`FilterAdapter` 等）仍按原样绑定
 * {@code Value}，行为逐字不变。
 *
 * @param <T> 被选中的值对象类型
 */
public interface FilterListener<T> {

    void setFilter(String key, T value);
}
