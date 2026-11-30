package com.contoureq.android;

import android.media.AudioAttributes;
import android.media.AudioDeviceInfo;
import android.media.AudioManager;
import android.media.MediaRouter;

import java.util.List;

record MediaOutput(Kind kind, int deviceId, String details) {
    enum Kind {
        SPEAKER("Phone speaker"), WIRED("Wired headphones"), BLUETOOTH("Bluetooth"),
        OTHER("Other output"), MULTIPLE("Multiple outputs"), UNKNOWN("Output unavailable");

        final String title;
        Kind(String title) { this.title = title; }
        boolean supported() { return this == SPEAKER || this == WIRED || this == BLUETOOTH; }
    }

    static final AudioAttributes MEDIA = new AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_MEDIA)
            .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
            .build();

    static MediaOutput current(AudioManager audio) {
        try {
            List<AudioDeviceInfo> devices = audio.getAudioDevicesForAttributes(MEDIA);
            if (devices.isEmpty()) return unknown();
            MediaOutput first = from(devices.get(0));
            boolean multiple = devices.stream().anyMatch(device -> device.getId() != first.deviceId);
            return multiple ? new MediaOutput(Kind.MULTIPLE, -1, "Android selected more than one media device.")
                    : first;
        } catch (RuntimeException error) {
            return unknown();
        }
    }

    static MediaOutput from(AudioDeviceInfo device) {
        Kind kind = switch (device.getType()) {
            case AudioDeviceInfo.TYPE_BUILTIN_SPEAKER, AudioDeviceInfo.TYPE_BUILTIN_SPEAKER_SAFE -> Kind.SPEAKER;
            case AudioDeviceInfo.TYPE_WIRED_HEADPHONES, AudioDeviceInfo.TYPE_WIRED_HEADSET,
                    AudioDeviceInfo.TYPE_USB_HEADSET, AudioDeviceInfo.TYPE_USB_DEVICE,
                    AudioDeviceInfo.TYPE_USB_ACCESSORY, AudioDeviceInfo.TYPE_LINE_ANALOG -> Kind.WIRED;
            case AudioDeviceInfo.TYPE_BLUETOOTH_A2DP, AudioDeviceInfo.TYPE_BLE_HEADSET,
                    AudioDeviceInfo.TYPE_BLE_SPEAKER, AudioDeviceInfo.TYPE_BLE_BROADCAST,
                    AudioDeviceInfo.TYPE_HEARING_AID -> Kind.BLUETOOTH;
            default -> Kind.OTHER;
        };
        CharSequence productName = device.getProductName();
        String name = productName == null ? "" : productName.toString().strip();
        return new MediaOutput(kind, device.getId(), kind == Kind.SPEAKER || name.isEmpty()
                ? "Android media route" : name);
    }

    static MediaOutput routerFallback(MediaRouter router, AudioManager audio) {
        try {
            MediaRouter.RouteInfo selected = router.getSelectedRoute(MediaRouter.ROUTE_TYPE_LIVE_AUDIO);
            if (selected == null) return unknown();
            if (selected.getDeviceType() == MediaRouter.RouteInfo.DEVICE_TYPE_BLUETOOTH) {
                String name = selected.getName().toString();
                MediaOutput single = null;
                for (AudioDeviceInfo device : audio.getDevices(AudioManager.GET_DEVICES_OUTPUTS)) {
                    MediaOutput candidate = from(device);
                    if (candidate.kind != Kind.BLUETOOTH) continue;
                    if (candidate.details.equals(name)) return candidate;
                    single = single == null ? candidate : new MediaOutput(Kind.BLUETOOTH, -1, name);
                }
                return single == null ? new MediaOutput(Kind.BLUETOOTH, -1, name) : single;
            }
            if (selected.getPlaybackType() == MediaRouter.RouteInfo.PLAYBACK_TYPE_REMOTE) {
                return new MediaOutput(Kind.OTHER, -1, "Remote media output can bypass local audio effects.");
            }
        } catch (RuntimeException unavailable) {
            return unknown();
        }
        return unknown();
    }

    static MediaOutput unknown() {
        return new MediaOutput(Kind.UNKNOWN, -1, "Android hasn’t reported a media route.");
    }
}
