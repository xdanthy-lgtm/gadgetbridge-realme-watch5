// SPDX-License-Identifier: AGPL-3.0-or-later
package nodomain.freeyourgadget.gadgetbridge.service.devices.veryfit;

import static org.junit.Assert.*;
import static org.mockito.Mockito.*;

import android.bluetooth.BluetoothGatt;
import android.bluetooth.BluetoothGattCharacteristic;
import android.bluetooth.BluetoothGattService;

import org.junit.Test;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.List;
import java.util.Random;

import nodomain.freeyourgadget.gadgetbridge.service.btle.GattCharacteristic;
import nodomain.freeyourgadget.gadgetbridge.service.btle.GattService;

public class WatchHardwareTest {
    // IDOGetDeviceInfoOnly.md simulator example, minus the 02 01 header. NOT a watch capture.
    private static final byte[] BASIC = {0x12, 0x1e, 1, 1, 0, 56, 1, 0, 1, 0, 0x5a, 2, 2, 3, 5, 0, 0, 0};
    private final WatchHardwareInfo info = new WatchHardwareInfo();

    @Test public void simulatorProductAndPlatformAreNotAnExactChip() {
        VeryFitProtocol.Packet response = new VeryFitProtocol().parse(
                VeryFitProtocol.command((byte) 2, (byte) 1, BASIC));
        assertEquals(VeryFitProtocol.Packet.Kind.SHORT, response.kind);
        info.observe(response.key, response.payload);
        info.observe(0xeb, new byte[]{1, 3, 0, 1, 9, 5});
        String text = info.report("", null);
        assertTrue(text.contains("7698 / 0x1E12"));
        assertTrue(text.contains("90 (0x5A) · Actions Technology"));
        assertTrue(text.contains("1.3.0"));
        assertFalse(text.contains("1.3.0.1"));
        assertFalse(text.contains("ATS308"));
        assertFalse(text.contains("RMW2501"));
        assertFalse(new WatchHardwareInfo().report("", null).contains("Actions"));
    }

    @Test public void unrecognizedAndPaddedPlatformsDoNotImplyActions() {
        byte[] data = Arrays.copyOf(BASIC, 17);
        data[10] = (byte) 222;
        info.observe(1, data);
        assertTrue(info.report("", null).contains("222 (0xDE) · código sin identificar"));
        data[10] = 0;
        info.observe(1, data);
        assertTrue(info.report("", null).contains("indeterminado"));
        data[5] = 101;
        info.observe(1, data);
        assertTrue(info.report("", null).contains("formato no verificado"));
    }

    @Test public void truncatedAndMalformedResponses() {
        Random random = new Random(270);
        for (int i = 0; i < 5000; ++i) {
            byte[] data = new byte[random.nextInt(65)];
            random.nextBytes(data);
            info.observe(1, data);
            info.observe(2, data);
            info.observe(7, data);
            info.observe(0xf9, data);
            info.inventory(data, true);
            if (data.length != 17 && data.length != 18) assertFalse(info.report("", null).contains("Plataforma IDO"));
        }
    }

    @Test public void unknownBitIsDifferentFromFalseAndIgnoredQueriesStayPrivate() {
        info.observe(2, new byte[]{0, 9, 0, 64, 0, (byte) 128});
        info.observe(0xf9, new byte[]{32, 0});
        info.observe(4, "PRIVATE".getBytes(StandardCharsets.UTF_8));
        String text = info.report("", null);
        assertTrue(text.contains("FRAMED_PROTOCOL · sí"));
        assertTrue(text.contains("SPO2_ALL_DAY · no"));
        assertTrue(text.contains("BLOOD_PRESSURE · ?"));
        assertTrue(text.contains("Alarmas · 9"));
        assertTrue(text.contains("Contactos (02 F9) · 32"));
        assertFalse(text.contains("PRIVATE"));
    }

    @Test public void memoryIsLogicalAndRequiresCompleteValidInventory() {
        byte[] payload = new byte[103];
        ByteBuffer buf = ByteBuffer.wrap(payload).order(ByteOrder.LITTLE_ENDIAN);
        buf.putShort(1, (short) 10).putInt(38, 11000000).putInt(42, 810810)
                .putInt(46, 10189190).put(62, (byte) 1);
        info.inventory(payload, true);
        assertTrue(info.report("", null).contains("10189190 B libres"));
        assertTrue(info.report("", null).contains("flash físicas · sin datos"));
        info.inventory(payload, false);
        assertFalse(info.report("", null).contains("10189190"));
        info.inventory(Arrays.copyOf(payload, 102), true);
        assertFalse(info.report("", null).contains("10189190"));
        buf.putInt(38, 999);
        info.inventory(payload, true);
        assertFalse(info.report("", null).contains("10189190"));
        String old = "Última consulta de esferas · 7 de 10 posiciones usadas · 10189190 bytes disponibles";
        assertTrue(info.report("", old).contains("histórico global"));
        assertFalse(info.report("", old + " PRIVATE").contains("PRIVATE"));
    }

    @Test public void safeDisAndLittleEndianPnp() {
        assertEquals("RMW2501", decode(0x2a24, "RMW2501\0"));
        assertEquals("MS2502_V1.0", decode(0x2a27, "MS2502_V1.0"));
        assertEquals("realme", decode(0x2a29, "realme"));
        assertEquals("Example Devices Co., Ltd.", decode(0x2a29, "Example Devices Co., Ltd."));
        assertEquals("ATS3085S4", decode(0x2a27, "ATS3085S4"));
        assertEquals("ATS3085S4_V1.0", decode(0x2a27, "ATS3085S4_V1.0"));
        assertEquals("Rev B", decode(0x2a27, "Rev B"));
        assertEquals("HW_V1.0", decode(0x2a27, "HW_V1.0"));
        assertEquals("no declarado", decode(0x2a27, "N/A"));
        assertEquals("1.3.0", decode(0x2a26, "1.3.0"));
        assertEquals("Bluetooth SIG · VID 1234 · PID 5678 · versión 0001",
                WatchHardwareInfo.decode(0x2a50, new byte[]{1, 0x34, 0x12, 0x78, 0x56, 1, 0}));
        assertEquals("PnP no válido", WatchHardwareInfo.decode(0x2a50, new byte[7]));
        for (int k : new int[]{0x2a24, 0x2a25, 0x2a26, 0x2a27, 0x2a28, 0x2a29}) {
            for (String s : new String[]{"PRIVATE", "AA:BB:CC:DD:EE:FF", "texto\nPRIVADO", "1234567890123456"})
                assertFalse(decode(k, s).contains(s));
        }
    }

    private static String decode(int k, String s) {
        return WatchHardwareInfo.decode(k, s.getBytes(StandardCharsets.UTF_8));
    }

    private static final class Link {
        final WatchHardwareProbe probe = new WatchHardwareProbe();
        final BluetoothGatt gatt = mock(BluetoothGatt.class);
        final BluetoothGattService dis = mock(BluetoothGattService.class);
        Link() {
            when(gatt.getServices()).thenReturn(List.of(dis));
            when(dis.getUuid()).thenReturn(GattService.SERVICE_DEVICE_INFORMATION.uuid);
        }
        BluetoothGattCharacteristic field(GattCharacteristic id, int props) {
            BluetoothGattCharacteristic c = mock(BluetoothGattCharacteristic.class);
            when(c.getService()).thenReturn(dis);
            when(c.getUuid()).thenReturn(id.uuid);
            when(c.getProperties()).thenReturn(props);
            return c;
        }
        String read() {
            return probe.read(gatt, () -> true, Long.MAX_VALUE);
        }
    }

    @Test public void onlyReadableDisFieldsAndNoWrites() {
        Link link = new Link();
        BluetoothGattCharacteristic model = link.field(GattCharacteristic.CHARACTERISTIC_MODEL_NUMBER_STRING, 2);
        BluetoothGattCharacteristic serial = link.field(GattCharacteristic.CHARACTERISTIC_SERIAL_NUMBER_STRING, 2);
        BluetoothGattCharacteristic hw = link.field(GattCharacteristic.CHARACTERISTIC_HARDWARE_REVISION_STRING, 8);
        when(link.dis.getCharacteristics()).thenReturn(List.of(serial, hw, model));
        when(link.gatt.readCharacteristic(model)).thenAnswer(i -> {
            byte[] answer = "RMW2501".getBytes(StandardCharsets.UTF_8);
            assertFalse(link.probe.receive(link.gatt, serial, answer, 0));
            assertFalse(link.probe.receive(mock(BluetoothGatt.class), model, answer, 0));
            assertTrue(link.probe.receive(link.gatt, model, answer, 0));
            return true;
        });
        String report = link.read();
        assertTrue(report.contains("RMW2501"));
        assertTrue(report.contains("sin propiedad de lectura"));
        assertFalse(report.contains("2A25"));
        verify(link.gatt).getServices();
        verify(link.gatt).readCharacteristic(model);
        verifyNoMoreInteractions(link.gatt);
    }

    @Test public void sixReadsOnOneConnectionWithNoExtraCommands() {
        Link link = new Link();
        List<BluetoothGattCharacteristic> fields = List.of(
                link.field(GattCharacteristic.CHARACTERISTIC_MODEL_NUMBER_STRING, 2),
                link.field(GattCharacteristic.CHARACTERISTIC_MANUFACTURER_NAME_STRING, 2),
                link.field(GattCharacteristic.CHARACTERISTIC_HARDWARE_REVISION_STRING, 2),
                link.field(GattCharacteristic.CHARACTERISTIC_FIRMWARE_REVISION_STRING, 2),
                link.field(GattCharacteristic.CHARACTERISTIC_SOFTWARE_REVISION_STRING, 2),
                link.field(GattCharacteristic.CHARACTERISTIC_PNP_ID, 2));
        when(link.dis.getCharacteristics()).thenReturn(fields);
        String[] values = {"XX123", "Example Devices Co., Ltd.", "N/A", "1.3.0", "2.1.0"};
        for (int i = 0; i < fields.size(); i++) {
            BluetoothGattCharacteristic field = fields.get(i);
            byte[] bytes = i < values.length ? values[i].getBytes(StandardCharsets.UTF_8)
                    : new byte[]{2, 1, 0, 2, 0, 3, 0};
            when(link.gatt.readCharacteristic(field)).thenAnswer(invocation -> {
                assertTrue(link.probe.receive(link.gatt, field, bytes, 0));
                return true;
            });
        }
        String text = link.read();
        assertTrue(text.contains("Modelo (2A24) · XX123"));
        assertTrue(text.contains("Fabricante (2A29) · Example Devices Co., Ltd."));
        assertTrue(text.contains("Hardware (2A27) · no declarado"));
        assertTrue(text.contains("Firmware (2A26) · 1.3.0"));
        assertTrue(text.contains("Software (2A28) · 2.1.0"));
        assertTrue(text.contains("USB-IF · VID 0001 · PID 0002 · versión 0003"));
        verify(link.gatt).getServices();
        for (BluetoothGattCharacteristic field : fields) verify(link.gatt).readCharacteristic(field);
        verifyNoMoreInteractions(link.gatt);
    }

    @Test public void duplicateServicesAndFieldsAreSkipped() {
        Link link = new Link();
        BluetoothGattCharacteristic model = link.field(GattCharacteristic.CHARACTERISTIC_MODEL_NUMBER_STRING, 2);
        when(link.dis.getCharacteristics()).thenReturn(List.of(model, model));
        assertTrue(link.read().contains("ambigua"));
        when(link.gatt.getServices()).thenReturn(List.of(link.dis, link.dis));
        assertTrue(link.read().contains("duplicado"));
        when(link.gatt.getServices()).thenReturn(List.of());
        assertTrue(link.read().contains("ausente"));
        verify(link.gatt, times(3)).getServices();
        verifyNoMoreInteractions(link.gatt);
    }

    @Test public void permissionFailureStopsAndDoesNotRetry() {
        Link link = new Link();
        BluetoothGattCharacteristic first = link.field(GattCharacteristic.CHARACTERISTIC_MODEL_NUMBER_STRING, 2);
        BluetoothGattCharacteristic second = link.field(GattCharacteristic.CHARACTERISTIC_MANUFACTURER_NAME_STRING, 2);
        when(link.dis.getCharacteristics()).thenReturn(List.of(first, second));
        when(link.gatt.readCharacteristic(first)).thenAnswer(i -> {
            link.probe.receive(link.gatt, first, new byte[]{65}, 5);
            return true;
        });
        assertTrue(link.read().contains("rechazada (5)"));
        verify(link.gatt).getServices();
        verify(link.gatt).readCharacteristic(first);
        verifyNoMoreInteractions(link.gatt);
    }

    @Test public void cancelAndDisconnectDoNotReadOrReconnect() {
        Link link = new Link();
        link.probe.read(link.gatt, () -> false, Long.MAX_VALUE);
        link.probe.close();
        link.read();
        verifyNoInteractions(link.gatt);
    }

    @Test public void disconnectInFlightDropsLateValueAndSkipsNextField() {
        Link link = new Link();
        BluetoothGattCharacteristic first = link.field(GattCharacteristic.CHARACTERISTIC_MODEL_NUMBER_STRING, 2);
        BluetoothGattCharacteristic next = link.field(GattCharacteristic.CHARACTERISTIC_HARDWARE_REVISION_STRING, 2);
        when(link.dis.getCharacteristics()).thenReturn(List.of(first, next));
        when(link.gatt.readCharacteristic(first)).thenAnswer(i -> {
            link.probe.close();
            return true;
        });
        assertTrue(link.read().contains("desconectado"));
        assertFalse(link.probe.receive(link.gatt, first, "RMW2501".getBytes(StandardCharsets.UTF_8), 0));
        verify(link.gatt).getServices();
        verify(link.gatt).readCharacteristic(first);
        verifyNoMoreInteractions(link.gatt);
    }

    @Test public void timeoutCannotLeakIntoAnotherRead() {
        Link link = new Link();
        BluetoothGattCharacteristic model = link.field(GattCharacteristic.CHARACTERISTIC_MODEL_NUMBER_STRING, 2);
        when(link.dis.getCharacteristics()).thenReturn(List.of(model));
        when(link.gatt.readCharacteristic(model)).thenReturn(true);
        assertTrue(link.probe.read(link.gatt, () -> true, android.os.SystemClock.elapsedRealtime() + 100)
                .contains("sin respuesta"));
        assertFalse(link.probe.receive(link.gatt, model, new byte[0], 0));
        assertTrue(link.read().contains("no disponible"));
        verify(link.gatt).getServices();
        verify(link.gatt).readCharacteristic(model);
        verifyNoMoreInteractions(link.gatt);
    }

    @Test public void privateLabelsStayOutOfReportAndUseSameTwoReads() {
        Link link = new Link();
        WatchHardwareLocal local = new WatchHardwareLocal();
        BluetoothGattCharacteristic model = link.field(GattCharacteristic.CHARACTERISTIC_MODEL_NUMBER_STRING, 2);
        BluetoothGattCharacteristic maker = link.field(GattCharacteristic.CHARACTERISTIC_MANUFACTURER_NAME_STRING, 2);
        when(link.dis.getCharacteristics()).thenReturn(List.of(model, maker));
        when(link.gatt.readCharacteristic(model)).thenAnswer(i -> link.probe.receive(link.gatt,
                model, "Test Watch (Model 7)\0".getBytes(StandardCharsets.UTF_8), 0));
        when(link.gatt.readCharacteristic(maker)).thenAnswer(i -> link.probe.receive(link.gatt,
                maker, "Test 智能技术".getBytes(StandardCharsets.UTF_8), 0));
        String report = info.report(link.probe.read(link.gatt, () -> true, Long.MAX_VALUE, local), null);
        assertTrue(report.contains("omitido por privacidad"));
        assertFalse(report.contains("Test Watch"));
        assertFalse(report.contains("智能技术"));
        String text = local.take();
        assertTrue(text.contains("Test Watch (Model 7)"));
        assertTrue(text.contains("Test 智能技术"));
        assertNull(local.take());
        local.accept(0x2a24, BASIC);
        assertFalse(local.available());
        verify(link.gatt).getServices();
        verify(link.gatt).readCharacteristic(model);
        verify(link.gatt).readCharacteristic(maker);
        verifyNoMoreInteractions(link.gatt);
    }

    @Test public void privateViewBlocksIdentifiersAndOtherCharacteristics() {
        for (String text : new String[]{"aa:bb:cc:dd:ee:ff", "AA-BB-CC-DD-EE-FF", "AABBCCDDEEFF",
                "123456789", "SN 1234", "S/N abc", "Test\nWatch", "A\u202eB", "person@example.org"}) {
            WatchHardwareLocal local = new WatchHardwareLocal();
            local.accept(0x2a25, "Serial".getBytes(StandardCharsets.UTF_8));
            assertFalse(local.available());
            local.accept(0x2a29, text.getBytes(StandardCharsets.UTF_8));
            assertTrue(local.take().contains("formato protegido"));
        }
        WatchHardwareLocal local = new WatchHardwareLocal();
        local.accept(0x2a24, new byte[]{(byte) 0xff});
        local.accept(0x2a29, new byte[97]);
        String text = local.take();
        assertTrue(text.contains("formato protegido"));
        assertTrue(text.contains("valor largo oculto"));
    }

    @Test public void failedReadDoesNotPopulatePrivateView() {
        Link link = new Link();
        WatchHardwareLocal local = new WatchHardwareLocal();
        BluetoothGattCharacteristic model = link.field(GattCharacteristic.CHARACTERISTIC_MODEL_NUMBER_STRING, 2);
        when(link.dis.getCharacteristics()).thenReturn(List.of(model));
        when(link.gatt.readCharacteristic(model)).thenAnswer(i ->
                link.probe.receive(link.gatt, model, "invalid".getBytes(StandardCharsets.UTF_8), 5));
        assertTrue(link.probe.read(link.gatt, () -> true, Long.MAX_VALUE, local).contains("rechazada"));
        assertFalse(local.available());
    }
}
