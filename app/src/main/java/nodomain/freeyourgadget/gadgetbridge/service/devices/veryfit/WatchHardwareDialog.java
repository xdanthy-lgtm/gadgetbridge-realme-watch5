// SPDX-License-Identifier: AGPL-3.0-or-later
package nodomain.freeyourgadget.gadgetbridge.service.devices.veryfit;

import android.app.AlertDialog;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.view.WindowManager;
import android.widget.TextView;
import android.widget.Toast;

import nodomain.freeyourgadget.gadgetbridge.GBApplication;
import nodomain.freeyourgadget.gadgetbridge.impl.GBDevice;
import nodomain.freeyourgadget.gadgetbridge.model.DeviceType;

/** Local, manually requested, one-shot report. No clipboard, logcat or persistence. */
final class WatchHardwareDialog {
    private final Handler ui = new Handler(Looper.getMainLooper());
    private final VeryFitSupport host;
    private final WatchHardwareProbe probe;
    private final AlertDialog dialog;
    private final String previous;
    private final WatchHardwareLocal local = new WatchHardwareLocal();
    private WatchHardwareView view;
    private volatile boolean cancelled;

    static AlertDialog show(WatchExtras activity) {
        VeryFitSupport host = WatchTrial.currentSupport();
        WatchHardwareProbe probe = host == null ? null : host.hardwareProbe();
        int connected = 0;
        for (GBDevice d : GBApplication.app().getDeviceManager().getDevices()) {
            if (d.getType() == DeviceType.REALME_WATCH_5 && d.isInitialized()) connected++;
        }
        if (connected != 1 || probe == null || !host.isConnected() || !host.getDevice().isInitialized()) {
            Toast.makeText(activity, "Se necesita un único Watch 5 ya conectado. Sin lectura.", Toast.LENGTH_LONG).show();
            return null;
        }
        WatchHardwareDialog request = new WatchHardwareDialog(activity, host, probe);
        request.start();
        return request.dialog;
    }

    private WatchHardwareDialog(WatchExtras activity, VeryFitSupport host, WatchHardwareProbe probe) {
        this.host = host;
        this.probe = probe;
        previous = WatchExtras.prefs(activity).getString("lastFaceInventory", null);
        dialog = new AlertDialog.Builder(activity)
                .setTitle("Hardware · solo lectura")
                .setMessage(probe.info.report("Consultando los campos BLE disponibles…", previous))
                .setNeutralButton("Ver datos locales", null)
                .setNegativeButton("Cerrar", null)
                .create();
        dialog.getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        dialog.setOnDismissListener(d -> {
            cancelled = true;
            view.close();
            ui.removeCallbacksAndMessages(null);
        });
    }

    private void start() {
        dialog.show();
        view = new WatchHardwareView(dialog, local, this::sameSession);
        TextView message = dialog.findViewById(android.R.id.message);
        if (message != null) message.setTextIsSelectable(true);
        if (!host.canReadHardware(probe)) {
            finish("BLE · reloj ocupado. Sin lecturas adicionales.");
            return;
        }
        // queue() does not connect or initialize. The same session must still be active on dispatch.
        final long deadline = SystemClock.elapsedRealtime() + 8000;
        ui.postDelayed(() -> {
            local.clear();
            finish("BLE · tiempo agotado. Sin reintentos.");
        }, 8500);
        try {
            host.createTransactionBuilder("Watch 5 DIS")
                    .run(gatt -> {
                        if (cancelled || !host.canReadHardware(probe)) {
                            ui.post(() -> finish("BLE · lectura cancelada."));
                            return true;
                        }
                        String result = probe.read(gatt, () -> !cancelled && host.canReadHardware(probe), deadline, local);
                        ui.post(() -> finish(result));
                        return true;
                    }).queue();
        } catch (RuntimeException ignored) {
            finish("BLE · lectura no disponible.");
        }
    }

    private boolean sameSession() {
        return host.hardwareProbe() == probe && host.isConnected() && WatchTrial.currentSupport() == host;
    }

    private void finish(String result) {
        if (cancelled || !dialog.isShowing()) return;
        cancelled = true;
        ui.removeCallbacksAndMessages(null);
        if (!sameSession()) {
            view.close();
            dialog.setMessage("La conexión cambió. Se descartó la lectura.");
            return;
        }
        dialog.setMessage(probe.info.report(result, previous));
        view.ready();
    }
}
