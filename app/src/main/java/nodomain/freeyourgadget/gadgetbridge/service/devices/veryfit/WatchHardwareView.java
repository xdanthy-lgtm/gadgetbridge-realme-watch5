// SPDX-License-Identifier: AGPL-3.0-or-later
package nodomain.freeyourgadget.gadgetbridge.service.devices.veryfit;

import android.app.AlertDialog;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.view.View;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.TextView;

import java.util.function.BooleanSupplier;

/** Keep the selectable report and the one-time, non-selectable local preview in separate windows. */
final class WatchHardwareView {
    private final Handler ui = new Handler(Looper.getMainLooper());
    private final AlertDialog report;
    private final WatchHardwareLocal local;
    private final BooleanSupplier connected;
    private final Button button;
    private long deadline;
    private AlertDialog preview;

    WatchHardwareView(AlertDialog report, WatchHardwareLocal local, BooleanSupplier connected) {
        this.report = report;
        this.local = local;
        this.connected = connected;
        button = report.getButton(AlertDialog.BUTTON_NEUTRAL);
        button.setEnabled(false);
        button.setOnClickListener(v -> reveal());
    }

    void ready() {
        if (!local.available() || !connected.getAsBoolean()) {
            close();
            return;
        }
        deadline = SystemClock.elapsedRealtime() + 60000;
        button.setEnabled(true);
        check();
    }

    private boolean valid() {
        return report.isShowing() && connected.getAsBoolean() && SystemClock.elapsedRealtime() < deadline;
    }

    private void check() {
        if (!valid()) close();
        else ui.postDelayed(this::check, 500);
    }

    private void reveal() {
        if (!valid()) {
            close();
            return;
        }
        String text = local.take();
        button.setEnabled(false);
        if (text == null) return;
        deadline = SystemClock.elapsedRealtime() + 20000;
        preview = new AlertDialog.Builder(report.getContext())
                .setTitle("Vista privada · 20 s")
                .setMessage(text)
                .setNegativeButton("Ocultar", null)
                .create();
        preview.getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        View root = preview.getWindow().getDecorView();
        root.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS);
        root.setImportantForContentCapture(View.IMPORTANT_FOR_CONTENT_CAPTURE_NO_EXCLUDE_DESCENDANTS);
        preview.setOnDismissListener(d -> close());
        preview.show();
        TextView message = preview.findViewById(android.R.id.message);
        if (message != null) {
            message.setTextIsSelectable(false);
            message.setLongClickable(false);
            message.setSaveEnabled(false);
        }
        ui.postDelayed(this::close, 20000);
    }

    void close() {
        ui.removeCallbacksAndMessages(null);
        local.clear();
        button.setEnabled(false);
        if (preview != null) {
            preview.setMessage("");
            preview.dismiss();
            preview = null;
        }
    }
}
