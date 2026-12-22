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

    @Test public void repeatedPicksNeverChangeThePhotoOrRenewTheOriginalDeadline() {
        ExpandSlots<String> slots = new ExpandSlots<>();
        slots.remember(-11, 11, "first", true, 0, ExpandSlots.TTL);
        slots.remember(-12, 11, "second", false, 10, ExpandSlots.TTL);
        for (int id : new int[]{0, 11, 12, -1, -13}) assertNull(slots.lookup(id, 3, 3, 100));
        for (int slot : new int[]{0, 1, 2, 4, 11, 255}) assertNull(slots.lookup(-11, slot, 3, 100));
        assertEquals("first", slots.lookup(-11, 3, 3, 101).image());
        assertEquals("second", slots.lookup(-12, 3, 3, 102).image());
        assertEquals("first", slots.lookup(-11, 3, 3, 86399999).image());
        assertNull(slots.lookup(-11, 3, 3, 86400000));
        assertEquals("second", slots.lookup(-12, 3, 3, 86400000).image());
        assertNull(slots.lookup(-12, 3, 3, 86400010));
    }

    @Test public void replacementCannotExtendLifetimeOrBypassRevocationOrEviction() {
        ExpandSlots<String> slots = new ExpandSlots<>();
        slots.remember(-1, 1, "one", true, 0, 100);
        var one = slots.lookup(-1,1,1,1);
        assertTrue(slots.replaceNotice(-1,one,-2,2));
        assertSame(one, slots.lookup(-2,1,1,3));
        assertTrue(slots.replaceNotice(-2,one,-3,4));
        assertNull(slots.lookup(-2,1,1,5));
        assertSame(one,slots.lookup(-1,1,1,6));
        assertEquals(1,slots.size(7));
        assertFalse(slots.replaceNotice(-3,one,-4,100));
        assertNull(slots.lookup(-3,1,1,100));
        for(int i=1;i<=31;i++){
            slots.remember(-i,i,"image",true,101,500);
            assertTrue(slots.replaceNotice(-i,slots.lookup(-i,1,1,102),-100-i,102));
        }
        assertNull(slots.lookup(-101,1,1,103));
        assertNotNull(slots.lookup(-102,1,1,103));
        slots.forget(2);
        assertNull(slots.lookup(-102,1,1,104));
        slots.clear();
        assertNull(slots.lookup(-103,1,1,105));
    }

    @Test public void thirtyFirstEvictsOldestEvenIfJustViewed() {
        ExpandSlots<String> slots = new ExpandSlots<>();
        for (int i=1; i<=30; i++) slots.remember(-i, i, "fixture"+i, true, i, ExpandSlots.TTL);
        assertEquals(30, slots.size(31));
        assertNotNull(slots.lookup(-1, 1, 1, 32));
        slots.remember(-31, 31, "fixture31", true, 33, ExpandSlots.TTL);
        assertNull(slots.lookup(-1, 1, 1, 34));
        assertEquals(30, slots.size(34));
        for (int i=2; i<=31; i++) assertEquals("fixture"+i, slots.lookup(-i, 1, 1, 35).image());
    }

    @Test public void dismissalAndExpiryDuringEncodingInvalidateOnlyTheCorrectEntries() {
        ExpandSlots<String> slots = new ExpandSlots<>();
        slots.remember(-1, 8, "a", true, 0, ExpandSlots.TTL);
        slots.remember(-2, 8, "b", true, 0, ExpandSlots.TTL);
        slots.remember(-3, 9, "c", true, 0, 3600000);
        var first = slots.lookup(-1,1,1,20);
        var third = slots.lookup(-3,1,1,20);
        slots.forget(8);
        assertFalse(slots.valid(-1,first,30));
        assertNull(slots.lookup(-2,1,1,30));
        assertTrue(slots.valid(-3,third,3599999));
        assertFalse(slots.valid(-3,third,3600000));
        assertEquals(0,slots.size(3600000));
        assertThrows(IllegalArgumentException.class,
                () -> slots.remember(-4, 4, "d", false, 5, ExpandSlots.TTL+1));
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
