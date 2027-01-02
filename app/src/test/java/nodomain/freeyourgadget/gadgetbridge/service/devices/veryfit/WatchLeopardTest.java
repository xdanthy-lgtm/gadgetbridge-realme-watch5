// SPDX-License-Identifier: AGPL-3.0-or-later
package nodomain.freeyourgadget.gadgetbridge.service.devices.veryfit;

import static org.junit.Assert.*;
import static org.mockito.Mockito.*;

import android.bluetooth.BluetoothGatt;
import android.bluetooth.BluetoothGattCharacteristic;
import android.bluetooth.BluetoothGattDescriptor;
import android.bluetooth.BluetoothGattService;

import org.junit.Test;

import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

import nodomain.freeyourgadget.gadgetbridge.devices.veryfit.VeryFitConstants;

public class WatchLeopardTest {
    private static final String PREFIX = "OK_8057_90_1.3.0_5_";
    private static final String SUFFIX = "-f69a-11e8-8eb2-f2801f1b9fd1";

    private static final class Link {
        final BluetoothGatt gatt = mock(BluetoothGatt.class);
        final BluetoothGattService fit = mock(BluetoothGattService.class);
        final BluetoothGattService ota = mock(BluetoothGattService.class);
        final BluetoothGattCharacteristic rx = mock(BluetoothGattCharacteristic.class);
        final BluetoothGattCharacteristic tx = mock(BluetoothGattCharacteristic.class);
        final BluetoothGattDescriptor ccc = mock(BluetoothGattDescriptor.class);
        final WatchHardwareInfo info = new WatchHardwareInfo();

        Link() {
            info.observe(1, new byte[]{0x79, 0x1f, 1, 1, 0, 56, 1, 0, 1, 0, 90, 2, 2, 3, 5, 0, 0, 0});
            info.observe(0xeb, new byte[]{1,3,0,51,99});
            when(gatt.getServices()).thenReturn(List.of(fit, ota));
            when(fit.getUuid()).thenReturn(VeryFitConstants.UUID_SERVICE);
            when(ota.getUuid()).thenReturn(UUID.fromString("e49a25f8" + SUFFIX));
            when(ota.getType()).thenReturn(0);
            when(ota.getCharacteristics()).thenReturn(List.of(rx, tx));
            when(rx.getUuid()).thenReturn(UUID.fromString("e49a25e0" + SUFFIX));
            when(tx.getUuid()).thenReturn(UUID.fromString("e49a28e1" + SUFFIX));
            when(rx.getProperties()).thenReturn(12);
            when(tx.getProperties()).thenReturn(16);
            when(rx.getService()).thenReturn(ota);
            when(tx.getService()).thenReturn(ota);
            when(tx.getDescriptors()).thenReturn(List.of(ccc));
            when(ccc.getUuid()).thenReturn(UUID.fromString("00002902-0000-1000-8000-00805f9b34fb"));
            when(ccc.getCharacteristic()).thenReturn(tx);
        }

        String status() {
            return WatchLeopard.inspect(gatt, info, () -> true);
        }
    }

    @Test public void boundedRequest() {
        String token = "0123456789abcdef".repeat(2);
        assertTrue(WatchLeopard.validToken(token));
        for (String invalid : new String[]{null, "", token.toUpperCase(java.util.Locale.ROOT),
                token + "a", token.substring(1), token + "\n", "/".repeat(32)}) {
            assertFalse(WatchLeopard.validToken(invalid));
        }
    }

    @Test public void usesOnlyExistingMetadataAndThreeVersionBytes() {
        Link l = new Link();
        assertEquals(PREFIX + "MATCH", l.status());
        verify(l.gatt).getServices();
        verifyNoMoreInteractions(l.gatt);
    }

    @Test public void completedInventoryRequiredForAbsence() {
        Link l = new Link();
        when(l.gatt.getServices()).thenReturn(List.of(l.fit));
        assertEquals(PREFIX + "ABSENT", l.status());
        when(l.gatt.getServices()).thenReturn(List.of());
        assertEquals("UNAVAILABLE", l.status());
        when(l.gatt.getServices()).thenReturn(List.of(l.ota));
        assertEquals("UNAVAILABLE", l.status());
        when(l.gatt.getServices()).thenReturn(List.of(l.fit, l.fit));
        assertEquals("UNAVAILABLE", l.status());
    }

    @Test public void characteristicPropertiesAndFullUuidMatter() {
        Link l = new Link();
        when(l.rx.getProperties()).thenReturn(8);
        assertEquals(PREFIX + "PARTIAL", l.status());
        when(l.rx.getProperties()).thenReturn(12);
        when(l.tx.getProperties()).thenReturn(32);
        assertEquals(PREFIX + "PARTIAL", l.status());
        when(l.tx.getProperties()).thenReturn(16);
        when(l.tx.getUuid()).thenReturn(UUID.fromString("e49a28e1-f69a-11e8-8eb2-f2801f1b9fd2"));
        assertEquals(PREFIX + "PARTIAL", l.status());
    }

    @Test public void requiresUniqueServiceCharacteristicsAndCcc() {
        Link l = new Link();
        when(l.gatt.getServices()).thenReturn(List.of(l.fit, l.ota, l.ota));
        assertEquals(PREFIX + "AMBIGUOUS", l.status());
        when(l.gatt.getServices()).thenReturn(List.of(l.fit, l.ota));
        when(l.ota.getCharacteristics()).thenReturn(List.of(l.rx, l.rx, l.tx));
        assertEquals(PREFIX + "AMBIGUOUS", l.status());
        when(l.ota.getCharacteristics()).thenReturn(List.of(l.tx, l.rx));
        when(l.tx.getDescriptors()).thenReturn(List.of(l.ccc, l.ccc));
        assertEquals(PREFIX + "AMBIGUOUS", l.status());
        when(l.tx.getDescriptors()).thenReturn(List.of());
        assertEquals(PREFIX + "PARTIAL", l.status());
    }

    @Test public void dropsStaleIdentityIfLatestMessageIsInvalid() {
        Link l = new Link();
        l.info.observe(0xeb, new byte[2]);
        assertEquals("UNAVAILABLE", l.status());
        l.info.observe(0xeb, new byte[511]);
        assertEquals("UNAVAILABLE", l.status());
        l.info.observe(0xeb, new byte[]{1,3,0});
        assertEquals("8057_90_1.3.0_3", l.info.leopardIdentity());
        l.info.observe(1, new byte[18]);
        assertEquals("UNAVAILABLE", l.status());
        verifyNoInteractions(l.gatt);
    }

    @Test public void unavailableOnDisconnectOrErrorWithoutRetry() {
        Link l = new Link();
        assertEquals("UNAVAILABLE", WatchLeopard.inspect(l.gatt, l.info, () -> false));
        verifyNoInteractions(l.gatt);
        AtomicInteger checks = new AtomicInteger();
        assertEquals("UNAVAILABLE", WatchLeopard.inspect(l.gatt, l.info, () -> checks.getAndIncrement() == 0));
        when(l.gatt.getServices()).thenThrow(new SecurityException("PRIVATE"));
        assertEquals("UNAVAILABLE", l.status());
        verify(l.gatt, times(2)).getServices();
        verifyNoMoreInteractions(l.gatt);
    }
}
