package com.contoureq.android;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

record Band(double hz, double gain, double width) {
    Band {
        hz = Profile.clamp(hz, 20, 16_000);
        gain = Profile.clamp(gain, -12, 12);
        width = Profile.clamp(width, 0.35, 4);
    }

    double response(double frequency) {
        if (gain == 0) return 0;
        double a = Math.pow(10, gain / 40);
        double x = frequency / hz;
        double real = 1 - x * x;
        double imaginary = x * 2 * Math.sinh(Math.log(2) * width / 2);
        double numerator = real * real + Math.pow(imaginary * a, 2);
        double denominator = real * real + Math.pow(imaginary / a, 2);
        return 10 * Math.log10(numerator / denominator);
    }
}

record Profile(String name, List<Band> bands) {
    static final String CUSTOM = "Unsaved preset";
    static final Profile FLAT = preset("Flat", 0, 0, 0, 0, 0);
    static final List<Profile> FACTORY = List.of(
            FLAT,
            preset("Bass lift", 5, 2, 0, 0, 0),
            preset("Vocal focus", -2, -1, 1.5, 3, 0),
            preset("Soft treble", 0, 0, 0, -1.5, -4),
            new Profile("Sub-bass", List.of(
                    new Band(45, 5.5, 1.45), new Band(100, 1.5, 1.1), new Band(280, -1, 1.1),
                    new Band(2_500, 0, 1.2), new Band(8_000, 0, 1.3))),
            preset("Warm balance", 2.5, 1.5, 0, -.5, -2),
            new Profile("Clear speech", List.of(
                    new Band(110, -4, 1.6), new Band(330, -2, 1.2), new Band(1_100, 1.5, 1.1),
                    new Band(2_800, 4, 1.4), new Band(7_500, -1, 1.3))),
            new Profile("Bass cleanup", List.of(
                    new Band(70, -1.5, 1.25), new Band(170, -4.5, 1.6), new Band(360, -1.5, 1.2),
                    new Band(2_500, 0, 1.2), new Band(8_000, 0, 1.3))),
            preset("V-shaped", 3.5, 1, -2, 1.5, 4),
            preset("Treble lift", 0, 0, 0, 1.5, 4),
            new Profile("Test cut · 500 Hz", List.of(
                    new Band(80, 0, 1.3), new Band(250, 0, 1.1),
                    new Band(500, -12, 1), new Band(2_500, 0, 1.2), new Band(8_000, 0, 1.3))));

    Profile {
        bands = List.copyOf(bands);
        if (bands.size() != 5) throw new IllegalArgumentException("Expected five bands");
    }

    private static Profile preset(String name, double bass, double low, double mid, double high, double treble) {
        return new Profile(name, List.of(
                new Band(80, bass, 1.3), new Band(250, low, 1.1), new Band(800, mid, 1.2),
                new Band(2_500, high, 1.2), new Band(8_000, treble, 1.3)));
    }

    Profile replaceBand(int index, Band band) {
        ArrayList<Band> updated = new ArrayList<>(bands);
        updated.set(index, band);
        return new Profile(CUSTOM, updated);
    }

    Profile renamed(String label) {
        return new Profile(label, bands);
    }

    double response(double frequency) {
        double gain = 0;
        for (Band band : bands) gain += band.response(frequency);
        return gain;
    }

    // DynamicsProcessing accepts ordered frequency slices. Sample the target at each slice center.
    static double edge(int index, int count) {
        return index == count - 1 ? 48_000 : 24 * Math.pow(20_000.0 / 24, index / (double) (count - 2));
    }

    float sliceGain(int index, int count) {
        double midpoint = index == 0 ? 17 : Math.sqrt(edge(index - 1, count) * edge(index, count));
        if (index == count - 1) midpoint = 22_000;
        return (float) clamp(response(midpoint), -24, 24);
    }

    float inputGain(int count) {
        float peak = 0;
        for (int index = 0; index < count; index++) peak = Math.max(peak, sliceGain(index, count));
        return -peak;
    }

    JSONObject toJson() throws JSONException {
        JSONArray points = new JSONArray();
        for (Band band : bands) {
            points.put(new JSONArray().put(band.hz()).put(band.gain()).put(band.width()));
        }
        return new JSONObject().put("name", name).put("bands", points);
    }

    static Profile fromJson(JSONObject object) throws JSONException {
        JSONArray points = object.getJSONArray("bands");
        ArrayList<Band> bands = new ArrayList<>();
        if (points.length() != 5) throw new JSONException("Band count");
        for (int index = 0; index < points.length(); index++) {
            JSONArray point = points.getJSONArray(index);
            bands.add(new Band(point.getDouble(0), point.getDouble(1), point.getDouble(2)));
        }
        return new Profile(object.getString("name"), bands);
    }

    static double clamp(double value, double lower, double upper) {
        return Double.isFinite(value) ? Math.max(lower, Math.min(upper, value)) : lower;
    }
}
