package com.contoureq.android;

import android.content.Context;
import android.content.SharedPreferences;
import android.util.Log;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

final class ProfileStore {
    private final SharedPreferences preferences;

    ProfileStore(Context context) {
        preferences = context.getSharedPreferences("contour", Context.MODE_PRIVATE);
    }

    Profile profile(MediaOutput.Kind output) {
        try {
            return Profile.fromJson(new JSONObject(preferences.getString(key(output), "{}")));
        } catch (JSONException invalid) {
            return Profile.FLAT;
        }
    }

    void assign(MediaOutput.Kind output, Profile profile) {
        try {
            preferences.edit().putString(key(output), profile.toJson().toString()).apply();
        } catch (JSONException invalid) {
            Log.e("ContourEQ", "Could not save output profile", invalid);
        }
    }

    List<Profile> savedPresets() {
        ArrayList<Profile> result = new ArrayList<>();
        try {
            JSONArray custom = new JSONArray(preferences.getString("presets", "[]"));
            for (int index = 0; index < custom.length(); index++) {
                result.add(Profile.fromJson(custom.getJSONObject(index)));
            }
        } catch (JSONException invalid) {
            Log.e("ContourEQ", "Could not read saved presets", invalid);
        }
        return result;
    }

    void savePreset(MediaOutput.Kind output, Profile selected, String name) {
        try {
            JSONArray custom = new JSONArray();
            for (Profile existing : savedPresets()) {
                if (!existing.name().equalsIgnoreCase(name)) {
                    custom.put(existing.toJson());
                }
            }
            Profile preset = selected.renamed(name);
            custom.put(preset.toJson());
            preferences.edit().putString("presets", custom.toString())
                    .putString(key(output), preset.toJson().toString()).apply();
        } catch (JSONException invalid) {
            Log.e("ContourEQ", "Could not save preset", invalid);
        }
    }

    boolean sessionsOnly() { return preferences.getBoolean("sessions_only", false); }

    void setSessionsOnly(boolean value) { preferences.edit().putBoolean("sessions_only", value).apply(); }

    private String key(MediaOutput.Kind output) {
        return "route_" + output.name();
    }
}
