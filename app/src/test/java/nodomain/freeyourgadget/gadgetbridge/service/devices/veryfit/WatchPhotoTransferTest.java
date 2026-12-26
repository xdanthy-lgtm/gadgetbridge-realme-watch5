// SPDX-License-Identifier: AGPL-3.0-or-later
package nodomain.freeyourgadget.gadgetbridge.service.devices.veryfit;

import android.app.Application;
import android.graphics.Bitmap;
import android.graphics.Color;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.ArgumentCaptor;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import java.util.concurrent.atomic.AtomicInteger;

import nodomain.freeyourgadget.gadgetbridge.devices.veryfit.VeryFitPacker;

import static nodomain.freeyourgadget.gadgetbridge.devices.veryfit.VeryFitConstants.*;
import static org.junit.Assert.*;
import static org.mockito.Mockito.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34, application = Application.class)
public class WatchPhotoTransferTest {
    @Test public void reusesOnlyTheChosenIconAndAcceptsItsCompletionOnce() {
        VeryFitSupport host = mock(VeryFitSupport.class);
        when(host.getContext()).thenReturn(RuntimeEnvironment.getApplication());
        VeryFitAppIcons icons = new VeryFitAppIcons(host);
        Bitmap image = Bitmap.createBitmap(100, 100, Bitmap.Config.ARGB_8888);
        image.eraseColor(Color.CYAN);
        var slot = new WatchPhotoSlots.Choice(37, true);
        AtomicInteger completions = new AtomicInteger();
        assertTrue(icons.photo(slot, image, ok -> {
            assertTrue(ok);
            completions.incrementAndGet();
        }));
        verify(host).queryAppIcon(slot.id(), true);
        assertFalse(icons.photo(new WatchPhotoSlots.Choice(38, false), image, ok -> fail()));
        byte[] params = new byte[ICON_PARAMS_LEN];
        params[ICON_WIDTH_OFFSET] = 60;
        params[ICON_HEIGHT_OFFSET] = 60;
        params[ICON_FORMAT_OFFSET] = (byte)133;
        icons.onParameters(params);
        icons.onUploaded(true);
        assertEquals(0, completions.get());
        verify(host, never()).sendAppIcon(any());
        params[ICON_APP_OFFSET] = (byte)slot.id();
        params[ICON_APP_OFFSET+1] = (byte)(slot.id() >> 8);
        icons.onParameters(params);
        icons.onParameters(params);
        ArgumentCaptor<byte[]> payload = ArgumentCaptor.forClass(byte[].class);
        verify(host).sendAppIcon(payload.capture());
        byte[] raw = VeryFitPacker.unpack(payload.getValue());
        assertEquals(60, raw[4]);
        assertEquals(60, raw[6]);
        assertEquals(133, raw[8] & 255);
        icons.onUploaded(true);
        icons.onUploaded(true);
        assertEquals(1, completions.get());
        assertFalse(icons.isRunning());
    }

    @Test public void lateFileEndCannotCompleteABrandNewIconBeforeData() {
        VeryFitSupport host = mock(VeryFitSupport.class);
        when(host.getFileChunkLen()).thenReturn(100);
        VeryFitFileUpload upload = new VeryFitFileUpload(host);
        upload.start(ICON_FILE, new byte[241], FILE_ICON_TYPE, 0);
        byte[] end = {FILE_MARKER, FILE_END, FILE_OK};
        upload.onPacket(end);
        assertTrue(upload.isRunning());
        verify(host, never()).onFileUploadFinished(anyBoolean());
        upload.onPacket(new byte[]{FILE_MARKER, FILE_BEGIN, FILE_OK});
        upload.onPacket(new byte[]{FILE_MARKER, FILE_ACK_EVERY, FILE_OK});
        upload.onPacket(end);
        upload.onPacket(end);
        verify(host).onFileUploadFinished(true);
        assertFalse(upload.isRunning());
    }
}
