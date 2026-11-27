package com.fongmi.android.tv.core;

import android.content.Context;

import com.fongmi.hook.Hook;

/**
 * The {@code App} operations lower layers invoke, exposed without importing {@code App}.
 *
 * <p>Batch 2.2 removed {@code App.get()} from 92 of 93 files. Three of the last four called
 * <em>business methods</em> on {@code App} rather than asking for a {@code Context}, and
 * {@link AppContext} exposes only {@code context()} by design, so they get this narrow port.
 * {@code App} installs itself at startup; the callers below it invoke static methods that are
 * no-ops until then. Behaviour is unchanged because every caller runs inside {@code App}'s
 * process. Same ADR-0006 nature as {@link AppContext#current()}; removed when stage 4 deletes
 * the singleton.
 */
public final class AppHooks {

    public interface Impl {
        void setHook(Hook hook);

        void installOriginContext(Context context);

        void invalidateResources();

        android.content.Context applicationContext();
    }

    private static volatile Impl impl;

    /** Resolves the Application context when {@code AppContext} has no registration (tests). */
    public static android.content.Context applicationContext() {
        Impl value = impl;
        return value == null ? null : value.applicationContext();
    }

    private AppHooks() {
    }

    public static void install(Impl value) {
        impl = value;
    }

    public static void setHook(Hook hook) {
        Impl value = impl;
        if (value != null) value.setHook(hook);
    }

    public static void installOriginContext(Context context) {
        Impl value = impl;
        if (value != null) value.installOriginContext(context);
    }

    public static void invalidateResources() {
        Impl value = impl;
        if (value != null) value.invalidateResources();
    }
}
