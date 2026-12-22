// SPDX-License-Identifier: AGPL-3.0-or-later
package nodomain.freeyourgadget.gadgetbridge.service.devices.veryfit;

import android.media.AudioDeviceInfo;

/** The selected transport is fixed for a playback attempt. Never auto-fallback. */
enum VoiceRoute {
    TRACK_FIRST("SCO · pista primero"),
    DEVICE_FIRST("SCO · solicitar ruta primero"),
    MEDIA("A2DP · multimedia");

    final String label;
    VoiceRoute(String label) { this.label = label; }

    boolean accepts(int api, int type, String requested, String actual) {
        return requested != null && !requested.isEmpty() && requested.equalsIgnoreCase(actual)
                && (this == MEDIA ? api >= 36 && type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP
                                  : type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO);
    }

    static boolean fixture(int seconds) {
        return seconds == 5 || seconds == 15 || seconds == 30 || seconds == 60;
    }
}
