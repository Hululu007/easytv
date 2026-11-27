package com.fongmi.android.tv.bean;

public interface Diffable<T> {

    boolean isSameItem(T other);

    boolean isSameContent(T other);
}
