package com.contoureq.android;

import android.app.Application;
import android.content.Intent;
import android.media.AudioManager;
import android.media.MediaRouter;
import android.os.Handler;
import android.os.Looper;

public final class EqApp extends Application {
    record Status(boolean requested, String title, String message, boolean ready, int slices) {
        static Status off() {
            return new Status(false, "EQ is off", "Turn on EQ to process compatible media.", false, 0);
        }
    }

    final Handler main = new Handler(Looper.getMainLooper());
    ProfileStore store;
    AudioManager audio;
    volatile EqService service;
    volatile int toneSession;
    volatile MediaOutput toneOutput;
    private volatile MediaOutput fallbackOutput = MediaOutput.unknown();
    volatile int panelSession;
    volatile Status status = Status.off();
    String startError;
    Runnable updateUi;
    boolean requested;
    private final MediaRouter.SimpleCallback routeEvents = new MediaRouter.SimpleCallback() {
        @Override public void onRouteSelected(MediaRouter source, int type, MediaRouter.RouteInfo route) {
            refreshFallback(source);
        }
        @Override public void onRouteUnselected(MediaRouter source, int type, MediaRouter.RouteInfo route) {
            refreshFallback(source);
        }
        @Override public void onRouteChanged(MediaRouter source, MediaRouter.RouteInfo route) {
            refreshFallback(source);
        }
    };

    @Override
    public void onCreate() {
        super.onCreate();
        store = new ProfileStore(this);
        audio = getSystemService(AudioManager.class);
        MediaRouter router = getSystemService(MediaRouter.class);
        router.addCallback(MediaRouter.ROUTE_TYPE_LIVE_AUDIO, routeEvents);
        refreshFallback(router);
    }

    void enable(boolean enabled) {
        startError = null;
        requested = enabled;
        if (enabled) {
            status = new Status(true, "Starting EQ", "Checking the Android audio engine…", false, 0);
            try {
                startForegroundService(new Intent(this, EqService.class));
            } catch (RuntimeException error) {
                requested = false;
                startError = "Android could not start the audio service. Reopen the app and try again.";
                status = Status.off();
            }
        } else {
            status = Status.off();
            stopService(new Intent(this, EqService.class));
        }
        notifyUi();
    }

    void refreshEngine() {
        EqService current = service;
        if (current != null) current.refresh();
    }

    MediaOutput output() {
        MediaOutput currentTone = toneOutput;
        if (currentTone != null) return currentTone;
        MediaOutput preferred = MediaOutput.current(audio);
        return preferred.kind() == MediaOutput.Kind.UNKNOWN ? fallbackOutput : preferred;
    }

    private void refreshFallback(MediaRouter router) {
        MediaOutput next = MediaOutput.routerFallback(router, audio);
        if (next.equals(fallbackOutput)) return;
        fallbackOutput = next;
        refreshEngine();
        notifyUi();
    }

    void report(EqService sender, Status newStatus) {
        main.post(() -> {
            if (service != sender || !requested || status.equals(newStatus)) return;
            status = newStatus;
            notifyUi();
        });
    }

    void notifyUi() {
        if (updateUi != null) updateUi.run();
    }
}
