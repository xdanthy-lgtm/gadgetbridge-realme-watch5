// SPDX-License-Identifier: AGPL-3.0-or-later
package nodomain.freeyourgadget.gadgetbridge.service.devices.veryfit;

import static org.junit.Assert.*;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Random;

import org.junit.Test;

import nodomain.freeyourgadget.gadgetbridge.devices.veryfit.VeryFitPacker;

public class WatchExpandTest {
    @Test public void appendWithoutMovingExistingSlots() {
        ExpandSlots.Plan plan = ExpandSlots.plan(List.of("Sí", "Gracias"), 0);
        assertEquals(3, plan.slot());
        assertEquals(List.of("Sí", "Gracias", "Ampliar"), plan.replies());
        assertEquals(plan, ExpandSlots.plan(plan.replies(), 3));
        assertEquals(1, ExpandSlots.plan(List.of(), 0).slot());
        assertEquals(10, ExpandSlots.plan(Collections.nCopies(9, "OK"), 0).slot());
    }

    @Test public void fullAmbiguousOrShiftedListsFailClosed() {
        assertNull(ExpandSlots.plan(Collections.nCopies(10, "OK"), 0));
        assertNull(ExpandSlots.plan(List.of("Ampliar", "ampliar"), 0));
        assertNull(ExpandSlots.plan(List.of("Ver imagen"), 0));
        assertNull(ExpandSlots.plan(List.of("Ampliar", "OK"), 2));
        assertNull(ExpandSlots.plan(List.of("OK"), 1));
        assertNull(ExpandSlots.plan(List.of(" "), 1));
    }

    @Test public void selectsExactPhotoOnceRegardlessOfArrivalOrder() {
        ExpandSlots<String> slots = new ExpandSlots<>();
        slots.remember(-11, 11, "first", true, 0);
        slots.remember(-12, 12, "second", false, 10);
        for (int id : new int[]{0, 11, 12, -1, -13}) assertNull(slots.take(id, 3, 3, 100));
        for (int slot : new int[]{0, 1, 2, 4, 11, 255}) assertNull(slots.take(-11, slot, 3, 100));
        assertEquals("first", slots.take(-11, 3, 3, 101).image());
        assertNull(slots.take(-11, 3, 3, 102));
        assertEquals("second", slots.take(-12, 3, 3, 102).image());
    }

    @Test public void expiryDismissalReplacementEvictionAndResetInvalidateTickets() {
        ExpandSlots<String> slots = new ExpandSlots<>();
        for (int i = 1; i <= 7; i++) slots.remember(-i, i, "fixture", true, 0);
        assertNull(slots.take(-1, 1, 1, 0));
        slots.forget(2);
        assertNull(slots.take(-2, 1, 1, 1));
        slots.remember(-8, 3, "updated", true, 2);
        assertNull(slots.take(-3, 1, 1, 2));
        assertNull(slots.take(-4, 1, 1, ExpandSlots.TTL));
        slots.clear();
        assertNull(slots.take(-8, 1, 1, 3));
    }

    @Test public void lz4RoundTripNoiseFlatRunsAndOverlaps() {
        Random generator = new Random(81);
        for (int size : new int[]{1, 11, 15, 270, 4096, 65536, 351000}) {
            byte[] original = new byte[size];
            for (int mode = 0; mode < 3; mode++) {
                if (mode == 1) generator.nextBytes(original);
                if (mode == 2) for (int i=0; i<size; i++) original[i]=(byte)(i % 11);
                assertArrayEquals(original, decode(PhotoFace.lz4(original), size));
            }
        }
    }

    @Test public void buildsValidTwoSizeRgb565FaceAndReversibleTransport() {
        byte[] template = ByteBuffer.allocate(170).order(ByteOrder.LITTLE_ENDIAN)
                .putInt(0x00667769).putShort((short)1).putShort((short)4).putInt(120, 168).array();
        int[] small = new int[156*180], large = new int[390*450];
        Arrays.fill(small, 0xffff0000);
        Arrays.fill(large, 0xff00ff00);
        PhotoFace face = PhotoFace.build(template, small, large);
        byte[] raw = VeryFitPacker.unpack(face.packed);
        assertEquals(face.size, raw.length);
        ByteBuffer file = ByteBuffer.wrap(raw).order(ByteOrder.LITTLE_ENDIAN);
        for (int pos : new int[]{120,160}) {
            int offset = file.getInt(pos), size = file.getInt(pos+4);
            assertEquals(0x00574152, file.getInt(offset));
            int width = file.getShort(offset+4), height = file.getShort(offset+6);
            assertEquals(pos==120 ? 156 : 390, width);
            assertEquals(pos==120 ? 180 : 450, height);
            byte[] pixels = decode(Arrays.copyOfRange(raw,offset+16,offset+size),width*height*2);
            assertEquals(pos==120 ? 0xf800 : 0x07e0, (pixels[0]&255) | (pixels[1]&255)<<8);
        }
    }

    private static byte[] decode(byte[] input, int size) {
        ByteBuffer in = ByteBuffer.wrap(input).order(ByteOrder.LITTLE_ENDIAN);
        byte[] out = new byte[size];
        int at = 0;
        while (in.hasRemaining()) {
            int token = in.get() & 255;
            int length = extend(token >>> 4, in);
            in.get(out, at, length);
            at += length;
            if (!in.hasRemaining()) break;
            int back = in.getShort() & 65535;
            assertTrue(back > 0 && back <= at);
            int match = extend(token & 15, in) + 4;
            for (int i=0; i<match; i++, at++) out[at] = out[at-back];
        }
        assertEquals(size, at);
        return out;
    }

    private static int extend(int value, ByteBuffer input) {
        if (value < 15) return value;
        int n;
        do {
            n = input.get() & 255;
            value += n;
        } while (n == 255);
        return value;
    }
}
