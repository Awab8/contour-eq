package com.contoureq.android;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.res.ColorStateList;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.media.AudioManager;
import android.text.TextUtils;
import android.media.audiofx.AudioEffect;
import android.os.Bundle;
import android.text.InputFilter;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.WindowInsets;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

public final class MainActivity extends Activity {
    static final int ACCENT = 0xffff6159;
    static final int MUTED = 0xffb6b4b0;
    static final int TEXT = 0xfff4f2ef;
    private static final int BG = 0xff0b0b0b;
    private static final int CARD = 0xff171717;
    private static final int CONTROL = 0xff212121;
    private static final int BORDER = 0xff3a3a3a;
    private static final int WARM = 0xffffc68d;
    private static final int GAP = 11;

    private EqApp app;
    private SoundCheck sound;
    private MediaOutput route = MediaOutput.unknown();
    private Profile profile = Profile.FLAT;
    private EqApp.Status displayedStatus;
    private Profile trimProfile;
    private int trimSlices;
    private int selected;
    private boolean rendering;
    private boolean requestedNotification;
    private LinearLayout root;
    private View indicator;
    private TextView outputTitle, outputDetail, statusTitle, statusDetail, preset, headroom, test;
    private TextView bandTitle, frequencyValue, gainValue, bandwidthValue;
    private Switch toggle;
    private ResponseGraph graph;
    private SeekBar frequency, gain, bandwidth;
    private final TextView[] bandButtons = new TextView[5];
    private final Runnable refresh = this::renderState;
    private final Runnable poll = new Runnable() {
        @Override public void run() {
            renderState();
            app.main.postDelayed(this, 700);
        }
    };

    @Override
    protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        app = (EqApp) getApplication();
        setVolumeControlStream(AudioManager.STREAM_MUSIC);
        sound = new SoundCheck(app, refresh);
        if (saved != null) {
            selected = saved.getInt("selected", 0);
            requestedNotification = saved.getBoolean("asked_notification");
        }
        buildLayout();
        receivePanel(getIntent());
    }

    @Override
    protected void onResume() {
        super.onResume();
        app.updateUi = refresh;
        app.main.removeCallbacks(poll);
        poll.run();
    }

    @Override
    protected void onPause() {
        app.main.removeCallbacks(poll);
        if (app.updateUi == refresh) app.updateUi = null;
        sound.stop();
        super.onPause();
    }

    @Override
    protected void onSaveInstanceState(Bundle state) {
        state.putInt("selected", selected);
        state.putBoolean("asked_notification", requestedNotification);
        super.onSaveInstanceState(state);
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        receivePanel(intent);
    }

    private void receivePanel(Intent intent) {
        if (intent == null || !AudioEffect.ACTION_DISPLAY_AUDIO_EFFECT_CONTROL_PANEL.equals(intent.getAction())) return;
        int id = intent.getIntExtra(AudioEffect.EXTRA_AUDIO_SESSION, 0);
        if (id > 0) {
            app.panelSession = id;
            app.refreshEngine();
        }
    }

    private void buildLayout() {
        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.setClipToPadding(false);
        scroll.setBackgroundColor(BG);
        scroll.setVerticalScrollBarEnabled(false);
        scroll.setOnApplyWindowInsetsListener((view, insets) -> {
            android.graphics.Insets safe = insets.getInsets(
                    WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
            view.setPadding(safe.left, safe.top, safe.right, safe.bottom);
            return insets;
        });
        root = column();
        root.setPadding(dp(16), dp(5), dp(16), dp(12));
        scroll.addView(root, new ScrollView.LayoutParams(-1, -2));
        setContentView(scroll);
        header();
        overview();
        response();
        editor();
        footer();
    }

    private void header() {
        LinearLayout header = row();
        ImageView icon = new ImageView(this);
        icon.setImageResource(R.drawable.ic_contour);
        icon.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        header.addView(icon, new LinearLayout.LayoutParams(dp(38), dp(38)));
        TextView name = label("CONTOUR EQ", 29, TEXT, "sans-serif-medium");
        name.setTypeface(getResources().getFont(R.font.doto));
        name.setFontVariationSettings("'ROND' 100, 'wght' 800");
        name.setSingleLine(true);
        name.setAutoSizeTextTypeUniformWithConfiguration(18, 29, 1, TypedValue.COMPLEX_UNIT_SP);
        name.setContentDescription("Contour EQ");
        LinearLayout.LayoutParams titleParams = new LinearLayout.LayoutParams(0, -2, 1);
        titleParams.leftMargin = dp(10);
        header.addView(name, titleParams);
        TextView help = button("Help", this::showHelp, false);
        help.setPadding(dp(12), 0, dp(12), 0);
        header.addView(help, new LinearLayout.LayoutParams(-2, dp(48)));
        root.addView(header, new LinearLayout.LayoutParams(-1, dp(54)));
    }

    private void overview() {
        LinearLayout card = card();
        card.setPadding(dp(14), dp(12), dp(14), dp(12));
        LinearLayout routeRow = row();
        LinearLayout labels = column();
        labels.addView(caption("MEDIA OUTPUT"));
        outputTitle = label("", 23, TEXT, "sans-serif-medium");
        labels.addView(outputTitle, margins(-1, -2, 3));
        outputDetail = label("", 12, MUTED, "sans-serif");
        labels.addView(outputDetail, margins(-1, -2, 2));
        routeRow.addView(labels, new LinearLayout.LayoutParams(0, -2, 1));
        toggle = new Switch(this);
        toggle.setShowText(false);
        toggle.setContentDescription("Enable equalization");
        toggle.setMinWidth(dp(52));
        toggle.setMinHeight(dp(48));
        int[][] states = { {android.R.attr.state_checked}, {} };
        toggle.setThumbTintList(new ColorStateList(states, new int[] {ACCENT, 0xffc5c3bf}));
        toggle.setTrackTintList(new ColorStateList(states, new int[] {0xff842f2a, 0xff646464}));
        toggle.setOnCheckedChangeListener((view, checked) -> {
            if (rendering) return;
            app.enable(checked);
            if (checked && !requestedNotification
                    && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
                requestedNotification = true;
                requestPermissions(new String[] {Manifest.permission.POST_NOTIFICATIONS}, 1);
            }
            if (app.startError != null) Toast.makeText(this, app.startError, Toast.LENGTH_LONG).show();
        });
        routeRow.addView(toggle, new LinearLayout.LayoutParams(-2, dp(48)));
        card.addView(routeRow);
        View rule = new View(this);
        rule.setBackgroundColor(BORDER);
        card.addView(rule, margins(-1, 1, 10));
        LinearLayout statusRow = row();
        indicator = new View(this);
        LinearLayout.LayoutParams dot = new LinearLayout.LayoutParams(dp(8), dp(8));
        dot.rightMargin = dp(8);
        statusRow.addView(indicator, dot);
        statusTitle = label("", 14, TEXT, "sans-serif-medium");
        statusRow.addView(statusTitle);
        card.addView(statusRow, margins(-1, -2, 9));
        statusDetail = label("", 12, MUTED, "sans-serif");
        statusDetail.setLineSpacing(dp(2), 1);
        card.addView(statusDetail, margins(-1, -2, 3));
        root.addView(card, margins(-1, -2, 8));
    }

    private void response() {
        LinearLayout card = card();
        LinearLayout title = row();
        title.setPadding(dp(13), dp(7), dp(9), 0);
        TextView heading = label("Frequency response", 16, TEXT, "sans-serif-medium");
        title.addView(heading, new LinearLayout.LayoutParams(0, -2, 1));
        headroom = label("", 11, TEXT, "monospace");
        headroom.setPadding(dp(8), dp(3), dp(8), dp(3));
        headroom.setBackground(background(CONTROL, 9, BORDER));
        title.addView(headroom);
        card.addView(title, new LinearLayout.LayoutParams(-1, dp(34)));
        graph = new ResponseGraph(this);
        card.addView(graph, new LinearLayout.LayoutParams(-1, dp(147)));
        TextView note = label("Target curve · Frequency in Hz · Gain in dB", 11, MUTED, "sans-serif");
        note.setPadding(dp(13), 0, dp(13), dp(9));
        card.addView(note);
        root.addView(card, margins(-1, -2, GAP));

        LinearLayout presetRow = row();
        preset = button("Flat  ▾", this::choosePreset, false);
        preset.setGravity(Gravity.CENTER_VERTICAL | Gravity.START);
        preset.setPadding(dp(13), 0, dp(8), 0);
        presetRow.addView(preset, new LinearLayout.LayoutParams(0, dp(48), 1));
        TextView save = button("Save as…", this::savePreset, true);
        save.setPadding(dp(14), 0, dp(14), 0);
        LinearLayout.LayoutParams saveParams = new LinearLayout.LayoutParams(-2, dp(48));
        saveParams.leftMargin = dp(8);
        presetRow.addView(save, saveParams);
        root.addView(presetRow, margins(-1, -2, GAP));
    }

    private void editor() {
        LinearLayout card = card();
        card.setPadding(dp(12), dp(10), dp(12), dp(5));
        LinearLayout header = row();
        bandTitle = label("", 16, TEXT, "sans-serif-medium");
        header.addView(bandTitle, new LinearLayout.LayoutParams(0, -2, 1));
        TextView filterType = caption("PEAKING FILTER");
        header.addView(filterType);
        card.addView(header);
        LinearLayout selector = row();
        for (int index = 0; index < bandButtons.length; index++) {
            final int band = index;
            bandButtons[index] = button("", () -> { selected = band; renderEditor(); }, false);
            bandButtons[index].setTypeface(Typeface.create("monospace", Typeface.BOLD));
            LinearLayout.LayoutParams size = new LinearLayout.LayoutParams(0, dp(46), 1);
            if (index > 0) size.leftMargin = dp(5);
            selector.addView(bandButtons[index], size);
        }
        card.addView(selector, margins(-1, -2, 7));
        frequencyValue = parameterLabel(card, "Frequency");
        frequency = slider(card, "Frequency", 1_000);
        gainValue = parameterLabel(card, "Gain");
        gain = slider(card, "Gain", 240);
        bandwidthValue = parameterLabel(card, "Bandwidth");
        bandwidth = slider(card, "Bandwidth", 365);
        root.addView(card, margins(-1, -2, GAP));
    }

    private void footer() {
        test = button("Play test signal", this::toggleTest, false);
        root.addView(test, margins(-1, dp(48), GAP));
    }

    private void renderState() {
        MediaOutput current = app.output();
        if (!current.equals(route)) {
            route = current;
            outputTitle.setText(route.kind().title);
            outputDetail.setText(route.kind().supported() ? "Auto-switching profile · " + route.details() : route.details());
            app.refreshEngine();
        } else if (outputTitle.length() == 0) {
            outputTitle.setText(route.kind().title);
            outputDetail.setText(route.details());
        }
        EqApp.Status status = app.status;
        rendering = true;
        toggle.setChecked(app.requested);
        rendering = false;
        if (!status.equals(displayedStatus)) {
            displayedStatus = status;
            statusTitle.setText(status.title());
            int stateColor = status.ready() ? ACCENT : (status.requested() ? WARM : MUTED);
            indicator.setBackground(background(stateColor, 10, 0));
            statusTitle.setTextColor(status.requested() && !status.ready() ? WARM : TEXT);
        }
        updateText(statusDetail, app.startError == null ? status.message() : app.startError);
        Profile active = app.store.profile(route.kind());
        if (!profile.equals(active) || bandTitle.length() == 0) {
            profile = active;
            renderEditor();
        }
        showHeadroom();
        updateText(test, sound.playing() ? getString(R.string.stop_signal) : getString(R.string.play_signal));
    }

    private void renderEditor() {
        Band band = profile.bands().get(selected);
        graph.show(profile, selected);
        preset.setText(getString(R.string.preset_dropdown, profile.name()));
        preset.setContentDescription("Choose preset. Current: " + profile.name());
        bandTitle.setText(getString(R.string.band_title, selected + 1));
        for (int index = 0; index < bandButtons.length; index++) {
            TextView button = bandButtons[index];
            double hz = profile.bands().get(index).hz();
            button.setText(shortFrequency(hz));
            button.setContentDescription("Band " + (index + 1) + ", " + Math.round(hz) + " hertz");
            button.setSelected(index == selected);
            styleButton(button, index == selected);
        }
        rendering = true;
        frequency.setProgress((int) Math.round(1_000 * Math.log(band.hz() / 20) / Math.log(800)));
        gain.setProgress((int) Math.round((band.gain() + 12) * 10));
        bandwidth.setProgress((int) Math.round((band.width() - .35) * 100));
        rendering = false;
        String hertz = String.format(Locale.US, "%,d Hz", Math.round(band.hz()));
        String decibels = String.format(Locale.US, "%+.1f dB", band.gain());
        String octaves = String.format(Locale.US, "%.2f oct", band.width());
        frequencyValue.setText(hertz);
        gainValue.setText(decibels);
        bandwidthValue.setText(octaves);
        frequency.setStateDescription(hertz);
        gain.setStateDescription(decibels);
        bandwidth.setStateDescription(octaves);
        showHeadroom();
    }

    private void showHeadroom() {
        int slices = app.status.slices();
        if (slices == trimSlices && profile.equals(trimProfile)) return;
        trimProfile = profile;
        trimSlices = slices;
        double trim = profile.inputGain(slices == 0 ? NativeEq.PREFERRED_SLICES : slices);
        headroom.setText(trim < -.04 ? String.format(Locale.US, "%.1f dB trim", trim) : "0 dB trim");
    }

    private void updateText(TextView view, String next) {
        if (!TextUtils.equals(view.getText(), next)) view.setText(next);
    }

    private void choosePreset() {
        List<Profile> saved = app.store.savedPresets();
        List<Profile> presets = new ArrayList<>(saved);
        presets.addAll(Profile.FACTORY);
        String[] names = new String[presets.size()];
        for (int index = 0; index < names.length; index++) {
            String name = presets.get(index).name();
            names[index] = index < saved.size() ? getString(R.string.saved_preset_label, name) : name;
        }
        MediaOutput.Kind destination = route.kind();
        new AlertDialog.Builder(this).setTitle("Preset for " + destination.title)
                .setSingleChoiceItems(names, presets.indexOf(profile), (dialog, index) -> {
                    assign(destination, presets.get(index));
                    dialog.dismiss();
                }).setNegativeButton("Cancel", null).show();
    }

    private void savePreset() {
        MediaOutput.Kind destination = route.kind();
        Profile draft = profile;
        EditText input = new EditText(this);
        input.setSingleLine(true);
        input.setHint("Preset name");
        input.setFilters(new InputFilter[] {new InputFilter.LengthFilter(32)});
        LinearLayout box = column();
        box.setPadding(dp(24), 0, dp(24), 0);
        box.addView(input, new LinearLayout.LayoutParams(-1, dp(52)));
        AlertDialog dialog = new AlertDialog.Builder(this).setTitle("Save preset")
                .setView(box).setNegativeButton("Cancel", null).setPositiveButton("Save", null).create();
        dialog.setOnShowListener(shown -> dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(view -> {
            String name = input.getText().toString().strip();
            boolean match = app.store.savedPresets().stream().anyMatch(item -> item.name().equalsIgnoreCase(name));
            boolean reserved = Profile.FACTORY.stream().anyMatch(item -> item.name().equalsIgnoreCase(name));
            if (name.isEmpty() || name.equalsIgnoreCase(Profile.CUSTOM) || (reserved && !match)) {
                input.setError(name.isEmpty() ? "Enter a name" : "Choose another name");
                return;
            }
            if (match) {
                new AlertDialog.Builder(this).setTitle("Replace “" + name + "”?")
                        .setMessage("Switching to this preset in the future will use the new curve.")
                        .setNegativeButton("Cancel", null).setPositiveButton("Replace", (ignored, which) -> {
                            finishSaving(destination, draft, name);
                            dialog.dismiss();
                        }).show();
            } else {
                finishSaving(destination, draft, name);
                dialog.dismiss();
            }
        }));
        dialog.show();
    }

    private void finishSaving(MediaOutput.Kind destination, Profile draft, String name) {
        app.store.savePreset(destination, draft, name);
        app.refreshEngine();
        renderState();
    }

    private void assign(MediaOutput.Kind destination, Profile chosen) {
        app.store.assign(destination, chosen);
        app.refreshEngine();
        renderState();
    }

    private void showHelp() {
        String message = "Contour uses Android’s native DynamicsProcessing. The shared media mix is tried first. "
                + "When Android rejects it, Contour can process sessions that playback apps explicitly share. "
                + "Restart playback after turning EQ on if an app shares its session only at startup.\n\n"
                + "“Processing active” means Android enabled an effect while media was playing. "
                + "Direct or offloaded playback, app-specific routing, calls and remote playback can bypass it. "
                + "If a player offers an offload or exclusive-output setting, try turning it off.\n\n"
                + "The graph shows the requested filter curve. Android approximates it with frequency slices. "
                + "Narrow adjustments at low frequencies may be less precise. "
                + "Trim reduces the input level when bands boost frequencies.\n\n"
                + "Sound check: select Test cut · 500 Hz, play the quiet test signal, then switch EQ off and on. "
                + "The lower tone should get quieter. Use the route label to confirm your output.";
        String mode = app.store.sessionsOnly() ? "Use shared mix when possible" : "Use sessions only";
        new AlertDialog.Builder(this).setTitle("Playback compatibility").setMessage(message)
                .setNeutralButton(mode, (dialog, index) -> {
                    app.store.setSessionsOnly(!app.store.sessionsOnly());
                    app.refreshEngine();
                    Toast.makeText(this, app.store.sessionsOnly() ? "Session-only mode enabled" :
                            "Shared mix preferred", Toast.LENGTH_SHORT).show();
                }).setPositiveButton("Done", null).show();
    }

    private void toggleTest() {
        if (sound.playing()) sound.stop();
        else if (!sound.start()) Toast.makeText(this, "Android could not start the test signal.", Toast.LENGTH_SHORT).show();
    }

    private SeekBar slider(LinearLayout group, String name, int max) {
        SeekBar bar = new SeekBar(this);
        bar.setMax(max);
        bar.setKeyProgressIncrement(max == 1_000 ? 15 : 5);
        bar.setPadding(dp(9), 0, dp(9), 0);
        bar.setContentDescription(name);
        bar.setProgressTintList(ColorStateList.valueOf(TEXT));
        bar.setProgressBackgroundTintList(ColorStateList.valueOf(0xff8c8c8c));
        bar.setThumbTintList(ColorStateList.valueOf(ACCENT));
        group.addView(bar, new LinearLayout.LayoutParams(-1, dp(44)));
        bar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onStartTrackingTouch(SeekBar bar) {}
            @Override public void onStopTrackingTouch(SeekBar bar) {}
            @Override public void onProgressChanged(SeekBar bar, int progress, boolean fromUser) {
                if (!fromUser || rendering) return;
                Band before = profile.bands().get(selected);
                Band after = switch (name) {
                    case "Frequency" -> new Band(Math.round(20 * Math.pow(800, progress / 1_000.0)),
                            before.gain(), before.width());
                    case "Gain" -> new Band(before.hz(), (progress - 120) / 10.0, before.width());
                    default -> new Band(before.hz(), before.gain(), (35 + progress) / 100.0);
                };
                if (!before.equals(after)) assign(route.kind(), profile.replaceBand(selected, after));
            }
        });
        return bar;
    }

    private TextView parameterLabel(LinearLayout group, String name) {
        LinearLayout row = row();
        TextView title = label(name, 13, MUTED, "sans-serif");
        row.addView(title, new LinearLayout.LayoutParams(0, -2, 1));
        TextView value = label("", 13, TEXT, "monospace");
        row.addView(value);
        group.addView(row, margins(-1, -2, 5));
        return value;
    }

    private String shortFrequency(double hz) {
        if (hz < 1_000) return Long.toString(Math.round(hz));
        String number = String.format(Locale.US, "%.1f", hz / 1_000);
        return (number.endsWith(".0") ? number.substring(0, number.length() - 2) : number) + "k";
    }

    private LinearLayout row() {
        LinearLayout layout = new LinearLayout(this);
        layout.setGravity(Gravity.CENTER_VERTICAL);
        layout.setOrientation(LinearLayout.HORIZONTAL);
        return layout;
    }

    private LinearLayout column() {
        LinearLayout layout = new LinearLayout(this);
        layout.setOrientation(LinearLayout.VERTICAL);
        return layout;
    }

    private LinearLayout card() {
        LinearLayout layout = column();
        layout.setBackground(background(CARD, 21, BORDER));
        return layout;
    }

    private TextView label(String text, int size, int color, String font) {
        TextView view = new TextView(this);
        view.setText(text);
        view.setTextSize(size);
        view.setTextColor(color);
        view.setTypeface(Typeface.create(font, Typeface.NORMAL));
        return view;
    }

    private TextView caption(String text) {
        TextView label = label(text, 10, MUTED, "monospace");
        label.setLetterSpacing(.12f);
        return label;
    }

    private TextView button(String text, Runnable click, boolean highlighted) {
        TextView view = label(text, 14, TEXT, "sans-serif-medium");
        view.setGravity(Gravity.CENTER);
        view.setMinHeight(dp(44));
        view.setMaxLines(1);
        view.setEllipsize(android.text.TextUtils.TruncateAt.END);
        view.setOnClickListener(button -> click.run());
        view.setFocusable(true);
        view.setAccessibilityDelegate(new View.AccessibilityDelegate() {
            @Override public void onInitializeAccessibilityNodeInfo(View host,
                    android.view.accessibility.AccessibilityNodeInfo info) {
                super.onInitializeAccessibilityNodeInfo(host, info);
                info.setClassName("android.widget.Button");
            }
        });
        styleButton(view, highlighted);
        return view;
    }

    private void styleButton(TextView button, boolean highlighted) {
        button.setTextColor(highlighted ? BG : TEXT);
        int ripple = highlighted ? 0x30000000 : 0x30ffffff;
        button.setBackground(new RippleDrawable(ColorStateList.valueOf(ripple),
                background(highlighted ? TEXT : CONTROL, 24, highlighted ? 0 : BORDER), null));
    }

    private GradientDrawable background(int color, int radius, int stroke) {
        GradientDrawable shape = new GradientDrawable();
        shape.setColor(color);
        shape.setCornerRadius(dp(radius));
        if (stroke != 0) shape.setStroke(dp(1), stroke);
        return shape;
    }

    private LinearLayout.LayoutParams margins(int width, int height, int top) {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(width > 0 ? dp(width) : width,
                height > 0 ? dp(height) : height);
        params.topMargin = dp(top);
        return params;
    }

    private int dp(float value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }
}
