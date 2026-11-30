package com.contoureq.qa;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.Intent;
import android.media.AudioAttributes;
import android.media.AudioDeviceInfo;
import android.media.AudioFormat;
import android.media.AudioRecord;
import android.media.AudioTrack;
import android.media.MediaRecorder;
import android.media.audiofx.AudioEffect;
import android.media.audiofx.Visualizer;
import android.os.Bundle;
import android.os.SystemClock;

import java.util.Locale;

public final class AudioProbe extends Instrumentation {
    private static final int RATE = 48_000;
    private static final int FRAMES = 9_600;
    private Bundle args;
    private int firstHz;
    private int referenceHz;

    @Override
    public void onCreate(Bundle arguments) {
        super.onCreate(arguments);
        args = arguments;
        start();
    }

    @Override
    public void onStart() {
        Bundle result = new Bundle();
        AudioTrack track = null;
        Activity fixture = null;
        try {
            firstHz = testFrequency("first_hz", "500");
            referenceHz = testFrequency("reference_hz", "2000");
            boolean acoustic = Boolean.parseBoolean(args.getString("acoustic", "false"));
            if (acoustic) {
                fixture = startActivitySync(new Intent(getTargetContext(), ProbeActivity.class)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            }
            track = play(acoustic ? 4_800 : 1_180);
            int id = track.getAudioSessionId();
            boolean share = Boolean.parseBoolean(args.getString("share", "true"));
            if (share) session(AudioEffect.ACTION_OPEN_AUDIO_EFFECT_CONTROL_SESSION, id);
            try {
                SystemClock.sleep(1_800);
                AudioDeviceInfo route = track.getRoutedDevice();
                result.putString("route", route == null ? "unavailable"
                        : route.getType() + " / " + route.getProductName());
                result.putString("session", String.valueOf(id));
                if (acoustic) {
                    result.putString("acoustic_probe", measureAcoustic());
                } else {
                    result.putString("session_probe", measure(id));
                    if (Boolean.parseBoolean(args.getString("mix", "false"))) {
                        result.putString("mix_probe", measure(0));
                    }
                }
            } finally {
                if (share) session(AudioEffect.ACTION_CLOSE_AUDIO_EFFECT_CONTROL_SESSION, id);
            }
        } catch (RuntimeException error) {
            result.putString("error", error.toString());
        } finally {
            if (track != null) track.release();
            if (fixture != null) {
                Activity activity = fixture;
                runOnMainSync(activity::finish);
            }
        }
        finish(result.containsKey("error") ? Activity.RESULT_CANCELED : Activity.RESULT_OK, result);
    }

    private AudioTrack play(int level) {
        short[] signal = new short[FRAMES * 2];
        for (int frame = 0; frame < FRAMES; frame++) {
            double time = frame / (double) RATE;
            short amplitude = (short) Math.round(level * (Math.sin(2 * Math.PI * firstHz * time)
                    + Math.sin(2 * Math.PI * referenceHz * time)));
            signal[2 * frame] = amplitude;
            signal[2 * frame + 1] = amplitude;
        }
        AudioTrack track = new AudioTrack.Builder().setAudioAttributes(new AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build())
                .setAudioFormat(new AudioFormat.Builder().setSampleRate(RATE)
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT).setChannelMask(AudioFormat.CHANNEL_OUT_STEREO).build())
                .setTransferMode(AudioTrack.MODE_STATIC).setBufferSizeInBytes(signal.length * 2).build();
        try {
            if (track.write(signal, 0, signal.length) != signal.length
                    || track.setLoopPoints(0, FRAMES, -1) != AudioTrack.SUCCESS) {
                throw new IllegalStateException("Could not prepare fixture audio");
            }
            track.play();
            return track;
        } catch (RuntimeException error) {
            track.release();
            throw error;
        }
    }

    private void session(String action, int id) {
        Intent event = new Intent(action).setPackage("com.contoureq.android")
                .putExtra(AudioEffect.EXTRA_AUDIO_SESSION, id)
                .putExtra(AudioEffect.EXTRA_PACKAGE_NAME, getTargetContext().getPackageName());
        getTargetContext().sendBroadcast(event);
    }

    private String measure(int id) {
        Visualizer probe = null;
        try {
            probe = new Visualizer(id);
            int size = Visualizer.getCaptureSizeRange()[1];
            if (probe.setCaptureSize(size) != Visualizer.SUCCESS
                    || probe.setScalingMode(Visualizer.SCALING_MODE_NORMALIZED) != Visualizer.SUCCESS
                    || probe.setEnabled(true) != Visualizer.SUCCESS) return "Visualizer configuration rejected";
            SystemClock.sleep(250);
            return sample(probe, size);
        } catch (RuntimeException error) {
            return error.toString();
        } finally {
            if (probe != null) probe.release();
        }
    }

    private String sample(Visualizer probe, int size) {
        byte[] waveform = new byte[size];
        short[] samples = new short[size];
        double rate = probe.getSamplingRate() / 1000.0;
        double low = 0;
        double high = 0;
        for (int count = 0; count < 12; count++) {
            if (probe.getWaveForm(waveform) != Visualizer.SUCCESS) return "Waveform unavailable";
            for (int index = 0; index < size; index++) samples[index] = (short) ((waveform[index] & 255) - 128);
            low += power(samples, rate, firstHz);
            high += power(samples, rate, referenceHz);
            SystemClock.sleep(45);
        }
        if (low < 1 || high < 1) return "No measurable tone";
        return String.format(Locale.US, "%.2f dB (%d Hz / %d Hz), power %.0f / %.0f, %d Hz",
                ratio(low, high), firstHz, referenceHz, low, high, (int) rate);
    }

    private String measureAcoustic() {
        AudioRecord microphone = new AudioRecord.Builder()
                .setAudioSource(MediaRecorder.AudioSource.UNPROCESSED)
                .setAudioFormat(new AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .setSampleRate(RATE).setChannelMask(AudioFormat.CHANNEL_IN_MONO).build())
                .setBufferSizeInBytes(RATE).build();
        try {
            microphone.startRecording();
            short[] signal = new short[4_800];
            double low = 0;
            double high = 0;
            double lowFloor = 0;
            double highFloor = 0;
            for (int window = 0; window < 15; window++) {
                if (microphone.read(signal, 0, signal.length, AudioRecord.READ_BLOCKING) != signal.length) {
                    return "Microphone sample unavailable";
                }
                if (window < 4) continue;
                low += power(signal, RATE, firstHz);
                high += power(signal, RATE, referenceHz);
                lowFloor += (power(signal, RATE, firstHz - 40) + power(signal, RATE, firstHz + 40)) / 2;
                highFloor += (power(signal, RATE, referenceHz - 40) + power(signal, RATE, referenceHz + 40)) / 2;
            }
            if (low < 1 || high < 1) return "No measurable acoustic tones";
            return String.format(Locale.US, "%.2f dB (%d Hz / %d Hz); above nearby noise %.1f / %.1f dB",
                    ratio(low, high), firstHz, referenceHz, ratio(low, lowFloor), ratio(high, highFloor));
        } finally {
            microphone.release();
        }
    }

    private int testFrequency(String key, String fallback) {
        int frequency = Integer.parseInt(args.getString(key, fallback));
        if (frequency < 100 || frequency > 16_000 || frequency % 5 != 0) {
            throw new IllegalArgumentException(key + " must be between 100 and 16000 Hz, in 5-Hz increments");
        }
        return frequency;
    }

    private double ratio(double numerator, double denominator) {
        return 10 * Math.log10(numerator / Math.max(1, denominator));
    }

    private double power(short[] waveform, double rate, double frequency) {
        double cosine = 0;
        double sine = 0;
        for (int index = 0; index < waveform.length; index++) {
            double value = waveform[index];
            value *= 0.5 - 0.5 * Math.cos(2 * Math.PI * index / (waveform.length - 1));
            double angle = 2 * Math.PI * index * frequency / rate;
            cosine += value * Math.cos(angle);
            sine += value * Math.sin(angle);
        }
        return cosine * cosine + sine * sine;
    }
}
