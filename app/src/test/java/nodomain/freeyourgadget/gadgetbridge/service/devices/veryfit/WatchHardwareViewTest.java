// SPDX-License-Identifier: AGPL-3.0-or-later
package nodomain.freeyourgadget.gadgetbridge.service.devices.veryfit;

import static org.junit.Assert.*;
import static org.robolectric.Shadows.shadowOf;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.Application;
import android.os.Looper;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.TextView;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.shadows.ShadowAlertDialog;

import java.nio.charset.StandardCharsets;
import java.util.concurrent.TimeUnit;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34, application = Application.class)
public class WatchHardwareViewTest {
    private final WatchHardwareLocal local = new WatchHardwareLocal();
    private ActivityController<Activity> activity;
    private AlertDialog report;
    private Button button;
    private WatchHardwareView view;
    private boolean connected = true;

    @Before public void setup() {
        activity = Robolectric.buildActivity(Activity.class).setup();
        report = new AlertDialog.Builder(activity.get())
                .setMessage("valor omitido por privacidad")
                .setNeutralButton("Ver datos locales", null).show();
        view = new WatchHardwareView(report, local, () -> connected);
        report.setOnDismissListener(d -> view.close());
        button = report.getButton(AlertDialog.BUTTON_NEUTRAL);
        local.accept(0x2a24, "TEST Watch (Model 7)".getBytes(StandardCharsets.UTF_8));
        assertFalse(button.isEnabled());
        view.ready();
        assertTrue(button.isEnabled());
    }

    @After public void teardown() {
        view.close();
        report.dismiss();
        activity.pause().stop().destroy();
    }

    private AlertDialog reveal() {
        button.performClick();
        AlertDialog preview = ShadowAlertDialog.getLatestAlertDialog();
        assertNotSame(report, preview);
        assertTrue(preview.isShowing());
        assertFalse(button.isEnabled());
        assertFalse(local.available());
        return preview;
    }

    @Test public void manualViewIsSecureSeparateAndExpires() {
        assertSame(report, ShadowAlertDialog.getLatestAlertDialog());
        AlertDialog preview = reveal();
        TextView label = preview.findViewById(android.R.id.message);
        assertTrue(label.getText().toString().contains("TEST Watch"));
        assertFalse(label.isTextSelectable());
        assertFalse(label.isLongClickable());
        assertFalse(label.isSaveEnabled());
        assertNotEquals(0, preview.getWindow().getAttributes().flags & WindowManager.LayoutParams.FLAG_SECURE);
        shadowOf(Looper.getMainLooper()).idleFor(19, TimeUnit.SECONDS);
        assertTrue(preview.isShowing());
        shadowOf(Looper.getMainLooper()).idleFor(1, TimeUnit.SECONDS);
        assertFalse(preview.isShowing());
        assertEquals("", label.getText().toString());
        assertTrue(report.isShowing());
        TextView safe = report.findViewById(android.R.id.message);
        assertEquals("valor omitido por privacidad", safe.getText().toString());
    }

    @Test public void disconnectClosesPreview() {
        AlertDialog preview = reveal();
        connected = false;
        shadowOf(Looper.getMainLooper()).idleFor(500, TimeUnit.MILLISECONDS);
        assertFalse(preview.isShowing());
    }

    @Test public void dismissingParentHidesPrivateData() {
        AlertDialog preview = reveal();
        report.dismiss();
        shadowOf(Looper.getMainLooper()).idle();
        assertFalse(preview.isShowing());
        assertFalse(local.available());
    }

    @Test public void staleButtonCannotRevealAfterSessionChange() {
        connected = false;
        button.performClick();
        assertSame(report, ShadowAlertDialog.getLatestAlertDialog());
        assertFalse(local.available());
    }

    @Test public void unopenedLabelsExpire() {
        shadowOf(Looper.getMainLooper()).idleFor(60, TimeUnit.SECONDS);
        assertFalse(button.isEnabled());
        assertFalse(local.available());
    }
}
