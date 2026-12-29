// SPDX-License-Identifier: AGPL-3.0-or-later
package nodomain.freeyourgadget.gadgetbridge.service.devices.veryfit;

import android.bluetooth.BluetoothGatt;
import android.bluetooth.BluetoothGattCharacteristic;
import android.bluetooth.BluetoothGattService;
import android.os.SystemClock;

import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;

import nodomain.freeyourgadget.gadgetbridge.service.btle.GattCharacteristic;
import nodomain.freeyourgadget.gadgetbridge.service.btle.GattService;
import nodomain.freeyourgadget.gadgetbridge.service.btle.actions.ReadAction;

/** Scoped to one initialization of one Watch 5. Never initiates a connection or service discovery. */
final class WatchHardwareProbe {
    private enum Field {
        MODEL("Modelo", GattCharacteristic.CHARACTERISTIC_MODEL_NUMBER_STRING),
        VENDOR("Fabricante", GattCharacteristic.CHARACTERISTIC_MANUFACTURER_NAME_STRING),
        HARDWARE("Hardware", GattCharacteristic.CHARACTERISTIC_HARDWARE_REVISION_STRING),
        FIRMWARE("Firmware", GattCharacteristic.CHARACTERISTIC_FIRMWARE_REVISION_STRING),
        SOFTWARE("Software", GattCharacteristic.CHARACTERISTIC_SOFTWARE_REVISION_STRING),
        PNP("PnP del producto", GattCharacteristic.CHARACTERISTIC_PNP_ID);

        final String label;
        final UUID uuid;
        final int id;

        Field(String label, GattCharacteristic type) {
            this.label = label;
            this.uuid = type.uuid;
            this.id = (int) (uuid.getMostSignificantBits() >>> 32);
        }
    }

    private static final class Pending {
        final BluetoothGatt gatt;
        final BluetoothGattCharacteristic characteristic;
        final Field field;
        final WatchHardwareLocal local;
        final CountDownLatch done = new CountDownLatch(1);
        String result;
        boolean failed;

        Pending(BluetoothGatt gatt, BluetoothGattCharacteristic c, Field field, WatchHardwareLocal local) {
            this.gatt = gatt;
            this.characteristic = c;
            this.field = field;
            this.local = local;
        }
    }

    final WatchHardwareInfo info = new WatchHardwareInfo();
    private volatile boolean closed;
    private volatile boolean timedOut;
    private Pending pending;

    synchronized void close() {
        closed = true;
        if (pending != null) pending.done.countDown();
        pending = null;
    }

    synchronized boolean receive(BluetoothGatt gatt, BluetoothGattCharacteristic c,
                                 byte[] data, int status) {
        Pending p = pending;
        if (closed || p == null || p.gatt != gatt || p.characteristic != c || p.result != null) return false;
        p.failed = status != BluetoothGatt.GATT_SUCCESS;
        p.result = p.failed ? "lectura rechazada (" + status + ")" : WatchHardwareInfo.decode(p.field.id, data);
        if (!p.failed && p.local != null) p.local.accept(p.field.id, data);
        p.done.countDown();
        return true;
    }

    // Run only on the existing BtLEQueue worker, never on the UI or Bluetooth callback thread.
    // The regular queue waits indefinitely for a ReadAction. Use a bounded wait confined to
    // this single predicate, with no global abort, no retry and no extra transactions.
    String read(BluetoothGatt gatt, BooleanSupplier allowed, long deadline) {
        return read(gatt, allowed, deadline, null);
    }

    String read(BluetoothGatt gatt, BooleanSupplier allowed, long deadline, WatchHardwareLocal local) {
        StringBuilder text = new StringBuilder("BLE · Device Information (180A)");
        try {
            if (closed || timedOut || !allowed.getAsBoolean()) return text + "\nLectura no disponible.";
            BluetoothGattService dis = null;
            for (BluetoothGattService service : gatt.getServices()) {
                if (!GattService.SERVICE_DEVICE_INFORMATION.uuid.equals(service.getUuid())) continue;
                if (dis != null) return text + "\nServicio duplicado. Lectura omitida.";
                dis = service;
            }
            if (dis == null) return text + "\nServicio ausente en el inventario BLE.";
            List<BluetoothGattCharacteristic> characteristics = dis.getCharacteristics();
            for (Field field : Field.values()) {
                if (closed || !allowed.getAsBoolean()) return text + "\nLectura interrumpida.";
                if (SystemClock.elapsedRealtime() >= deadline) return text + "\nTiempo agotado.";
                text.append(String.format(Locale.ROOT, "\n%s (%04X) · ", field.label, field.id));
                BluetoothGattCharacteristic found = null;
                int count = 0;
                for (BluetoothGattCharacteristic c : characteristics) {
                    if (field.uuid.equals(c.getUuid())) {
                        found = c;
                        count++;
                    }
                }
                if (found == null || count != 1 || found.getService() != dis) {
                    text.append(count == 0 ? "ausente" : "referencia ambigua");
                    continue;
                }
                if ((found.getProperties() & BluetoothGattCharacteristic.PROPERTY_READ) == 0) {
                    text.append("sin propiedad de lectura");
                    continue;
                }
                Pending request = new Pending(gatt, found, field, local);
                synchronized (this) {
                    if (closed || timedOut || pending != null || !allowed.getAsBoolean()) return text + "cancelada";
                    pending = request;
                }
                try {
                    if (!new ReadAction(found).run(gatt)) return text + "no iniciada";
                    long wait = Math.min(2000, deadline - SystemClock.elapsedRealtime());
                    if (wait <= 0 || !request.done.await(wait, TimeUnit.MILLISECONDS)) {
                        timedOut = true; // Don't risk assigning a late response to another scan.
                        return text + "sin respuesta. Sin reintentos.";
                    }
                    if (closed || request.result == null) return text + "desconectado";
                    text.append(request.result);
                    if (request.failed) break;
                } finally {
                    synchronized (this) {
                        if (pending == request) pending = null;
                    }
                }
            }
        } catch (InterruptedException e) {
            timedOut = true;
            Thread.currentThread().interrupt();
            text.append("\nLectura interrumpida.");
        } catch (RuntimeException e) {
            text.append("\nNo se pudo continuar. Se conservan los datos parciales.");
        }
        return text.toString();
    }
}
