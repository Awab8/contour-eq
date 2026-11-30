package com.contoureq.android;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.ServiceInfo;
import android.media.AudioDeviceCallback;
import android.media.AudioDeviceInfo;
import android.media.AudioManager;
import android.media.AudioPlaybackConfiguration;
import android.media.audiofx.AudioEffect;
import android.os.Build;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.IBinder;
import android.os.SystemClock;
import android.util.Log;

import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

public final class EqService extends Service {
    private static final String CHANNEL = "eq_processing";
    private static final String STOP = "com.contoureq.android.STOP";
    private static final int NOTICE = 23;
    private static final long RETRY_MS = 10_000;
    private EqApp app;
    private HandlerThread thread;
    private Handler worker;
    private boolean closed;
    private boolean registered;
    private final Map<Integer, String> announced = new HashMap<>();
    private final Map<Integer, NativeEq> effects = new HashMap<>();
    private final Map<Integer, Long> retryAt = new HashMap<>();
    private MediaOutput output = MediaOutput.unknown();
    private boolean sessionsOnly;
    private Boolean supported;
    private long nextTick;
    private final Runnable tick = this::update;

    private final AudioDeviceCallback routes = new AudioDeviceCallback() {
        @Override public void onAudioDevicesAdded(AudioDeviceInfo[] added) { refresh(); }
        @Override public void onAudioDevicesRemoved(AudioDeviceInfo[] removed) { refresh(); }
    };

    private final AudioManager.AudioPlaybackCallback playbacks = new AudioManager.AudioPlaybackCallback() {
        @Override public void onPlaybackConfigChanged(List<AudioPlaybackConfiguration> configs) { refresh(); }
    };

    private final BroadcastReceiver sessions = new BroadcastReceiver() {
        @Override public void onReceive(Context context, Intent intent) {
            int id = intent.getIntExtra(AudioEffect.EXTRA_AUDIO_SESSION, -1);
            if (closed || id <= 0) return;
            String caller = intent.getStringExtra(AudioEffect.EXTRA_PACKAGE_NAME);
            if (caller == null || caller.isBlank() || caller.length() > 255) return;
            if (AudioEffect.ACTION_OPEN_AUDIO_EFFECT_CONTROL_SESSION.equals(intent.getAction())) {
                if (announced.size() < 24 || announced.containsKey(id)) announced.put(id, caller);
            } else {
                boolean known = caller.equals(announced.get(id));
                if (known) announced.remove(id);
                if (app.panelSession == id) {
                    app.panelSession = 0;
                    known = true;
                }
                if (known) detach(id);
            }
            refresh();
        }
    };

    @Override
    public void onCreate() {
        super.onCreate();
        app = (EqApp) getApplication();
        NotificationManager notifications = getSystemService(NotificationManager.class);
        notifications.createNotificationChannel(new NotificationChannel(CHANNEL, "Equalizer service",
                NotificationManager.IMPORTANCE_LOW));
        if (Build.VERSION.SDK_INT >= 34) {
            startForeground(NOTICE, notification(), ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE);
        } else {
            startForeground(NOTICE, notification());
        }
        app.service = this;
        thread = new HandlerThread("Contour audio effects");
        thread.start();
        worker = new Handler(thread.getLooper());
        IntentFilter filter = new IntentFilter(AudioEffect.ACTION_OPEN_AUDIO_EFFECT_CONTROL_SESSION);
        filter.addAction(AudioEffect.ACTION_CLOSE_AUDIO_EFFECT_CONTROL_SESSION);
        registerReceiver(sessions, filter, null, worker, Context.RECEIVER_EXPORTED);
        registered = true;
        app.audio.registerAudioDeviceCallback(routes, worker);
        app.audio.registerAudioPlaybackCallback(playbacks, worker);
        refresh();
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent != null && STOP.equals(intent.getAction())) {
            app.enable(false);
            stopSelf();
        }
        return START_NOT_STICKY;
    }

    @Override public IBinder onBind(Intent intent) { return null; }

    void refresh() {
        scheduleUpdate(65);
    }

    private synchronized void scheduleUpdate(long delay) {
        if (worker == null) return;
        long scheduled = SystemClock.uptimeMillis() + delay;
        if (nextTick > 0 && nextTick <= scheduled) return;
        nextTick = scheduled;
        worker.removeCallbacks(tick);
        worker.postAtTime(tick, scheduled);
    }

    private synchronized void clearScheduledUpdate() {
        nextTick = 0;
    }

    private void update() {
        if (closed) return;
        clearScheduledUpdate();
        MediaOutput route = app.output();
        boolean sessionsMode = app.store.sessionsOnly();
        if (!route.equals(output) || sessionsMode != sessionsOnly) {
            releaseEffects();
            output = route;
            sessionsOnly = sessionsMode;
            Log.i(NativeEq.TAG, "Media route " + route.kind().title + "; applied preset "
                    + app.store.profile(route.kind()).name());
        }
        try {
            updateEffects(route);
        } catch (RuntimeException error) {
            Log.w(NativeEq.TAG, "Audio engine update was interrupted", error);
            releaseEffects();
            report("Processing unavailable", "Android interrupted the audio engine. Retrying…", false, 0);
        }
        scheduleUpdate(1_000);
    }

    private void updateEffects(MediaOutput route) {
        if (!route.kind().supported()) {
            report("Output unsupported", route.details() + " EQ is available for local speaker, wired and Bluetooth media routes.",
                    false, 0);
            return;
        }
        if (supported == null) {
            AudioEffect.Descriptor[] descriptors = AudioEffect.queryEffects();
            supported = descriptors != null && Arrays.stream(descriptors)
                    .anyMatch(descriptor -> AudioEffect.EFFECT_TYPE_DYNAMICS_PROCESSING.equals(descriptor.type));
        }
        if (!supported) {
            releaseEffects();
            report("Processing unavailable", "This Android build does not expose DynamicsProcessing.", false, 0);
            return;
        }
        Profile profile = app.store.profile(route.kind());
        boolean playing = app.audio.isMusicActive();
        NativeEq mix = sessionsOnly ? null : connect(0, profile);
        if (mix != null) {
            for (int id : Set.copyOf(effects.keySet())) if (id != 0) detach(id);
            report(playing ? "Processing active" : "Shared mix ready",
                    "Shared media mix · Direct, offloaded, or remote playback may bypass EQ.", true, mix.slices);
            return;
        }

        Set<Integer> candidates = new HashSet<>(announced.keySet());
        int tone = app.toneSession;
        int panel = app.panelSession;
        if (tone > 0) candidates.add(tone);
        if (panel > 0) candidates.add(panel);
        for (int id : Set.copyOf(effects.keySet())) if (!candidates.contains(id)) detach(id);
        retryAt.keySet().removeIf(id -> id != 0 && !candidates.contains(id));
        int count = 0;
        int slices = 0;
        for (int id : candidates) {
            NativeEq session = connect(id, profile);
            if (session != null) {
                count++;
                slices = slices == 0 ? session.slices : Math.min(slices, session.slices);
            }
        }
        if (count > 0) {
            String coverage = count + (count == 1 ? " compatible session" : " compatible sessions");
            if (tone > 0 && count == 1 && effects.containsKey(tone)) coverage = "Sound check session";
            report(playing ? "Session EQ active" : "Session EQ ready",
                    coverage + " · Other playback may bypass EQ.", true, slices);
        } else {
            String reason = sessionsOnly ? "Session-only mode is on."
                    : "Android declined the shared mix on this route.";
            String advice = candidates.isEmpty() ? " Start playback in an app that exposes its EQ session."
                    : " Android or another effect rejected the available playback session.";
            report(playing ? "Playback not covered" : "Waiting for a compatible app", reason + advice, false, 0);
        }
    }

    private NativeEq connect(int id, Profile profile) {
        NativeEq current = effects.get(id);
        long now = SystemClock.elapsedRealtime();
        try {
            if (current != null) {
                if (!current.active()) throw new IllegalStateException("Android disabled or took control of the effect");
                current.apply(profile);
                return current;
            }
            if (now < retryAt.getOrDefault(id, 0L)) return null;
            NativeEq opened = NativeEq.open(id, profile, this::refresh);
            effects.put(id, opened);
            retryAt.remove(id);
            return opened;
        } catch (RuntimeException error) {
            detach(id);
            retryAt.put(id, now + RETRY_MS);
            Log.w(NativeEq.TAG, "Effect unavailable on session " + id, error);
            return null;
        }
    }

    private void detach(int id) {
        NativeEq effect = effects.remove(id);
        if (effect != null) effect.close();
        retryAt.remove(id);
    }

    private void releaseEffects() {
        for (int id : Set.copyOf(effects.keySet())) detach(id);
        retryAt.clear();
    }

    private void report(String title, String message, boolean ready, int slices) {
        app.report(this, new EqApp.Status(true, title, message, ready, slices));
    }

    private Notification notification() {
        PendingIntent open = PendingIntent.getActivity(this, 0, new Intent(this, MainActivity.class),
                PendingIntent.FLAG_IMMUTABLE);
        PendingIntent stop = PendingIntent.getService(this, 1, new Intent(this, EqService.class).setAction(STOP),
                PendingIntent.FLAG_IMMUTABLE);
        return new Notification.Builder(this, CHANNEL)
                .setSmallIcon(R.drawable.ic_status)
                .setContentTitle("Contour EQ")
                .setContentText("Listening for media routes and compatible audio sessions")
                .setContentIntent(open)
                .addAction(new Notification.Action.Builder(null, "Turn off", stop).build())
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .build();
    }

    @Override
    public void onDestroy() {
        if (app.service == this) {
            app.service = null;
            app.requested = false;
            app.status = EqApp.Status.off();
            app.notifyUi();
        }
        if (registered) unregisterReceiver(sessions);
        app.audio.unregisterAudioDeviceCallback(routes);
        app.audio.unregisterAudioPlaybackCallback(playbacks);
        worker.postAtFrontOfQueue(() -> {
            closed = true;
            worker.removeCallbacksAndMessages(null);
            releaseEffects();
            thread.quitSafely();
        });
        stopForeground(STOP_FOREGROUND_REMOVE);
        super.onDestroy();
    }
}
