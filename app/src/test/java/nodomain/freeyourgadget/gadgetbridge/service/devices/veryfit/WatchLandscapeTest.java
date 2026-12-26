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
        WatchPhotoHistory.clearActive();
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

    @Test public void exactSyntheticPickRunsEncoderAndNeverDispatchesAnAndroidReply() {
        repeatPhoto(false);
    }

    @Test public void replacementNoticeReopensSameImageOnlyAfterVerifiedCleanup() {
        WatchExtras.prefs(context).edit().putBoolean(WatchExpand.REPOST, true).commit();
        repeatPhoto(true);
    }

    private void repeatPhoto(boolean repost) {
        DevicePrefs prefs = mock(DevicePrefs.class);
        when(support.getDevicePrefs()).thenReturn(prefs);
        when(prefs.getPreferences()).thenReturn(context.getSharedPreferences("test81", 0));
        when(support.writeExpandReplies(anyList())).thenReturn(true);
        WatchExpand local = new WatchExpand(support, trial, Runnable::run);
        when(support.interceptExpand(anyInt(), anyInt(), any(), anyInt())).thenAnswer(inv ->
                local.intercept(inv.getArgument(0), inv.getArgument(1), inv.getArgument(2)));
        assertTrue(local.sync(java.util.List.of(), true));
        VeryFitCannedReplies replies = new VeryFitCannedReplies(support);
        android.graphics.Bitmap bitmap = android.graphics.Bitmap.createBitmap(156, 180,
                android.graphics.Bitmap.Config.ARGB_8888);
        NotificationSpec fixture = new NotificationSpec(91);
        int icon = WatchSlots.id(17);
        when(support.canRepostIcon(icon)).thenReturn(true);
        int wire = local.register(fixture, bitmap, true, WatchMedia.demoGroup(context).photos().get(1).key, icon);
        assertTrue(wire < 0);
        replies.onPick(pick(wire, 2));
        main.idle();
        verify(support, never()).queryWatchfaces();
        replies.onPick(pick(wire, 1));
        main.idle();
        verify(support).queryWatchfaces();
        replies.onPick(pick(wire, 1)); // immediate protocol echo
        verify(support).sendReplyOutcome(eq(true), any());
        list(ORIGINAL, 0);
        trial.result(new byte[]{0, 1});
        list(ORIGINAL, 0);
        verify(support).trialSend(any(), anyInt());
        assertTrue(trial.bytes > 100);
        assertFalse(local.intercept(91, 2, pick(91, 2)));
        assertTrue(local.intercept(wire, 1, pick(wire, 1)));
        verify(support, never()).evaluateGBDeviceEvent(any());
        verify(support).sendReplyOutcome(eq(true), any());
        // A busy channel does not consume the photo. Reopen it after the verified restore.
        trial.sent(true);
        list(COPY, trial.bytes);
        main.idleFor(15, TimeUnit.SECONDS);
        list(COPY, trial.bytes);
        trial.result(new byte[]{0, 1});
        list(ORIGINAL, trial.bytes);
        trial.result(new byte[]{0, 2});
        list(ORIGINAL, 0);
        assertFalse(trial.busy());
        verify(support, never()).repostPhoto(anyInt(),anyInt(),anyInt());
        main.idleFor(2, TimeUnit.SECONDS);
        int selected = wire;
        if (repost) {
            ArgumentCaptor<Integer> next = ArgumentCaptor.forClass(Integer.class);
            verify(support).repostPhoto(eq(icon), next.capture(), eq(2));
            selected = next.getValue();
            assertTrue(selected < 0 && selected != wire);
            assertTrue(local.summary().startsWith("1 de 30"));
        } else verify(support, never()).repostPhoto(anyInt(),anyInt(),anyInt());
        verify(support).trialSend(any(), anyInt());
        replies.onPick(pick(selected, 1));
        main.idle();
        list(ORIGINAL, 0);
        trial.result(new byte[]{0, 1});
        list(ORIGINAL, 0);
        verify(support, times(2)).trialSend(any(), anyInt());
        verify(support, never()).evaluateGBDeviceEvent(any());
    }

    @Test public void quickPhotoRestoresAfterFifteenSecondsAndOnlyConfirmsAfterCleanup() throws Exception {
        WatchExtras.prefs(context).edit().putInt("seconds7", 30).commit();
        java.util.concurrent.atomic.AtomicBoolean done = new java.util.concurrent.atomic.AtomicBoolean();
        try (var input = context.getAssets().open("watch5/demo.iwf")) {
            trial.expand(new PhotoFace(input.readAllBytes()), () -> true, () -> done.set(true));
        }
        display();
        main.idleFor(14999, TimeUnit.MILLISECONDS);
        assertTrue(trial.viewing());
        main.idleFor(1, TimeUnit.MILLISECONDS);
        list(COPY, trial.bytes);
        verify(support, times(2)).trialSelect();
        verify(support, never()).trialDelete();
        trial.result(new byte[]{0, 1});
        list(ORIGINAL, trial.bytes);
        verify(support).trialDelete();
        assertFalse(done.get());
        trial.result(new byte[]{0, 2});
        list(ORIGINAL, 0);
        assertTrue(done.get());
        assertFalse(WatchExtras.prefs(context).contains(trial.key));
        verify(support, never()).evaluateGBDeviceEvent(any());
    }

    @Test public void revokingPhotoWhileCheckingInventoryPreventsUpload() throws Exception {
        java.util.concurrent.atomic.AtomicBoolean allowed = new java.util.concurrent.atomic.AtomicBoolean(true);
        try (var input = context.getAssets().open("watch5/demo.iwf")) {
            trial.expand(new PhotoFace(input.readAllBytes()), allowed::get, () -> fail("Unexpected success"));
        }
        list(ORIGINAL, 0);
        allowed.set(false);
        trial.result(new byte[]{0, 1});
        list(ORIGINAL, 0);
        verify(support, never()).trialSend(any(), anyInt());
        verify(support, never()).trialDelete();
        assertFalse(trial.busy());
    }

    @Test public void counterRollbackCannotReplaceAnExistingPhoto() {
        DevicePrefs prefs = mock(DevicePrefs.class);
        when(support.getDevicePrefs()).thenReturn(prefs);
        var state = context.getSharedPreferences("rollback", 0);
        when(prefs.getPreferences()).thenReturn(state);
        when(support.writeExpandReplies(anyList())).thenReturn(true);
        WatchExpand local = new WatchExpand(support, trial, Runnable::run);
        assertTrue(local.sync(java.util.List.of(), true));
        var first = android.graphics.Bitmap.createBitmap(1, 1, android.graphics.Bitmap.Config.ARGB_8888);
        var other = android.graphics.Bitmap.createBitmap(2, 2, android.graphics.Bitmap.Config.ARGB_8888);
        int wire = local.register(new NotificationSpec(61), first, true, null, WatchSlots.id(15));
        assertTrue(wire < 0);
        state.edit().putInt("watch5_expand_counter", 0).commit();
        assertEquals(0, local.register(new NotificationSpec(62), other, true, null, WatchSlots.id(16)));
        var history = WatchPhotoHistory.forDevice("synthetic", 1);
        assertEquals(1, history.size());
        assertSame(first, history.lookup(wire, 1).image().bitmap());
        assertEquals(WatchSlots.id(15), history.lookup(wire, 1).image().icon());
    }

    @Test public void pinnedSlotNeverDispatchesEvenForLiveChatOrAfterChangingPreferences() {
        DevicePrefs prefs = mock(DevicePrefs.class);
        when(support.getDevicePrefs()).thenReturn(prefs);
        when(prefs.getPreferences()).thenReturn(context.getSharedPreferences("watch81", 0));
        when(prefs.getString("canned_reply_1", null)).thenReturn("OK");
        when(support.writeExpandReplies(anyList())).thenReturn(true);
        WatchExpand local = new WatchExpand(support, trial);
        when(support.interceptExpand(anyInt(), anyInt(), any(), anyInt())).thenAnswer(inv ->
                local.intercept(inv.getArgument(0), inv.getArgument(1), inv.getArgument(2)));
        assertTrue(local.sync(java.util.List.of("OK"), true));
        verify(support).writeExpandReplies(java.util.List.of("OK", "Ampliar"));
        VeryFitCannedReplies replies = new VeryFitCannedReplies(support);
        NotificationSpec chat = new NotificationSpec(77);
        chat.setSourceAppId("com.whatsapp");
        ArrayList<NotificationSpec.Action> actions = new ArrayList<>();
        actions.add(new NotificationSpec.Action(NotificationSpec.Action.TYPE_CUSTOM_REPLY, 99L, "Reply"));
        chat.setAttachedActions(actions);
        replies.remember(chat);
        replies.onPick(pick(77, 2));
        replies.onPick(pick(0, 2));
        replies.onPick(pick(-50, 2));
        local.disable();
        when(prefs.getString("canned_reply_2", null)).thenReturn("Changed");
        replies.onPick(pick(77, 2));
        replies.onPick(pick(77, 1));
        local.reset();
        replies.onPick(pick(77, 2));
        verify(support, never()).evaluateGBDeviceEvent(any());
        verify(support, never()).trialSend(any(), anyInt());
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

    private void seven(String active, int extra) {
        String[] labels = {"cw1","cw2","cw4","cw5","cw6","cw7","cw9","static_8"};
        byte[] p = inventory(active, extra);
        int n = extra == 0 ? 7 : 8;
        p[62] = (byte)n;
        for(int i=0;i<n;i++){
            int off=73+i*40;
            java.util.Arrays.fill(p,off,off+30,(byte)0);
            byte[] name=(labels[i]+".iwf").getBytes(StandardCharsets.US_ASCII);
            System.arraycopy(name,0,p,off,name.length);
        }
        trial.list(java.util.Arrays.copyOf(p,63+40*n));
        main.idle();
    }

    @Test public void sevenFacesSurviveReconnectAndCleanup() throws Exception {
        WatchTrial.start(false);
        main.idle();
        seven("cw2.iwf",0);
        trial.result(new byte[]{0,1});
        seven("cw2.iwf",0);
        assertEquals("static_8.iwf",trial.copyName());
        int size=trial.bytes;
        assertTrue(size>0);
        trial.sent(true);
        seven("static_8.iwf",size);
        assertTrue(trial.viewing());
        restart();
        seven("static_8.iwf",size);
        trial.result(new byte[]{0,1});
        seven("cw2.iwf",size);
        verify(support).trialDelete();
        trial.result(new byte[]{0,2});
        seven("cw2.iwf",0);
        assertFalse(WatchExtras.prefs(context).contains(trial.key));
    }

    @Test public void changedBaselineStopsBeforeTransfer() {
        WatchTrial.start(false);
        main.idle();
        seven("cw2.iwf",0);
        trial.result(new byte[]{0,1});
        list("cw2.iwf",0);
        verify(support,never()).trialSend(any(),anyInt());
        verify(support,never()).trialDelete();
    }

    @Test public void occupiedNamesAndForeignChangesAreProtected() {
        var base = java.util.Set.of("cw1.iwf","static_3.iwf");
        String copy=WatchTrialGuard.next(base);
        assertEquals("static_4.iwf",copy);
        var now=new java.util.HashSet<>(base);
        now.add(copy);
        assertFalse(WatchTrialGuard.canRemove(now,3,"cw1.iwf","ack","cw1.iwf",base,"static_3.iwf"));
        assertTrue(WatchTrialGuard.canRemove(now,3,"cw1.iwf","ack","cw1.iwf",base,copy));
        now.remove("static_3.iwf");
        now.add("cw2.iwf");
        assertFalse(WatchTrialGuard.canRemove(now,3,"cw1.iwf","ack","cw1.iwf",base,copy));
    }
}
