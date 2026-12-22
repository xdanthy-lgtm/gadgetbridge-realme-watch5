// SPDX-License-Identifier: AGPL-3.0-or-later
package nodomain.freeyourgadget.gadgetbridge.service.devices.veryfit;

/** One PCM16 mono stream. Time is monotonic, all positions are bytes, never frames. */
final class VoiceStream {
    static final int RATE = 48000;
    static final int BYTES_PER_MS = RATE * 2 / 1000;
    static final int BLOCK = BYTES_PER_MS * 20;
    enum Result { WAIT, START, PLAYING, FINISHED, LOST, STALLED, INVALID }
    interface Sink { int write(byte[] data, int offset, int length); }

    private final byte[] pcm, silence = new byte[BLOCK];
    private final int start;
    private int offset, written, head, first = -1, initialHead;
    private long stable = -1, lastProgress, lastTick = -1;
    private Result terminal;

    VoiceStream(byte[] pcm, int position) {
        if (pcm.length == 0 || (pcm.length & 1) != 0 || position < 0 || (position & 1) != 0)
            throw new IllegalArgumentException();
        this.pcm = pcm;
        start = offset = position >= pcm.length ? 0 : position;
    }

    boolean matched() { return stable >= 0; }
    boolean started() { return first >= 0; }
    int position() { return started() ? start + Math.max(0, head - first) : start; }

    // A paused or removed device may report a reset head. Never rewind or infer
    // consumption from a write acknowledgement.
    boolean observe(int played) {
        if (played < head || played > written || (played & 1) != 0) return false;
        head = played;
        return true;
    }

    Result tick(long ms, boolean routed, int played, Sink sink) {
        if (terminal != null) return terminal;
        if (ms < lastTick || ms < 0) return terminal = Result.INVALID;
        lastTick = ms;
        if (matched() && !routed || !matched() && ms >= 8000) return terminal = Result.LOST;
        int previous = head;
        if (!observe(played)) return terminal = Result.INVALID;
        if (routed && !matched()) {
            stable = lastProgress = ms;
            initialHead = head;
        }
        if (head > previous) lastProgress = ms;
        if (offset == pcm.length && head == written) return terminal = Result.FINISHED;
        if (matched() && ms - lastProgress >= 2000) return terminal = Result.STALLED;
        boolean ready = matched() && ms - stable >= 1500 && head > initialHead && ms - lastProgress < 100;
        if (started() && !ready || offset == pcm.length) return Result.WAIT;
        // Feed silence until the track is actually advancing. Allow a larger startup
        // threshold for the platform, then bound pending audio to two blocks.
        int size = ready ? Math.min(Math.min(BLOCK, pcm.length - offset), 2 * BLOCK - (written - head)) : BLOCK;
        if (size <= 0) return Result.WAIT;
        int n = sink.write(ready ? pcm : silence, ready ? offset : 0, size);
        if (n < 0 || n > size || (n & 1) != 0) return terminal = Result.INVALID;
        if (n == 0) return Result.WAIT;
        written += n;
        if (!ready) return Result.WAIT;
        offset += n;
        if (started()) return Result.PLAYING;
        first = written - n;
        return Result.START;
    }
}
