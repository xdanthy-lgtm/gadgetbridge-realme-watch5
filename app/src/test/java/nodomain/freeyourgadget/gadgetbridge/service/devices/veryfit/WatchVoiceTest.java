// SPDX-License-Identifier: AGPL-3.0-or-later
package nodomain.freeyourgadget.gadgetbridge.service.devices.veryfit;

import static org.junit.Assert.*;
import static org.mockito.Mockito.*;
import static org.robolectric.Shadows.shadowOf;
import static nodomain.freeyourgadget.gadgetbridge.service.devices.veryfit.VoiceOutput.Gate.Decision.*;
import static nodomain.freeyourgadget.gadgetbridge.service.devices.veryfit.VoiceQueue.Find.*;

import android.app.Application;
import android.app.Notification;
import android.content.Context;
import android.net.Uri;
import android.os.Looper;
import android.os.ParcelUuid;

import androidx.core.app.NotificationCompat;
import androidx.core.app.Person;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.concurrent.atomic.AtomicBoolean;

import nodomain.freeyourgadget.gadgetbridge.impl.GBDevice;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34, application = Application.class)
public class WatchVoiceTest {
    private static final byte[] START = {0, 15};
    private static final byte[] END = {1, 15};
    private final Context context = RuntimeEnvironment.getApplication();
    private final Person sender = new Person.Builder().setName("Tono").build();
    private final Uri uri = Uri.parse("content://synthetic/voice");

    private Notification notification(Person person, Uri data, String mime, boolean more) {
        NotificationCompat.MessagingStyle style = new NotificationCompat.MessagingStyle(
                new Person.Builder().setName("Local").build());
        style.addMessage(new NotificationCompat.MessagingStyle.Message("Audio", 10, person).setData(mime, data));
        if (more) style.addMessage("Después", 20, sender);
        return new NotificationCompat.Builder(context, "test").setSmallIcon(android.R.drawable.ic_dialog_info)
                .setStyle(style).build();
    }

    private VoiceNote note(int n) {
        return new VoiceNote(new VoiceNote.Attachment("key", n, "Tono", uri), new byte[0], n);
    }

    @Test public void routesNeverSubstituteAnotherOutput() {
        String watch = "10:11:22:33:44:55";
        for (VoiceRoute route : VoiceRoute.values()) {
            int wanted = route == VoiceRoute.MEDIA ? android.media.AudioDeviceInfo.TYPE_BLUETOOTH_A2DP
                    : android.media.AudioDeviceInfo.TYPE_BLUETOOTH_SCO;
            assertTrue(route.accepts(36, wanted, watch, watch));
            assertFalse(route.accepts(36, wanted, watch, "10:11:22:33:44:56"));
            assertFalse(route.accepts(36, wanted, watch, null));
            assertFalse(route.accepts(36, android.media.AudioDeviceInfo.TYPE_BUILTIN_EARPIECE, watch, watch));
            assertFalse(route.accepts(36, android.media.AudioDeviceInfo.TYPE_BUILTIN_SPEAKER, watch, watch));
            assertEquals(route != VoiceRoute.MEDIA,route.accepts(35,wanted,watch,watch));
        }
    }

    @Test public void onlyPackagedProbesMayPlay() {
        assertFalse(WatchVoice.PRIVATE_AUDIO);
        for(int n : new int[]{5,15,30,60,7,0,61}) {
            var source = new VoiceNote.Attachment("synthetic", 1, "Tono " + n, Uri.parse("content://synthetic/voice" + n));
            assertEquals(n==5 || n==15 || n==30 || n==60, new VoiceNote(source,new byte[0],n).synthetic());
            assertFalse(note(n).synthetic());
            assertFalse(new VoiceNote(source,new byte[0],n+1).synthetic());
        }
    }

    @Test public void serialAndSourceDoNotMeanA2dpSink() {
        String result = VoiceProfiles.describe(new ParcelUuid[]{
                ParcelUuid.fromString("00001101-0000-1000-8000-00805f9b34fb"),
                ParcelUuid.fromString("0000110a-0000-1000-8000-00805f9b34fb")});
        assertTrue(result.contains("Audio Sink false"));
        assertTrue(result.contains("Audio Source true"));
        assertTrue(result.contains("SPP true"));
    }

    @Test public void associatesOnlyLastIncomingAudioWithExactKeyAndSender() {
        Notification n = notification(sender, uri, "audio/ogg", false);
        assertEquals(note(10).source, VoiceNote.extract("key", n));
        assertNull(VoiceNote.extract(null, n));
        assertNull(VoiceNote.extract("key", notification(sender, uri, "audio/opus", true)));
        assertNull(VoiceNote.extract("key", notification(null, uri, "audio/opus", false)));
        assertNull(VoiceNote.extract("key", notification(sender, uri, "image/jpeg", false)));
        assertNull(VoiceNote.extract("key", notification(sender, Uri.parse("file:///private"), "audio/ogg", false)));
        n.flags |= Notification.FLAG_GROUP_SUMMARY;
        assertNull(VoiceNote.extract("key", n));
        n.flags = 0;
        n.visibility = Notification.VISIBILITY_SECRET;
        assertNull(VoiceNote.extract("key", n));
    }

    @Test public void invitationIsExplicitOnceAndExpires() {
        VoiceQueue q = new VoiceQueue();
        assertEquals(NORMAL, q.find(START, 0));
        q.add(note(5), 0, false);
        assertEquals(NORMAL, q.find(START, 0));
        q.add(note(15), 1, true);
        assertEquals(NORMAL, q.find(new byte[]{0, 14}, 5));
        assertEquals(NORMAL, q.find(new byte[]{0, 15, 0}, 6));
        assertEquals(NORMAL, q.find(START, 60001));
        assertFalse(q.active(60001));
        q.add(note(30), 70000, true);
        assertFalse(q.active(70001));
        assertEquals(PLAY, q.find(START, 70001));
        assertEquals(VoiceQueue.Find.STOP, q.find(END, 70002));
        assertEquals(NORMAL, q.find(END, 70003));
        assertEquals(NORMAL, q.find(START, 70004));
        assertTrue(q.active(70004));
        assertFalse(q.active(250001));
    }

    @Test public void pinnedSelectionAndPositionSurviveNewerNotesAndEviction() {
        VoiceQueue q = new VoiceQueue();
        q.limit(3);
        VoiceNote first = note(5);
        q.add(first, 0, true);
        q.arm(1);
        first.position = 64000;
        for (int n : new int[]{15,30,60}) assertTrue(q.add(note(n), 2, true));
        assertSame(first, q.selected());
        assertFalse(q.invited(3));
        assertEquals(3, q.count());
        assertFalse(q.add(note(15), 4, true));
        q.move(false);
        assertEquals(30, q.selected().seconds);
        q.move(false);
        assertEquals("Tono · 1:00", q.selected().label());
        q.move(true);
        q.move(true);
        assertEquals(64000, q.selected().position);
        q.clear();
        assertNull(q.selected());
        assertFalse(q.active(10));
        assertEquals(NORMAL, q.find(START, 11));
    }

    @Test public void independentRouteChecksAndWarmupBlockBothReportedDrops() {
        for (int ms : new int[]{845, 859}) {
            VoiceOutput.Gate gate = new VoiceOutput.Gate();
            assertEquals(SILENCE, gate.check(0, true, true));
            assertEquals(SILENCE, gate.check(ms - 1, true, true));
            assertEquals(VoiceOutput.Gate.Decision.STOP, gate.check(ms, false, true));
        }
        VoiceOutput.Gate gate = new VoiceOutput.Gate();
        assertEquals(SILENCE, gate.check(0, false, true));
        assertEquals(SILENCE, gate.check(200, true, true));
        assertEquals(SILENCE, gate.check(1699, true, true));
        assertEquals(PCM, gate.check(1700, true, true));
        assertEquals(VoiceOutput.Gate.Decision.STOP, gate.check(1701, true, false));
        assertEquals(VoiceOutput.Gate.Decision.STOP, new VoiceOutput.Gate().check(8000, false, false));
    }

    @Test public void legacyFolderAndUnapprovedProbesCannotPlay() {
        WatchExtras.prefs(context).edit().putBoolean("permanent",true).commit();
        try {
            assertFalse(WatchExtras.control(context,1));
            assertFalse(WatchExtras.armed());
            for (VoiceRoute route : VoiceRoute.values()) {
                AtomicBoolean ended = new AtomicBoolean();
                VoiceOutput probe = new VoiceOutput(context, () -> false, (event,stage,position) -> {
                    assertEquals(VoiceOutput.Stage.ENDED,stage);
                    assertFalse(ended.getAndSet(true));
                }, new byte[5 * VoiceNote.RATE * 2],0,0);
                probe.play("10:11:22:33:44:55",route);
                assertTrue(ended.get());
                probe.stop("stop");
            }
        } finally {
            WatchExtras.prefs(context).edit().remove("permanent").commit();
        }
    }

    @Test public void noOutputWithoutExactDeviceAndStopIsIdempotent() {
        AtomicBoolean ended = new AtomicBoolean();
        VoiceOutput output = new VoiceOutput(context, () -> true, (event, done, position) -> {
            assertEquals(VoiceOutput.Stage.ENDED, done);
            assertFalse(ended.getAndSet(true));
            assertEquals(0, position);
        }, new byte[16], 0, 10);
        output.play(null);
        assertTrue(ended.get());
        output.stop("cancel");
    }

    @Test public void sdpDistinguishesSourceFromSinkAndUnknown() {
        assertEquals("sin datos", VoiceProfiles.describe(null));
        assertTrue(VoiceProfiles.describe(new ParcelUuid[]{
            ParcelUuid.fromString("0000110a-0000-1000-8000-00805f9b34fb")
        }).contains("Audio Sink false"));
        assertTrue(VoiceProfiles.describe(new ParcelUuid[]{
            ParcelUuid.fromString("0000110b-0000-1000-8000-00805f9b34fb"),
            ParcelUuid.fromString("0000111e-0000-1000-8000-00805f9b34fb")
        }).contains("Audio Sink true · HFP true"));
    }

    @Test public void boundsAttachmentsAndPackagesOnlyExpectedDemoSources() throws Exception {
        assertThrows(IOException.class, () -> VoiceNote.read(
                new ByteArrayInputStream(new byte[VoiceNote.MAX_BYTES + 1])));
        for (int n : new int[]{5, 15, 30, 60}) {
            try (InputStream in = context.getAssets().open("watch5/voice" + n + ".opus")) {
                byte[] bytes = VoiceNote.read(in);
                String header = new String(bytes, 0, 64, java.nio.charset.StandardCharsets.ISO_8859_1);
                assertTrue(header.startsWith("OggS"));
                assertTrue(header.contains("OpusHead"));
            }
        }
    }

    @Test public void noFindIfNoticeFailsAndMediaOnlyControlsSelectedNote() {
        VeryFitSupport host = mock(VeryFitSupport.class);
        GBDevice device = mock(GBDevice.class);
        when(host.getDevice()).thenReturn(device);
        when(host.getContext()).thenReturn(context);
        when(device.isInitialized()).thenReturn(true);
        when(host.findPhoneEnabled()).thenReturn(true);
        WatchExtras.prefs(context).edit().putBoolean("voiceFind", true).apply();
        WatchVoice.attach(host);
        shadowOf(Looper.getMainLooper()).idle();
        try {
            WatchVoice v = WatchVoice.device();
            v.received(note(5));
            assertFalse(WatchVoice.find(host, START));
            when(host.voiceNotice(anyString(), anyBoolean())).thenReturn(true);
            v.received(note(15));
            v.received(note(15));
            verify(host, times(1)).voiceNotice("Tono · 0:15", false);
            assertFalse(WatchVoice.media(host, 1, 0));
            v.arm();
            assertFalse(WatchVoice.find(host, START));
            assertTrue(WatchVoice.media(host, 4, 0));
            assertTrue(WatchVoice.media(host, 15, 25));
            shadowOf(Looper.getMainLooper()).idle();
            verify(host).voiceMusic("Tono · 0:05", 5, 0, false, 25);
            assertTrue(WatchVoice.media(host, 5, 0));
            shadowOf(Looper.getMainLooper()).idle();
            verify(host).voiceMusic("Tono · 0:15", 15, 0, false, 25);
            v.reset();
            assertFalse(WatchVoice.media(host, 2, 0));
            assertFalse(WatchVoice.find(host, START));
        } finally {
            WatchExtras.prefs(context).edit().remove("voiceFind").apply();
            WatchVoice.detach(host);
            shadowOf(Looper.getMainLooper()).idle();
        }
    }

    @Test public void idleSessionDoesNotTakeMediaOrFindOrAcceptWhatsapp() {
        VeryFitSupport host = mock(VeryFitSupport.class);
        GBDevice device = mock(GBDevice.class);
        when(host.getDevice()).thenReturn(device);
        when(host.getContext()).thenReturn(context);
        when(device.isInitialized()).thenReturn(true);
        when(host.findPhoneEnabled()).thenReturn(true);
        WatchVoice.attach(host);
        shadowOf(Looper.getMainLooper()).idle();
        try {
            assertNotNull(WatchVoice.device());
            WatchVoice.capture("com.whatsapp", notification(sender, uri, "audio/ogg", false), 12, "key");
            WatchVoice.forwarded(host, 12, "key", "Tono", "Audio");
            assertFalse(WatchVoice.find(host, START));
            assertFalse(WatchVoice.media(host, 1, 0));
            verify(host, never()).voiceNotice(anyString(), anyBoolean());
        } finally {
            WatchVoice.detach(host);
            shadowOf(Looper.getMainLooper()).idle();
        }
        assertNull(WatchVoice.device());
    }
}
