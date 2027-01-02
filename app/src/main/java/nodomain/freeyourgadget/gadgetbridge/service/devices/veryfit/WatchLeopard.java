// SPDX-License-Identifier: AGPL-3.0-or-later
package nodomain.freeyourgadget.gadgetbridge.service.devices.veryfit;

import android.bluetooth.BluetoothGatt;
import android.bluetooth.BluetoothGattCharacteristic;
import android.bluetooth.BluetoothGattDescriptor;
import android.bluetooth.BluetoothGattService;
import android.content.BroadcastReceiver;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;

import java.util.UUID;
import java.util.function.BooleanSupplier;

import nodomain.freeyourgadget.gadgetbridge.GBApplication;
import nodomain.freeyourgadget.gadgetbridge.devices.veryfit.VeryFitConstants;
import nodomain.freeyourgadget.gadgetbridge.impl.GBDevice;
import nodomain.freeyourgadget.gadgetbridge.model.DeviceType;

/** One ordered, DUMP-protected request. Inspect Android's existing inventory only. */
final class WatchLeopard {
    static final String ACTION = "watchlab.leopard.V1";
    private static final UUID SERVICE = UUID.fromString("e49a25f8-f69a-11e8-8eb2-f2801f1b9fd1");
    private static final UUID RX = UUID.fromString("e49a25e0-f69a-11e8-8eb2-f2801f1b9fd1");
    private static final UUID TX = UUID.fromString("e49a28e1-f69a-11e8-8eb2-f2801f1b9fd1");
    private static final UUID CCC = UUID.fromString("00002902-0000-1000-8000-00805f9b34fb");
    private static final String UNAVAILABLE = "UNAVAILABLE";
    private static final int TIMEOUT_MS = 3500;
    private static volatile WatchLeopard active;

    private final Handler ui = new Handler(Looper.getMainLooper());
    private final Runnable timeout = () -> finish(UNAVAILABLE);
    private final long deadline = SystemClock.elapsedRealtime() + TIMEOUT_MS;
    private final VeryFitSupport host;
    private final WatchHardwareProbe probe;
    private final BroadcastReceiver.PendingResult reply;
    private final String prefix;

    private WatchLeopard(VeryFitSupport host, WatchHardwareProbe probe,
                         BroadcastReceiver.PendingResult reply, String prefix) {
        this.host = host;
        this.probe = probe;
        this.reply = reply;
        this.prefix = prefix;
    }

    private static boolean unique() {
        int count = 0;
        for (GBDevice device : GBApplication.app().getDeviceManager().getDevices()) {
            if (device.getType() == DeviceType.REALME_WATCH_5 && device.isInitialized()) count++;
        }
        return count == 1;
    }

    static boolean validToken(String token) {
        return token != null && token.length() == 32 && token.matches("[0-9a-f]{32}");
    }

    static void start(BroadcastReceiver receiver, String token) {
        if (!validToken(token)) return;
        final String prefix = "L5_" + token + "_";
        receiver.setResultData(prefix + UNAVAILABLE);
        if (active != null) {
            receiver.setResultData(prefix + "BUSY");
            return;
        }
        try {
            VeryFitSupport host = WatchTrial.currentSupport();
            WatchHardwareProbe probe = host == null ? null : host.hardwareProbe();
            if (probe == null || !unique() || !host.isConnected() || probe.info.leopardIdentity() == null) return;
            if (!host.canReadHardware(probe)) {
                receiver.setResultData(prefix + "BUSY");
                return;
            }
            active = new WatchLeopard(host, probe, receiver.goAsync(), prefix);
            active.queue();
        } catch (RuntimeException ignored) {
            if (active != null) active.finish(UNAVAILABLE);
        }
    }

    private boolean current() {
        return active == this && SystemClock.elapsedRealtime() < deadline && host.canReadHardware(probe);
    }

    private void queue() {
        ui.postDelayed(timeout, TIMEOUT_MS);
        host.createTransactionBuilder("Watch 5 cache")
                .run(gatt -> {
                    String status = inspect(gatt, probe.info, this::current);
                    ui.post(() -> finish(status));
                    return true;
                }).queue();
    }

    // Only the main looper finishes requests. Late callbacks cannot finish a later request.
    private void finish(String status) {
        if (active != this) return;
        ui.removeCallbacks(timeout);
        try {
            if (current() && unique()) reply.setResultData(prefix + status);
        } catch (RuntimeException ignored) {
            // Retain the initial UNAVAILABLE response.
        } finally {
            active = null;
            reply.finish();
        }
    }

    static String inspect(BluetoothGatt gatt, WatchHardwareInfo info, BooleanSupplier current) {
        try {
            if (!current.getAsBoolean()) return UNAVAILABLE;
            String identity = info.leopardIdentity();
            if (identity == null) return UNAVAILABLE;
            String ota = profile(gatt);
            if (ota == null || !current.getAsBoolean() || !identity.equals(info.leopardIdentity())) return UNAVAILABLE;
            return "OK_" + identity + "_" + ota;
        } catch (RuntimeException ignored) {
            return UNAVAILABLE;
        }
    }

    // Actions SDK 26f51e5, bt_watch/src/ota/ota_app_background.c. Compare metadata,
    // never subscribe to TX or read/write a characteristic or descriptor.
    private static String profile(BluetoothGatt gatt) {
        BluetoothGattService ota = null;
        int veryFit = 0;
        int count = 0;
        for (BluetoothGattService s : gatt.getServices()) {
            UUID id = s.getUuid();
            if (id == null) return null;
            if (VeryFitConstants.UUID_SERVICE.equals(id)) veryFit++;
            if (SERVICE.equals(id)) {
                ota = s;
                count++;
            }
        }
        if (veryFit != 1) return null;
        if (count > 1) return "AMBIGUOUS";
        if (ota == null) return "ABSENT";
        BluetoothGattCharacteristic rx = null, tx = null;
        for (BluetoothGattCharacteristic c : ota.getCharacteristics()) {
            if (RX.equals(c.getUuid())) {
                if (rx != null) return "AMBIGUOUS";
                rx = c;
            }
            if (TX.equals(c.getUuid())) {
                if (tx != null) return "AMBIGUOUS";
                tx = c;
            }
        }
        if (rx == null || tx == null || ota.getType() != BluetoothGattService.SERVICE_TYPE_PRIMARY
                || rx.getService() != ota || tx.getService() != ota
                || rx.getProperties() != (BluetoothGattCharacteristic.PROPERTY_WRITE
                | BluetoothGattCharacteristic.PROPERTY_WRITE_NO_RESPONSE)
                || tx.getProperties() != BluetoothGattCharacteristic.PROPERTY_NOTIFY) return "PARTIAL";
        int ccc = 0;
        for (BluetoothGattDescriptor d : tx.getDescriptors()) {
            if (CCC.equals(d.getUuid()) && d.getCharacteristic() == tx) ccc++;
        }
        return ccc == 1 ? "MATCH" : ccc > 1 ? "AMBIGUOUS" : "PARTIAL";
    }
}
