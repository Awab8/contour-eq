package com.contoureq.android;

import android.media.audiofx.AudioEffect;
import android.media.audiofx.DynamicsProcessing;
import android.util.Log;

final class NativeEq implements AutoCloseable {
    static final int PREFERRED_SLICES = 48;
    static final String TAG = "ContourEQ";
    private static final int[] SLICE_COUNTS = { PREFERRED_SLICES, 32, 16 };
    private final DynamicsProcessing effect;
    final int slices;
    private Profile applied;
    private float headroom;

    private NativeEq(DynamicsProcessing effect, int slices) {
        this.effect = effect;
        this.slices = slices;
    }

    static NativeEq open(int sessionId, Profile profile, Runnable onChanged) {
        RuntimeException failure = null;
        for (int slices : SLICE_COUNTS) {
            NativeEq instance = null;
            try {
                DynamicsProcessing.Config config = new DynamicsProcessing.Config.Builder(
                        DynamicsProcessing.VARIANT_FAVOR_FREQUENCY_RESOLUTION,
                        2, true, slices, false, 0, false, 0, false)
                        .setPreferredFrameDuration(45)
                        .build();
                instance = new NativeEq(new DynamicsProcessing(0, sessionId, config), slices);
                if (!instance.effect.hasControl()) {
                    throw new IllegalStateException("Another audio effect owns this session");
                }
                instance.apply(profile);
                if (instance.effect.setEnabled(true) != AudioEffect.SUCCESS || !instance.active()) {
                    throw new IllegalStateException("Android refused to enable DynamicsProcessing");
                }
                instance.effect.setControlStatusListener((effect, control) -> onChanged.run());
                instance.effect.setEnableStatusListener((effect, enabled) -> onChanged.run());
                Log.i(TAG, "DynamicsProcessing active session=" + sessionId + " slices=" + slices);
                return instance;
            } catch (RuntimeException rejected) {
                if (instance != null) instance.close();
                failure = rejected;
            }
        }
        throw new IllegalStateException("DynamicsProcessing unavailable on session " + sessionId, failure);
    }

    void apply(Profile profile) {
        if (applied != null && applied.bands().equals(profile.bands())) return;
        if (!effect.hasControl()) throw new IllegalStateException("Effect control was lost");
        DynamicsProcessing.Eq stage = new DynamicsProcessing.Eq(true, true, slices);
        for (int index = 0; index < slices; index++) {
            stage.setBand(index, new DynamicsProcessing.EqBand(
                    true, (float) Profile.edge(index, slices), profile.sliceGain(index, slices)));
        }
        float nextHeadroom = profile.inputGain(slices);
        if (applied == null || nextHeadroom <= headroom) effect.setInputGainAllChannelsTo(nextHeadroom);
        effect.setPreEqAllChannelsTo(stage);
        if (nextHeadroom > headroom) effect.setInputGainAllChannelsTo(nextHeadroom);
        verify(stage, nextHeadroom);
        headroom = nextHeadroom;
        applied = profile;
    }

    private void verify(DynamicsProcessing.Eq stage, float inputGain) {
        int strongest = 0;
        for (int index = 1; index < slices; index++) {
            if (Math.abs(stage.getBand(index).getGain()) > Math.abs(stage.getBand(strongest).getGain())) {
                strongest = index;
            }
        }
        for (int channel = 0; channel < effect.getChannelCount(); channel++) {
            DynamicsProcessing.EqBand actual = effect.getPreEqBandByChannelIndex(channel, strongest);
            DynamicsProcessing.EqBand expected = stage.getBand(strongest);
            if (!actual.isEnabled() || !closeTo(actual.getCutoffFrequency(), expected.getCutoffFrequency(), 1)
                    || !closeTo(actual.getGain(), expected.getGain(), 0.15)
                    || !closeTo(effect.getInputGainByChannelIndex(channel), inputGain, 0.15)) {
                throw new IllegalStateException("Audio effect did not retain the requested parameters");
            }
        }
    }

    private boolean closeTo(float actual, float expected, double tolerance) {
        return Math.abs(actual - expected) <= tolerance;
    }

    boolean active() { return effect.hasControl() && effect.getEnabled(); }

    @Override
    public void close() {
        try {
            effect.setControlStatusListener(null);
            effect.setEnableStatusListener(null);
            if (effect.hasControl() && effect.getEnabled()) effect.setEnabled(false);
        } catch (RuntimeException ignored) {
            // The engine can disappear when the playback route or track is torn down.
        } finally {
            effect.release();
        }
    }
}
