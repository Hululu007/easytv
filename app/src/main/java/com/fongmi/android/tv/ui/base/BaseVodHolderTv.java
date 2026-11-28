package com.fongmi.android.tv.ui.base;

import android.view.View;

import androidx.leanback.widget.Presenter;

import com.fongmi.android.tv.bean.Vod;

public abstract class BaseVodHolderTv extends Presenter.ViewHolder {

    public BaseVodHolderTv(View view) {
        super(view);
    }

    public abstract void initView(Vod item);

    public abstract void unbind();
}
