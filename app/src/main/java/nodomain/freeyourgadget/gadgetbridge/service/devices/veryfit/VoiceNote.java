// SPDX-License-Identifier: AGPL-3.0-or-later
package nodomain.freeyourgadget.gadgetbridge.service.devices.veryfit;

import android.app.Notification;
import androidx.core.app.Person;
import androidx.core.app.NotificationCompat;
import android.media.MediaCodec;
import android.media.MediaDataSource;
import android.media.MediaExtractor;
import android.media.MediaFormat;
import android.net.Uri;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicBoolean;

/** Only the last incoming message can provide the sender AND the URI. No folder heuristic. */
final class VoiceNote {
    record Attachment(String key, long timestamp, String sender, Uri uri) {}

    static Attachment extract(String key, Notification n) {
        if (key == null || key.isEmpty() || n.visibility == Notification.VISIBILITY_SECRET ||
                (n.flags & Notification.FLAG_GROUP_SUMMARY) != 0) return null;
        NotificationCompat.MessagingStyle style = NotificationCompat.MessagingStyle.extractMessagingStyleFromNotification(n);
        if (style == null) return null;
        List<NotificationCompat.MessagingStyle.Message> messages = style.getMessages();
        if (messages.isEmpty()) return null;
        NotificationCompat.MessagingStyle.Message m = messages.get(messages.size() - 1);
        Person p = m.getPerson();
        Uri uri = m.getDataUri();
        if (m.getTimestamp() <= 0 || p == null || p.getName() == null || p.getName().toString().trim().isEmpty()
                || uri == null || !"content".equals(uri.getScheme()) || uri.getAuthority() == null
                || m.getDataMimeType() == null || !m.getDataMimeType().toLowerCase(Locale.ROOT).startsWith("audio/")) {
            return null;
        }
        return new Attachment(key, m.getTimestamp(), p.getName().toString(), uri);
    }

    static final int MAX_BYTES = 2 * 1024 * 1024;
    static final int RATE = VoiceStream.RATE; // Android Opus decoder, mono PCM16
    private static final int MAX_SECONDS = 120;
    final Attachment source;
    final int seconds;
    private final byte[] ogg;
    int position;

    VoiceNote(Attachment source, byte[] ogg, int seconds) {
        this.source = source;
        this.ogg = ogg;
        this.seconds = seconds;
    }

    boolean synthetic() {
        return VoiceRoute.fixture(seconds) && "synthetic".equals(source.key())
                && ("Tono " + seconds).equals(source.sender())
                && Uri.parse("content://synthetic/voice" + seconds).equals(source.uri());
    }

    String label() {
        return source.sender() + " · " + String.format(Locale.ROOT, "%d:%02d", seconds / 60, seconds % 60);
    }

    static byte[] read(InputStream in) throws IOException {
        if (in == null) throw new IOException();
        ByteArrayOutputStream data = new ByteArrayOutputStream();
        byte[] block = new byte[8192];
        int count;
        while ((count = in.read(block)) > 0) {
            if (count > MAX_BYTES - data.size()) throw new IOException();
            data.write(block, 0, count);
        }
        return data.toByteArray();
    }

    private static MediaFormat open(MediaExtractor extractor, byte[] data) throws IOException {
        if (data.length < 4 || data[0] != 'O' || data[1] != 'g' || data[2] != 'g' || data[3] != 'S')
            throw new IOException();
        extractor.setDataSource(new MediaDataSource() {
            @Override public int readAt(long offset, byte[] buffer, int start, int count) {
                if (offset < 0 || offset >= data.length) return -1;
                int length = Math.min(count, data.length - (int) offset);
                System.arraycopy(data, (int) offset, buffer, start, length);
                return length;
            }
            @Override public long getSize() { return data.length; }
            @Override public void close() {}
        });
        if (extractor.getTrackCount() != 1) throw new IOException();
        MediaFormat format = extractor.getTrackFormat(0);
        if (!MediaFormat.MIMETYPE_AUDIO_OPUS.equals(format.getString(MediaFormat.KEY_MIME))
                || format.getInteger(MediaFormat.KEY_CHANNEL_COUNT) != 1) throw new IOException();
        extractor.selectTrack(0);
        return format;
    }

    static VoiceNote inspect(Attachment source, byte[] data) throws IOException {
        MediaExtractor extractor = new MediaExtractor();
        try {
            MediaFormat format = open(extractor, data);
            long duration = format.getLong(MediaFormat.KEY_DURATION);
            if (duration <= 0 || duration > (MAX_SECONDS + 1L) * 1000000) throw new IOException();
            return new VoiceNote(source, data, Math.max(1, Math.round(duration / 1000000f)));
        } finally {
            extractor.release();
        }
    }

    /** Decode one selected note on the worker. Never feed the platform an unguarded playback URI. */
    byte[] decode(AtomicBoolean cancelled) throws IOException {
        MediaExtractor extractor = new MediaExtractor();
        MediaCodec codec = null;
        try {
            MediaFormat format = open(extractor, ogg);
            codec = MediaCodec.createDecoderByType(MediaFormat.MIMETYPE_AUDIO_OPUS);
            codec.configure(format, null, null, 0);
            codec.start();
            MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
            byte[] pcm = new byte[2 * RATE * Math.min(MAX_SECONDS + 1, seconds + 1)];
            int size = 0;
            boolean eos = false;
            long timeout = android.os.SystemClock.elapsedRealtime() + 12000;
            while (!cancelled.get() && android.os.SystemClock.elapsedRealtime() < timeout) {
                int input = eos ? -1 : codec.dequeueInputBuffer(1000);
                if (input >= 0) {
                    ByteBuffer buffer = codec.getInputBuffer(input);
                    int count = extractor.readSampleData(buffer, 0);
                    eos = count < 0;
                    codec.queueInputBuffer(input, 0, Math.max(0, count), eos ? 0 : extractor.getSampleTime(),
                            eos ? MediaCodec.BUFFER_FLAG_END_OF_STREAM : 0);
                    if (!eos) extractor.advance();
                }
                int output = codec.dequeueOutputBuffer(info, 1000);
                if (output < 0) continue;
                if (info.size > 0) {
                    MediaFormat out = codec.getOutputFormat(output);
                    if (out.getInteger(MediaFormat.KEY_SAMPLE_RATE) != RATE ||
                            out.getInteger(MediaFormat.KEY_CHANNEL_COUNT) != 1 ||
                            out.getInteger(MediaFormat.KEY_PCM_ENCODING, 2) != android.media.AudioFormat.ENCODING_PCM_16BIT ||
                            info.size > pcm.length - size) throw new IOException();
                    codec.getOutputBuffer(output).get(pcm, size, info.size);
                    size += info.size;
                }
                codec.releaseOutputBuffer(output, false);
                if ((info.flags & MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                    if (size == 0 || size % 2 != 0) throw new IOException();
                    return Arrays.copyOf(pcm, size);
                }
            }
            throw new IOException();
        } finally {
            extractor.release();
            if (codec != null) codec.release();
        }
    }
}
