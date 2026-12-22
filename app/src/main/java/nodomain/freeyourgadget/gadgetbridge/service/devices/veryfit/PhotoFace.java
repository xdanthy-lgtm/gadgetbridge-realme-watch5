// SPDX-License-Identifier: AGPL-3.0-or-later
package nodomain.freeyourgadget.gadgetbridge.service.devices.veryfit;

import java.io.ByteArrayOutputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.Arrays;

import nodomain.freeyourgadget.gadgetbridge.devices.veryfit.VeryFitPacker;

/** Reuse the verified GTX10 layout. Only the last two RAW image members are replaced.
 * Format reference: watch5-lab/iwf/iwf.py and iwf_pic.py (MIT, see that directory). */
final class PhotoFace {
    static final int MAX_SIZE = 420000;
    final byte[] packed;
    final int size;

    PhotoFace(byte[] raw) {
        if (raw.length < 100 || raw.length > MAX_SIZE) throw new IllegalArgumentException();
        size = raw.length;
        packed = VeryFitPacker.pack(raw);
        if (!Arrays.equals(raw, VeryFitPacker.unpack(packed))) throw new IllegalArgumentException();
    }

    static PhotoFace build(byte[] template, int[] preview, int[] full) {
        ByteBuffer directory = ByteBuffer.wrap(template).order(ByteOrder.LITTLE_ENDIAN);
        if (directory.getInt(0) != 0x00667769 || directory.getShort(4) != 1 || directory.getShort(6) != 4)
            throw new IllegalArgumentException();
        int first = 8 + 2 * 40 + 32;
        int offset = directory.getInt(first);
        if (offset < 168 || offset >= template.length) throw new IllegalArgumentException();
        byte[] small = picture(156, 180, preview);
        byte[] large = picture(390, 450, full);
        ByteBuffer file = ByteBuffer.allocate(offset + small.length + large.length).order(ByteOrder.LITTLE_ENDIAN);
        file.put(template, 0, offset).put(small).put(large);
        file.putInt(first + 4, small.length);
        file.putInt(first + 40, offset + small.length);
        file.putInt(first + 44, large.length);
        return new PhotoFace(file.array());
    }

    private static byte[] picture(int width, int height, int[] pixels) {
        if (pixels.length != width * height) throw new IllegalArgumentException();
        ByteBuffer rgb = ByteBuffer.allocate(pixels.length * 2).order(ByteOrder.LITTLE_ENDIAN);
        for (int p : pixels) {
            rgb.putShort((short) (((p >>> 8) & 0xf800) | ((p >>> 5) & 0x07e0) | ((p >>> 3) & 31)));
        }
        byte[] data = lz4(rgb.array());
        return ByteBuffer.allocate(16 + data.length).order(ByteOrder.LITTLE_ENDIAN)
                .putInt(0x00574152).putShort((short) width).putShort((short) height)
                .putInt(133).putInt(0).put(data).array();
    }

    private static void extension(ByteArrayOutputStream out, int count) {
        if (count < 15) return;
        count -= 15;
        while (count >= 255) { out.write(255); count -= 255; }
        out.write(count);
    }

    // One raw LZ4 block per RGB565 plane. Keep the last five bytes literal.
    static byte[] lz4(byte[] data) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        int[] seen = new int[65536];
        Arrays.fill(seen, -1);
        ByteBuffer input = ByteBuffer.wrap(data);
        int anchor = 0;
        for (int at = 0; at <= data.length - 12;) {
            int word = input.getInt(at);
            int hash = (word * 0x9e3779b1) >>> 16;
            int previous = seen[hash];
            seen[hash] = at;
            int distance = at - previous;
            if (previous < 0 || distance > 65535 || word != input.getInt(previous)) {
                at++;
                continue;
            }
            int length = 4;
            int limit = Math.min(65535, data.length - at - 5);
            while (length < limit && data[previous + length] == data[at + length]) length++;
            int literals = at - anchor;
            out.write((Math.min(literals, 15) << 4) | Math.min(length - 4, 15));
            extension(out, literals);
            out.write(data, anchor, literals);
            out.write(distance);
            out.write(distance >>> 8);
            extension(out, length - 4);
            anchor = at += length;
        }
        int tail = data.length - anchor;
        out.write(Math.min(tail, 15) << 4);
        extension(out, tail);
        out.write(data, anchor, tail);
        return out.toByteArray();
    }
}
