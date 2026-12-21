// SPDX-License-Identifier: AGPL-3.0-or-later
package nodomain.freeyourgadget.gadgetbridge.service.devices.veryfit;

import static org.junit.Assert.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.robolectric.Shadows.shadowOf;

import android.app.AlertDialog;
import android.app.Application;
import android.app.Notification;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.os.Looper;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.ArgumentCaptor;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowAlertDialog;
import org.robolectric.shadows.ShadowLooper;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.concurrent.TimeUnit;

import nodomain.freeyourgadget.gadgetbridge.deviceevents.GBDeviceEventNotificationControl;
import nodomain.freeyourgadget.gadgetbridge.devices.veryfit.VeryFitPacker;
import nodomain.freeyourgadget.gadgetbridge.impl.GBDevice;
import nodomain.freeyourgadget.gadgetbridge.model.NotificationSpec;
import nodomain.freeyourgadget.gadgetbridge.util.preferences.DevicePrefs;

/** Real Android notification and preferences under Robolectric. The Bluetooth boundary is a mock. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34, application = Application.class)
public class WatchLandscapeTest {
    private static final String ORIGINAL = "cw7.iwf";
    private static final String COPY = "static_10.iwf";
    private static final int FREE = 9_000_000;
    private static final byte[] FIND = {0, 0x0f};
    private Context context;
    private VeryFitSupport support;
    private WatchTrial trial;
    private ShadowLooper main;

    @Before public void connect() {
        main = shadowOf(Looper.getMainLooper());
        context = RuntimeEnvironment.getApplication();
        support = mock(VeryFitSupport.class);
        GBDevice device = mock(GBDevice.class);
        when(device.getAddress()).thenReturn("synthetic");
        when(device.isInitialized()).thenReturn(true);
        when(support.getDevice()).thenReturn(device);
        when(support.getContext()).thenReturn(context);
        when(support.trialReady()).thenReturn(true);
        when(support.watch5()).thenReturn(true);
        when(support.trialRoom(anyInt())).thenReturn(true);
        when(support.findPhoneEnabled()).thenReturn(true);
        trial = new WatchTrial(support);
        trial.connected();
    }

    @After public void disconnect() {
        trial.reset();
    }

    private static byte[] inventory(String active, int extraBytes) {
        int count = extraBytes == 0 ? 9 : 10;
        ByteBuffer b = ByteBuffer.allocate(63 + 40 * count).order(ByteOrder.LITTLE_ENDIAN);
        b.putShort(1, (short) 10);
        b.position(5);
        b.put(active.getBytes(StandardCharsets.US_ASCII));
        b.putInt(46, FREE - extraBytes).put(62, (byte) count);
        for (int i = 0; i < count; i++) {
            String file = i == 9 ? COPY : "cw" + (i + 1) + ".iwf";
            b.position(73 + 40 * i);
            b.put(file.getBytes(StandardCharsets.US_ASCII));
        }
        return b.array();
    }

    private void list(String active, int extraBytes) {
        trial.list(inventory(active, extraBytes));
        main.idle();
    }

    private void upload() throws Exception {
        main.idle();
        list(ORIGINAL, 0);
        verify(support).trialSelect();
        trial.result(new byte[]{0, 1});
        list(ORIGINAL, 0);
        byte[] expected;
        try (var stream = context.getAssets().open("watch5/demo.iwf")) {
            expected = stream.readAllBytes();
        }
        verify(support).trialSend(eq(VeryFitPacker.pack(expected)), eq(expected.length));
        assertEquals("started", WatchExtras.prefs(context).getString(trial.key, null));
    }

    private void display() throws Exception {
        upload();
        trial.sent(true);
        list(COPY, trial.bytes);
        assertTrue(trial.viewing());
    }

    private void restart() {
        trial.reset();
        trial = new WatchTrial(support);
        trial.connected();
        main.idleFor(6, TimeUnit.SECONDS);
    }

    private static Button button(View view, String name) {
        if (view instanceof Button button && name.contentEquals(button.getText())) return button;
        if (view instanceof ViewGroup group) {
            for (int i = 0; i < group.getChildCount(); ++i) {
                Button child = button(group.getChildAt(i), name);
                if (child != null) return child;
            }
        }
        return null;
    }

    @Test public void fourControlsAndNoTransferBeforeConfirmation() {
        try (var activity = Robolectric.buildActivity(WatchExtras.class).setup()) {
            View root = activity.get().getWindow().getDecorView();
            assertNotNull(button(root, "Restaurar carátula original"));
            assertNotNull(button(root, "Limpiar exclusivamente la carátula temporal de prueba"));
            button(root, "Probar imagen a pantalla completa").performClick();
            AlertDialog prompt = ShadowAlertDialog.getLatestAlertDialog();
            prompt.getButton(AlertDialog.BUTTON_NEGATIVE).performClick();
            main.idle();
            button(root, "Probar notificación multimedia con opción Ampliar").performClick();
            prompt = ShadowAlertDialog.getLatestAlertDialog();
            prompt.getButton(AlertDialog.BUTTON_NEGATIVE).performClick();
            main.idle();
            verify(support, never()).queryWatchfaces();
            verify(support, never()).trialSend(any(), anyInt());
            assertFalse(trial.handleFind(FIND));
            assertNull(shadowOf(context.getSystemService(NotificationManager.class)).getNotification(58409));
        }
    }

    @Test public void waitsForThumbnailAndIgnoresLatePacketsDuringDisplay() throws Exception {
        WatchDemo.landscape(context, true);
        when(support.trialReady()).thenReturn(false);
        assertTrue(trial.handleFind(FIND));
        main.idleFor(1, TimeUnit.SECONDS);
        verify(support, never()).queryWatchfaces();
        when(support.trialReady()).thenReturn(true);
        main.idleFor(500, TimeUnit.MILLISECONDS);
        display();
        trial.result(new byte[]{1, 2});
        list(ORIGINAL, 0);
        main.idleFor(20, TimeUnit.SECONDS);
        list(COPY, trial.bytes);
        verify(support, times(2)).trialSelect();
    }

    @Test public void disconnectInvalidatesPendingLocalAction() throws Exception {
        WatchDemo.landscape(context, true);
        Notification n = shadowOf(context.getSystemService(NotificationManager.class)).getNotification(58409);
        restart();
        assertFalse(trial.handleFind(FIND));
        n.actions[0].actionIntent.send();
        main.idle();
        verify(support, never()).queryWatchfaces();
        verify(support, never()).evaluateGBDeviceEvent(any());
    }

    @Test public void notificationExpandsOnlyDemoAndVerifiesRestoration() throws Exception {
        WatchExtras.prefs(context).edit().putInt("seconds7", 5).putBoolean("crop7", true).commit();
        WatchDemo.landscape(context, false);
        Notification n = shadowOf(context.getSystemService(NotificationManager.class)).getNotification(58409);
        assertNotNull(n);
        assertEquals(9, WatchDemo.number(context, context.getPackageName(), n));
        assertEquals(0, WatchDemo.number(context, "com.whatsapp", n));
        assertTrue(WatchMedia.has(n));
        assertEquals(1, n.actions.length);
        assertEquals("Ampliar", n.actions[0].title.toString());
        assertNull(n.actions[0].getRemoteInputs());
        assertNull(n.contentIntent);
        PendingIntent pi = n.actions[0].actionIntent;
        assertTrue(pi.isImmutable());
        Intent action = shadowOf(pi).getSavedIntent();
        assertEquals(WatchDemo.LandscapeAction.class.getName(), action.getComponent().getClassName());
        assertFalse(context.getPackageManager().getReceiverInfo(action.getComponent(), 0).exported);
        assertFalse(trial.handleFind(FIND));
        verify(support, never()).queryWatchfaces();
        pi.send();
        main.idle();
        assertTrue(trial.busy());
        display();
        main.idleFor(19999, TimeUnit.MILLISECONDS);
        assertTrue(trial.viewing());
        main.idleFor(1, TimeUnit.MILLISECONDS);
        list(COPY, trial.bytes);
        verify(support, times(2)).trialSelect();
        verify(support, never()).trialDelete();
        trial.result(new byte[]{0, 1});
        list(ORIGINAL, trial.bytes);
        verify(support).trialDelete();
        trial.result(new byte[]{0, 2});
        list(ORIGINAL, 0);
        assertFalse(trial.busy());
        assertFalse(WatchExtras.prefs(context).contains(trial.key));
        new WatchDemo.LandscapeAction().onReceive(context, action);
        main.idle();
        assertFalse(trial.busy());
        verify(support, never()).evaluateGBDeviceEvent(any());
    }

    @Test public void optInFindIsSingleUseAndExpires() {
        WatchLandscape gate = new WatchLandscape();
        assertEquals(WatchLandscape.Find.NORMAL, gate.find(FIND, 10));
        String token = gate.arm(10, true);
        assertFalse(gate.take(null, 11));
        assertFalse(gate.take("wrong", 11));
        assertEquals(WatchLandscape.Find.NORMAL, gate.find(new byte[]{0}, 11));
        assertEquals(WatchLandscape.Find.NORMAL, gate.find(new byte[]{0, 1}, 11));
        assertEquals(WatchLandscape.Find.EXPAND, gate.find(FIND, 12));
        assertFalse(gate.take(token, 13));
        assertEquals(WatchLandscape.Find.STOP, gate.find(new byte[]{1, 15}, 14));
        assertEquals(WatchLandscape.Find.NORMAL, gate.find(FIND, 15));
        token = gate.arm(20, true);
        assertEquals(WatchLandscape.Find.NORMAL, gate.find(FIND, 60020));
        assertFalse(gate.take(token, 60020));
        token = gate.arm(70000, true);
        gate.reset();
        assertFalse(gate.take(token, 70001));
        assertEquals(WatchLandscape.Find.NORMAL, gate.find(FIND, 70002));
    }

    @Test public void watchTriggerAndReconnectUseOnlyVerifiedCopy() throws Exception {
        WatchDemo.landscape(context, true);
        assertTrue(trial.handleFind(FIND));
        display();
        restart();
        list(COPY, trial.bytes);
        trial.result(new byte[]{0, 1});
        list(ORIGINAL, trial.bytes);
        verify(support).trialDelete();
        verify(support, never()).evaluateGBDeviceEvent(any());
    }

    @Test public void closingTheNotificationDisarmsBothPaths() throws Exception {
        WatchDemo.landscape(context, true);
        Notification n = shadowOf(context.getSystemService(NotificationManager.class)).getNotification(58409);
        n.deleteIntent.send();
        main.idle();
        n.actions[0].actionIntent.send();
        main.idle();
        assertFalse(trial.handleFind(FIND));
        verify(support, never()).queryWatchfaces();
        verify(support, never()).evaluateGBDeviceEvent(any());
    }

    @Test public void noReceiptNeverAllowsDeletionEvenIfOldRecordExists() throws Exception {
        WatchExtras.prefs(context).edit().putString(trial.key+"Record", "old").commit();
        WatchTrial.start(false);
        upload();
        assertFalse(WatchExtras.prefs(context).contains(trial.key+"Record"));
        restart();
        list(COPY, trial.bytes);
        trial.result(new byte[]{0, 1});
        list(ORIGINAL, trial.bytes);
        verify(support, never()).trialDelete();
        assertTrue(WatchExtras.prefs(context).contains(trial.key));
    }

    @Test public void manualRestoreAndCleanupAreSeparate() throws Exception {
        WatchTrial.start(false);
        display();
        WatchTrial.restore();
        main.idle();
        list(COPY, trial.bytes);
        trial.result(new byte[]{0, 1});
        list(ORIGINAL, trial.bytes);
        verify(support, never()).trialDelete();
        WatchTrial.clean();
        main.idle();
        list(COPY, trial.bytes);
        verify(support, never()).trialDelete();
        WatchTrial.clean();
        main.idle();
        byte[] changed = inventory(ORIGINAL, trial.bytes);
        changed[63 + 9 * 40] = 42;
        trial.list(changed);
        main.idle();
        verify(support, never()).trialDelete();
        WatchTrial.clean();
        main.idle();
        list(ORIGINAL, trial.bytes);
        verify(support).trialDelete();
        verify(support, times(2)).trialSelect();
        trial.result(new byte[]{0, 2});
        byte[] wrongFree = inventory(ORIGINAL, 0);
        wrongFree[46]++;
        trial.list(wrongFree);
        main.idle();
        assertTrue(WatchExtras.prefs(context).contains(trial.key));
    }

    @Test public void neverOverwriteAnExistingOrUnidentifiedFace() {
        WatchTrial.start(false);
        main.idle();
        list(COPY, 5000);
        WatchTrial.clean();
        main.idle();
        list(ORIGINAL, 5000);
        verify(support, never()).trialSend(any(), anyInt());
        verify(support, never()).trialSelect();
        verify(support, never()).trialDelete();
    }

    private static byte[] pick(int id, int slot) {
        return ByteBuffer.allocate(7).order(ByteOrder.LITTLE_ENDIAN).putInt(2, id).put(6, (byte) slot).array();
    }

    @Test public void noLocalOrUnknownPickCanDispatchAReply() {
        DevicePrefs prefs = mock(DevicePrefs.class);
        when(support.getDevicePrefs()).thenReturn(prefs);
        when(prefs.getString("canned_reply_1", null)).thenReturn("OK");
        when(prefs.getString("canned_reply_2", null)).thenReturn("Ampliar");
        when(prefs.getString("canned_reply_3", null)).thenReturn(" Ver IMAGEN ");
        when(prefs.getString("canned_reply_11", null)).thenReturn("hidden");
        assertEquals(3, VeryFitCannedReplies.fromPrefs(prefs).size());
        VeryFitCannedReplies replies = new VeryFitCannedReplies(support);
        NotificationSpec chat = new NotificationSpec(77);
        chat.setSourceAppId("com.whatsapp");
        ArrayList<NotificationSpec.Action> actions = new ArrayList<>();
        actions.add(new NotificationSpec.Action(NotificationSpec.Action.TYPE_CUSTOM_REPLY, 99L, "Reply"));
        chat.setAttachedActions(actions);
        replies.remember(chat);
        NotificationSpec synthetic = new NotificationSpec(78);
        synthetic.setChannelId(WatchLandscape.CHANNEL);
        synthetic.setAttachedActions(actions);
        replies.remember(synthetic);
        for (int id : new int[]{WatchLandscape.wireId(77), 78, 79, 0}) {
            for (int slot = 0; slot <= 11; slot++) replies.onPick(pick(id, slot));
        }
        replies.onPick(pick(77, 2));
        replies.onPick(pick(77, 3));
        replies.onPick(pick(77, 11));
        replies.reset();
        replies.onPick(pick(77, 1));
        verify(support, never()).evaluateGBDeviceEvent(any());
        // Positive control: a conventional pick can still reach the mock, never a real app.
        replies.remember(chat);
        replies.onPick(pick(77, 0));
        replies.onPick(pick(77, 1));
        ArgumentCaptor<GBDeviceEventNotificationControl> event = ArgumentCaptor.forClass(GBDeviceEventNotificationControl.class);
        verify(support).evaluateGBDeviceEvent(event.capture());
        assertEquals("OK", event.getValue().reply);
        assertEquals(99L, event.getValue().handle);
    }
}
