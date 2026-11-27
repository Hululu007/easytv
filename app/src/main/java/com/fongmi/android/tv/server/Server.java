package com.fongmi.android.tv.server;

import com.fongmi.android.tv.service.PlaybackService;
import com.fongmi.android.tv.player.PlaybackRouteRegistry;
import com.fongmi.android.tv.utils.Task;
import com.github.catvod.Proxy;
import com.github.catvod.utils.Util;

public class Server {

    static {
        // Register from this side: api.config.BaseConfig only knows a Runnable, so the
        // api -> server edge disappears. See BaseConfig.onServerStart.
        com.fongmi.android.tv.api.config.VodConfig.onServerStart(() -> Server.get().start());
    }

    private volatile Nano nano;
    private volatile boolean manage;
    private PlaybackRouteRegistry.Registration routeRegistration;

    private static class Loader {
        static volatile Server INSTANCE = new Server();
    }

    public static Server get() {
        return Loader.INSTANCE;
    }

    /*
     * The live PlaybackService handle lives on PlaybackService itself, not here. It was
     * stored on Server, which forced service -> server just so the service could publish
     * itself -- a holder inversion: the thing being published was importing its registry.
     * Server keeps these delegating accessors because server-side processors (Action,
     * Media) and the web bridge read the handle; that direction (server -> service) is fine.
     */
    public PlaybackService getService() {
        return PlaybackService.current();
    }

    public void setService(PlaybackService service) {
        PlaybackService.publish(service);
    }

    public void clearService(PlaybackService expected) {
        PlaybackService.unpublish(expected);
    }

    public boolean isRunning() {
        return nano != null;
    }

    public String getAddress() {
        return getAddress(false);
    }

    public String getAddress(int tab) {
        return getAddress(false) + "?tab=" + tab;
    }

    public String getAddress(String path) {
        return getAddress(true) + path;
    }

    public String getAddress(boolean local) {
        return "http://" + (local ? "127.0.0.1" : Util.getIp()) + ":" + Proxy.getPort();
    }

    public synchronized void startManage() {
        manage = true;
        start();
    }

    public synchronized void stopManage() {
        manage = false;
        if (PlaybackService.current() == null) stop();
    }

    public synchronized void start() {
        if (nano != null) return;
        for (int i = 9978; i < 9999; i++) {
            try {
                nano = new Nano(i);
                nano.start(500);
                Proxy.set(i);
                if (routeRegistration != null) routeRegistration.close();
                routeRegistration = PlaybackRouteRegistry.registerAppService(i, PlaybackRouteRegistry.AppOwner.MAIN_SERVER);
                break;
            } catch (Throwable e) {
                nano = null;
            }
        }
    }

    public void stop() {
        Nano expected = nano;
        Task.execute(() -> {
            synchronized (this) {
                if (manage || PlaybackService.current() != null || nano != expected) return;
                stopNow();
            }
        });
    }

    public synchronized void shutdown() {
        manage = false;
        PlaybackService.publish(null);
        stopNow();
    }

    private void stopNow() {
        if (nano != null) nano.stop();
        nano = null;
        if (routeRegistration != null) routeRegistration.close();
        routeRegistration = null;
    }
}
