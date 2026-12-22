// SPDX-License-Identifier: AGPL-3.0-or-later
package nodomain.freeyourgadget.gadgetbridge.service.devices.veryfit;

import android.media.AudioDeviceInfo;
import android.os.Build;

import java.util.List;

/** Fresh snapshots only. A masked address is usable only if the output table
 * identifies the very same audio port by the watch's known classic address. */
final class VoiceDevices {
    record Scan(AudioDeviceInfo device, String status, boolean ambiguous) {}

    private static boolean hidden(String address) {
        return address == null || address.isEmpty() || "02:00:00:00:00:00".equals(address)
                || "00:00:00:00:00:00".equals(address);
    }

    static boolean matches(VoiceRoute route, String address, AudioDeviceInfo device, AudioDeviceInfo[] outputs) {
        if (device == null || !device.isSink() || hidden(address)) return false;
        if (!hidden(device.getAddress()))
            return route.accepts(Build.VERSION.SDK_INT, device.getType(), address, device.getAddress());
        if (device.getId() <= 0 || outputs == null) return false;
        boolean exact = false;
        for (AudioDeviceInfo port : outputs) {
            if (port.getId() != device.getId()) continue;
            if (exact || !port.isSink() || port.getType() != device.getType()
                    || !route.accepts(Build.VERSION.SDK_INT, port.getType(), address, port.getAddress())) return false;
            exact = true;
        }
        return exact;
    }

    static Scan scan(VoiceRoute route, String address, List<AudioDeviceInfo> selectable, AudioDeviceInfo[] outputs) {
        int type = route == VoiceRoute.MEDIA ? AudioDeviceInfo.TYPE_BLUETOOTH_A2DP : AudioDeviceInfo.TYPE_BLUETOOTH_SCO;
        int count = 0, masked = 0;
        boolean listed = false, ble = false;
        if (outputs != null) for (AudioDeviceInfo port : outputs) {
            if (port.getType() == type && address.equalsIgnoreCase(port.getAddress())) listed = true;
        }
        AudioDeviceInfo found = null;
        for (AudioDeviceInfo device : selectable) {
            if (device.getType() == AudioDeviceInfo.TYPE_BLE_HEADSET) ble = true;
            if (device.getType() != type || !device.isSink()) continue;
            count++;
            if (hidden(device.getAddress())) masked++;
            if (!matches(route, address, device, outputs)) continue;
            if (found != null) return new Scan(null, "Ruta ambigua", true);
            found = device;
        }
        String reason = found != null ? "Identificada" : count == 0 ? "Sin salida seleccionable"
                : count == masked ? "Dirección oculta" : "Dirección sin confirmar";
        return new Scan(found, reason + " · candidatas=" + count + " ocultas=" + masked
                + " relojListado=" + listed + " BLE=" + ble, false);
    }

    static boolean needsLookup(AudioDeviceInfo device) {
        return device != null && hidden(device.getAddress());
    }
}
