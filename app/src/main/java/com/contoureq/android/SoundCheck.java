package com.contoureq.android;

import android.media.AudioFocusRequest;
import android.media.AudioFormat;
import android.media.AudioManager;
import android.media.AudioDeviceInfo;
import android.media.AudioRouting;
import android.media.AudioTrack;

final class SoundCheck {
    private static final int RATE = 48_000;
    private final EqApp app;
    private final Runnable changed;
    private AudioFocusRequest focus;
    private AudioTrack track;
    private final Runnable timeout = this::stop;
    private final AudioRouting.OnRoutingChangedListener routing = monitor -> {
        if (monitor == track) updateRoute();
    };

    SoundCheck(EqApp app, Runnable changed) {
        this.app = app;
        this.changed = changed;
    }

    boolean playing() { return track != null; }

    boolean start() {
        try {
            focus = new AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
                    .setAudioAttributes(MediaOutput.MEDIA)
                    .setOnAudioFocusChangeListener(value -> {
                        if (value < 0) stop();
                    }, app.main)
                    .build();
            if (app.audio.requestAudioFocus(focus) != AudioManager.AUDIOFOCUS_REQUEST_GRANTED) {
                stop();
                return false;
            }
            short[] signal = new short[RATE / 5];
            for (int index = 0; index < signal.length; index++) {
                double time = index / (double) RATE;
                signal[index] = (short) Math.round(1500 * (Math.sin(2 * Math.PI * 500 * time)
                        + Math.sin(2 * Math.PI * 2_000 * time)));
            }
            track = new AudioTrack.Builder().setAudioAttributes(MediaOutput.MEDIA)
                    .setAudioFormat(new AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                            .setSampleRate(RATE).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build())
                    .setTransferMode(AudioTrack.MODE_STATIC)
                    .setBufferSizeInBytes(signal.length * 2)
                    .build();
            if (track.write(signal, 0, signal.length) != signal.length
                    || track.setLoopPoints(0, signal.length, -1) != AudioTrack.SUCCESS) {
                stop();
                return false;
            }
            app.toneSession = track.getAudioSessionId();
            app.refreshEngine();
            track.addOnRoutingChangedListener(routing, app.main);
            track.play();
            updateRoute();
            app.main.postDelayed(timeout, 25_000);
            changed.run();
            return true;
        } catch (RuntimeException unavailable) {
            stop();
            return false;
        }
    }

    void stop() {
        app.main.removeCallbacks(timeout);
        boolean running = track != null;
        if (running) {
            track.removeOnRoutingChangedListener(routing);
            track.release();
            track = null;
        }
        if (focus != null) {
            app.audio.abandonAudioFocusRequest(focus);
            focus = null;
        }
        app.toneSession = 0;
        app.toneOutput = null;
        app.refreshEngine();
        if (running) changed.run();
    }

    private void updateRoute() {
        AudioDeviceInfo device = track.getRoutedDevice();
        app.toneOutput = device == null ? null : MediaOutput.from(device);
        app.refreshEngine();
        changed.run();
    }
}
