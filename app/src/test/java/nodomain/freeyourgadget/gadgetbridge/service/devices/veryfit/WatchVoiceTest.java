// SPDX-License-Identifier: AGPL-3.0-or-later
package nodomain.freeyourgadget.gadgetbridge.service.devices.veryfit;

import static org.junit.Assert.*;
import static org.mockito.Mockito.*;
import static org.robolectric.Shadows.shadowOf;
import static nodomain.freeyourgadget.gadgetbridge.service.devices.veryfit.VoiceQueue.Find.*;

import android.app.Application;
import android.app.Notification;
import android.content.Context;
import android.media.AudioDeviceInfo;
import android.media.AudioManager;
import android.media.AudioTrack;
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
        byte[] tone = new byte[9600];
        for (int ms : new int[]{845, 859}) {
            VoiceStream stream = new VoiceStream(tone, 0);
            VoiceStream.Sink silence = (data,off,size) -> {
                assertNotSame(tone,data);
                return size;
            };
            assertEquals(VoiceStream.Result.WAIT,stream.tick(0,true,0,silence));
            assertEquals(VoiceStream.Result.WAIT,stream.tick(ms - 1,true,1920,silence));
            assertEquals(VoiceStream.Result.LOST,stream.tick(ms,false,1920,silence));
            assertEquals(VoiceStream.Result.LOST,stream.tick(2000,true,1920,silence));
        }
        VoiceStream stream = new VoiceStream(tone,0);
        assertEquals(VoiceStream.Result.LOST,stream.tick(8000,true,0,(data,off,size) -> size));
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

    @Test public void noProgressOrBrokenWriteNeverStartsAudio() {
        byte[] pcm = new byte[9600];
        VoiceStream stream = new VoiceStream(pcm, 0);
        for (int ms = 0; ms <= 2000; ms += 10) {
            var result = stream.tick(ms, true, 0, (data, off, len) -> {
                assertNotSame(pcm, data);
                return 0;
            });
            assertEquals(ms == 2000 ? VoiceStream.Result.STALLED : VoiceStream.Result.WAIT, result);
        }
        assertEquals(0, stream.position());
        for (int broken : new int[]{-1,1,VoiceStream.BLOCK + 2}) {
            VoiceStream invalid = new VoiceStream(pcm,0);
            assertEquals(VoiceStream.Result.INVALID,invalid.tick(0,true,0,(d,o,n) -> broken));
            assertEquals(VoiceStream.Result.INVALID,invalid.tick(1600,true,0,(d,o,n) -> n));
        }
    }

    @Test public void clockAloneCannotOpenGateOrReportPlaybackOnZeroWrite() {
        byte[] pcm = new byte[9600];
        VoiceStream stream = new VoiceStream(pcm, 0);
        stream.tick(0,true,0,(d,o,n) -> n);
        stream.tick(1500,true,0,(d,o,n) -> { assertNotSame(pcm,d); return 0; });
        assertEquals(VoiceStream.Result.WAIT,stream.tick(1510,true,1920,(d,o,n) -> 0));
        assertFalse(stream.started());
        assertEquals(VoiceStream.Result.START,stream.tick(1520,true,1920,(d,o,n) -> 200));
        assertEquals(0,stream.position());
        assertTrue(stream.observe(2020));
        assertFalse(stream.observe(0));
        assertEquals(100,stream.position());
    }

    private AudioDeviceInfo port(int id, String address) {
        AudioDeviceInfo device = mock(AudioDeviceInfo.class);
        when(device.isSink()).thenReturn(true);
        when(device.getId()).thenReturn(id);
        when(device.getAddress()).thenReturn(address);
        when(device.getType()).thenReturn(AudioDeviceInfo.TYPE_BLUETOOTH_SCO);
        return device;
    }

    @Test public void maskedPortRequiresUniqueLiveEvidenceOfSameIdTypeAndAddress() {
        String address = "10:11:22:33:44:55";
        AudioDeviceInfo masked = port(6,"02:00:00:00:00:00");
        AudioDeviceInfo watch = port(6,address);
        AudioDeviceInfo other = port(6,"10:11:22:33:44:56");
        var route = VoiceRoute.TRACK_FIRST;
        assertFalse(VoiceDevices.matches(route,address,masked,null));
        assertFalse(VoiceDevices.matches(route,address,masked,new AudioDeviceInfo[]{port(7,address)}));
        assertFalse(VoiceDevices.matches(route,address,masked,new AudioDeviceInfo[]{other}));
        assertFalse(VoiceDevices.matches(route,address,other,new AudioDeviceInfo[]{watch}));
        assertFalse(VoiceDevices.matches(route,address,masked,new AudioDeviceInfo[]{watch,other}));
        assertTrue(VoiceDevices.matches(route,address,masked,new AudioDeviceInfo[]{watch}));
        assertTrue(VoiceDevices.scan(route,address,java.util.List.of(masked,watch),new AudioDeviceInfo[]{watch}).ambiguous());
        var missing = VoiceDevices.scan(route,address,java.util.List.of(masked),new AudioDeviceInfo[]{other});
        assertNull(missing.device());
        assertTrue(missing.status().contains("oculta"));
        assertFalse(missing.status().contains("10:11"));
        when(watch.getType()).thenReturn(AudioDeviceInfo.TYPE_BUILTIN_EARPIECE);
        assertFalse(VoiceDevices.matches(route,address,masked,new AudioDeviceInfo[]{watch}));
    }

    @Test public void absentScoNeverRequestsWrongPortAndReleasesFocusAndMode() {
        Context app = mock(Context.class);
        AudioManager sound = mock(AudioManager.class);
        when(app.getSystemService(AudioManager.class)).thenReturn(sound);
        when(sound.requestAudioFocus(any(android.media.AudioFocusRequest.class)))
                .thenReturn(AudioManager.AUDIOFOCUS_REQUEST_GRANTED);
        when(sound.getMode()).thenReturn(AudioManager.MODE_NORMAL,AudioManager.MODE_IN_COMMUNICATION);
        when(sound.getAvailableCommunicationDevices()).thenReturn(java.util.List.of());
        String[] end = {null};
        VoiceOutput output = new VoiceOutput(app, () -> true, (event,stage,pos) -> {
            if (stage == VoiceOutput.Stage.ENDED) end[0] = event;
        },new byte[480000],0,0);
        output.play("10:11:22:33:44:55");
        var clock = shadowOf(Looper.getMainLooper());
        clock.idleFor(3900,java.util.concurrent.TimeUnit.MILLISECONDS);
        assertNull(end[0]);
        clock.idleFor(300,java.util.concurrent.TimeUnit.MILLISECONDS);
        assertTrue(end[0].contains("Sin salida seleccionable"));
        assertFalse(output.completed());
        verify(sound,never()).setCommunicationDevice(any());
        verify(sound).setMode(AudioManager.MODE_NORMAL);
        verify(sound).abandonAudioFocusRequest(any());
    }

    @Test public void mutedSelectorWaitsForExactPortThenCompletesSilentProbe() {
        exerciseSelector(true, false);
    }

    @Test public void mutedSelectorExpiresWithoutRequestingAnotherHeadset() {
        exerciseSelector(false, false);
    }

    @Test public void losingBleCancelsSelectorWithoutAutomaticRecovery() {
        exerciseSelector(false, true);
    }

    private void exerciseSelector(boolean publish, boolean disconnect) {
        Context app = mock(Context.class);
        AudioManager sound = mock(AudioManager.class);
        when(app.getSystemService(AudioManager.class)).thenReturn(sound);
        when(sound.requestAudioFocus(any(android.media.AudioFocusRequest.class)))
                .thenReturn(AudioManager.AUDIOFOCUS_REQUEST_GRANTED);
        when(sound.getMode()).thenReturn(AudioManager.MODE_NORMAL,AudioManager.MODE_IN_COMMUNICATION);
        when(sound.getAvailableCommunicationDevices()).thenReturn(java.util.List.of());
        String address = "10:11:22:33:44:55";
        AudioDeviceInfo watch = port(7,address);
        AudioDeviceInfo other = port(4,"10:11:22:33:44:56");
        when(sound.setCommunicationDevice(watch)).thenReturn(true);
        when(sound.getCommunicationDevice()).thenReturn(watch);
        AudioTrack primer = mock(AudioTrack.class);
        when(primer.write(any(byte[].class),eq(0),eq(32000))).thenAnswer(inv -> {
            assertArrayEquals(new byte[32000],inv.getArgument(0));
            return 32000;
        });
        when(primer.getPlaybackHeadPosition()).thenReturn(1600);
        AudioTrack stream = mock(AudioTrack.class);
        when(stream.setPreferredDevice(watch)).thenReturn(true);
        when(stream.getRoutedDevice()).thenReturn(watch);
        int[] written = {0};
        when(stream.write(any(byte[].class),anyInt(),anyInt(),anyInt())).thenAnswer(inv -> {
            byte[] bytes = inv.getArgument(0);
            int from = inv.getArgument(1), length = inv.getArgument(2);
            for (int i=from;i<from+length;i++) if(bytes[i]!=0) fail("Nonzero sample");
            written[0] += length;
            return length;
        });
        int[] played = {0};
        when(stream.getPlaybackHeadPosition()).thenAnswer(inv -> {
            played[0] = Math.min(written[0],played[0]+960);
            return played[0]/2;
        });
        AtomicBoolean connected = new AtomicBoolean(true);
        int[] ends = {0};
        try (var builders = mockConstruction(AudioTrack.Builder.class,
                withSettings().defaultAnswer(RETURNS_SELF), (builder,ctx) ->
                        when(builder.build()).thenReturn(ctx.getCount()==1 ? primer : stream))) {
            VoiceOutput output = VoiceOutput.silentProbe(app,connected::get,(event,stage,position) -> {
                if(stage==VoiceOutput.Stage.ENDED) ends[0]++;
            });
            output.play(address);
            assertTrue(output.awaitingSelection());
            var order = inOrder(primer);
            order.verify(primer).setVolume(0f);
            order.verify(primer).play();
            var clock = shadowOf(Looper.getMainLooper());
            when(sound.getAvailableCommunicationDevices()).thenReturn(java.util.List.of(other));
            clock.idleFor(6,java.util.concurrent.TimeUnit.SECONDS);
            verify(sound,never()).setCommunicationDevice(any());
            assertTrue(output.awaitingSelection());
            if (disconnect) connected.set(false);
            if (publish) when(sound.getAvailableCommunicationDevices()).thenReturn(java.util.List.of(other,watch));
            clock.idleFor(21,java.util.concurrent.TimeUnit.SECONDS);
            assertFalse(output.awaitingSelection());
            assertEquals(publish,output.completed());
            assertEquals(1,ends[0]);
            verify(primer).release();
            verify(sound).setMode(AudioManager.MODE_NORMAL);
            verify(sound).abandonAudioFocusRequest(any());
            if (publish) {
                verify(sound).setCommunicationDevice(watch);
                verify(stream,times(2)).setVolume(0f);
                verify(stream,never()).setVolume(floatThat(gain -> gain != 0f));
                verify(stream).release();
                assertTrue(written[0]>=480000);
            } else {
                verify(sound,never()).setCommunicationDevice(any());
                assertEquals(0,written[0]);
            }
            connected.set(true);
            clock.idleFor(5,java.util.concurrent.TimeUnit.SECONDS);
            assertEquals(1,ends[0]);
        }
    }

    @Test public void stopsAndFlushesOnEarpieceFallback() {
        exerciseSco(false);
    }

    @Test public void delayedPublicationUsesOneScoRequestAndFullWarmup() {
        exerciseSco(true);
    }

    private void exerciseSco(boolean late) {
        for (VoiceRoute route : new VoiceRoute[]{VoiceRoute.TRACK_FIRST,VoiceRoute.DEVICE_FIRST}) {
            Context app = mock(Context.class);
            AudioManager sound = mock(AudioManager.class);
            when(app.getSystemService(AudioManager.class)).thenReturn(sound);
            AudioDeviceInfo watch = mock(AudioDeviceInfo.class);
            String address = "10:11:22:33:44:55";
            when(watch.isSink()).thenReturn(true);
            when(watch.getAddress()).thenReturn(address);
            when(watch.getId()).thenReturn(42);
            when(watch.getType()).thenReturn(AudioDeviceInfo.TYPE_BLUETOOTH_SCO);
            when(sound.getAvailableCommunicationDevices()).thenReturn(late ? java.util.List.of() : java.util.List.of(watch));
            when(sound.requestAudioFocus(any(android.media.AudioFocusRequest.class)))
                    .thenReturn(AudioManager.AUDIOFOCUS_REQUEST_GRANTED);
            when(sound.setCommunicationDevice(watch)).thenReturn(true);
            when(sound.getCommunicationDevice()).thenReturn(watch);
            when(sound.getMode()).thenReturn(AudioManager.MODE_NORMAL, AudioManager.MODE_IN_COMMUNICATION);
            AudioTrack track = mock(AudioTrack.class);
            when(track.setPreferredDevice(watch)).thenReturn(true);
            when(track.getRoutedDevice()).thenReturn(watch);
            int[] counts = new int[3];
            byte[] tone = new byte[5 * 96000];
            when(track.write(any(byte[].class),anyInt(),anyInt(),anyInt())).thenAnswer(inv -> {
                int written = Math.min((int)inv.getArgument(2), 960);
                counts[0] += written;
                if (inv.getArgument(0) == tone) counts[1] += written;
                return written;
            });
            when(track.getPlaybackHeadPosition()).thenAnswer(inv -> counts[0] / 2);
            try (var builders = mockConstruction(AudioTrack.Builder.class,
                    withSettings().defaultAnswer(RETURNS_SELF), (builder,ctx) -> when(builder.build()).thenReturn(track))) {
                VoiceOutput output = new VoiceOutput(app, () -> true, (event,stage,position) -> {
                    if (stage == VoiceOutput.Stage.ENDED) counts[2]++;
                },tone,0,35);
                output.play(address,route);
                var clock = shadowOf(Looper.getMainLooper());
                if (late) {
                    clock.idleFor(3000,java.util.concurrent.TimeUnit.MILLISECONDS);
                    verify(sound,never()).setCommunicationDevice(any());
                    assertEquals(0,counts[0]);
                    when(sound.getAvailableCommunicationDevices()).thenReturn(java.util.List.of(watch));
                    clock.idleFor(200,java.util.concurrent.TimeUnit.MILLISECONDS);
                }
                verify(sound).setCommunicationDevice(watch);
                clock.idleFor(1400,java.util.concurrent.TimeUnit.MILLISECONDS);
                assertEquals(0,counts[1]);
                clock.idleFor(300,java.util.concurrent.TimeUnit.MILLISECONDS);
                assertTrue("PCM should reach the mock watch",counts[1] > 0);
                output.volume(20);
                verify(track).setVolume(0.2f);
                AudioDeviceInfo phone = mock(AudioDeviceInfo.class);
                when(phone.getType()).thenReturn(AudioDeviceInfo.TYPE_BUILTIN_EARPIECE);
                when(track.getRoutedDevice()).thenReturn(phone);
                int before = counts[0];
                clock.idleFor(20,java.util.concurrent.TimeUnit.MILLISECONDS);
                assertEquals(1,counts[2]);
                when(track.getRoutedDevice()).thenReturn(watch);
                clock.idleFor(1,java.util.concurrent.TimeUnit.SECONDS);
                assertEquals(before,counts[0]);
                verify(track).setVolume(0f);
                verify(track).pause();
                verify(track).flush();
                verify(track).release();
                verify(sound).clearCommunicationDevice();
                verify(sound).abandonAudioFocusRequest(any());
                verify(sound).setMode(AudioManager.MODE_NORMAL);
            }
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

    @Test public void cachedInspectionDoesNotStartDiscoveryOrAcquireAudio() {
        Context app = mock(Context.class);
        var bluetooth = mock(android.bluetooth.BluetoothManager.class);
        var adapter = mock(android.bluetooth.BluetoothAdapter.class);
        var device = mock(android.bluetooth.BluetoothDevice.class);
        AudioManager sound = mock(AudioManager.class);
        String address = "10:11:22:33:44:55";
        when(app.getSystemService(android.bluetooth.BluetoothManager.class)).thenReturn(bluetooth);
        when(app.getSystemService(AudioManager.class)).thenReturn(sound);
        when(bluetooth.getAdapter()).thenReturn(adapter);
        when(adapter.getRemoteDevice(address)).thenReturn(device);
        when(device.getAddress()).thenReturn(address);
        when(sound.getDevices(AudioManager.GET_DEVICES_OUTPUTS)).thenReturn(new AudioDeviceInfo[0]);
        when(sound.getAvailableCommunicationDevices()).thenReturn(java.util.List.of());
        var headset = mock(android.bluetooth.BluetoothHeadset.class);
        when(headset.getConnectionState(device)).thenReturn(android.bluetooth.BluetoothProfile.STATE_CONNECTED);
        when(headset.getConnectedDevices()).thenReturn(java.util.List.of(device));
        when(adapter.getProfileProxy(eq(app), any(), eq(android.bluetooth.BluetoothProfile.HEADSET)))
                .thenAnswer(call -> {
                    android.bluetooth.BluetoothProfile.ServiceListener listener = call.getArgument(1);
                    listener.onServiceConnected(android.bluetooth.BluetoothProfile.HEADSET, headset);
                    return true;
                });
        VoiceProfiles.snapshot(app, address);
        shadowOf(Looper.getMainLooper()).idleFor(5, java.util.concurrent.TimeUnit.SECONDS);
        verify(headset).isAudioConnected(device);
        verify(adapter).closeProfileProxy(android.bluetooth.BluetoothProfile.HEADSET, headset);
        verify(sound, atLeastOnce()).getCommunicationDevice();
        verify(device, atLeastOnce()).getBluetoothClass();
        verify(device).getUuids();
        verify(device, never()).fetchUuidsWithSdp();
        verify(adapter, never()).startDiscovery();
        verify(sound, atLeastOnce()).getAvailableCommunicationDevices();
        verify(sound, never()).requestAudioFocus(any(android.media.AudioFocusRequest.class));
        verify(sound, never()).setMode(anyInt());
        verify(sound, never()).setCommunicationDevice(any());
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

    private VeryFitSupport attachAudio(Context app) {
        VeryFitSupport host = mock(VeryFitSupport.class);
        GBDevice device = mock(GBDevice.class);
        when(host.getDevice()).thenReturn(device);
        when(host.getContext()).thenReturn(app);
        when(device.isInitialized()).thenReturn(true);
        when(host.callAddress()).thenReturn("10:11:22:33:44:55");
        WatchVoice.attach(host);
        shadowOf(Looper.getMainLooper()).idle();
        return host;
    }

    @Test public void classificationOnlyYieldsOwnedControlsAndInvalidatesPreviousSilence() {
        VeryFitSupport host = attachAudio(context);
        try {
            WatchVoice v = WatchVoice.device();
            v.received(note(5));
            // Plain metadata only. No call, notification delivery, action or audio service.
            Notification metadata = new Notification();
            metadata.category = Notification.CATEGORY_CALL;
            WatchVoice.yieldForCall("com.whatsapp", metadata);
            verify(host, never()).restoreMusic();
            v.arm();
            org.robolectric.util.ReflectionHelpers.setField(v, "verifiedAddress", host.callAddress());
            WatchVoice.yieldForCall("other", metadata);
            metadata.category = Notification.CATEGORY_MESSAGE;
            WatchVoice.yieldForCall("com.whatsapp", metadata);
            assertTrue(WatchVoice.controls(host));
            metadata.extras.putString(Notification.EXTRA_TEMPLATE, Notification.CallStyle.class.getName());
            WatchVoice.yieldForCall("com.whatsapp", metadata);
            assertFalse(WatchVoice.controls(host));
            assertNull(org.robolectric.util.ReflectionHelpers.getField(v, "verifiedAddress"));
            WatchVoice.interrupt(host);
            shadowOf(Looper.getMainLooper()).idle();
            verify(host, times(1)).restoreMusic();
            v.arm();
            assertTrue(WatchVoice.controls(host)); // The queue was preserved.
        } finally {
            WatchVoice.detach(host);
            shadowOf(Looper.getMainLooper()).idle();
        }
    }

    @Test public void interruptionReleasesMutedSelectorWithoutRetryOrChangingOtherRoutes() {
        Context app = mock(Context.class);
        AudioManager sound = mock(AudioManager.class);
        when(app.getApplicationContext()).thenReturn(app);
        when(app.getSharedPreferences(anyString(), anyInt())).thenReturn(WatchExtras.prefs(context));
        when(app.getSystemService(AudioManager.class)).thenReturn(sound);
        when(sound.requestAudioFocus(any(android.media.AudioFocusRequest.class)))
                .thenReturn(AudioManager.AUDIOFOCUS_REQUEST_GRANTED);
        when(sound.getMode()).thenReturn(AudioManager.MODE_NORMAL, AudioManager.MODE_NORMAL,
                AudioManager.MODE_IN_COMMUNICATION);
        when(sound.getAvailableCommunicationDevices()).thenReturn(java.util.List.of());
        AudioTrack primer = mock(AudioTrack.class);
        when(primer.write(any(byte[].class), eq(0), eq(32000))).thenReturn(32000);
        VeryFitSupport host = attachAudio(app);
        try (var builders = mockConstruction(AudioTrack.Builder.class,
                withSettings().defaultAnswer(RETURNS_SELF), (builder,ctx) ->
                        when(builder.build()).thenReturn(primer))) {
            WatchVoice v = WatchVoice.device();
            v.probe();
            assertTrue(v.awaitingSelection());
            Notification metadata = new Notification();
            metadata.category = Notification.CATEGORY_CALL;
            WatchVoice.yieldForCall("com.whatsapp", metadata);
            assertFalse(WatchVoice.usingOutput());
            shadowOf(Looper.getMainLooper()).idleFor(30, java.util.concurrent.TimeUnit.SECONDS);
            assertEquals(1, builders.constructed().size());
            verify(primer).release();
            verify(sound).abandonAudioFocusRequest(any());
            verify(sound).setMode(AudioManager.MODE_NORMAL);
            verify(sound, never()).setCommunicationDevice(any());
            verify(sound, never()).clearCommunicationDevice();
            verify(host, never()).restoreMusic();
        } finally {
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
