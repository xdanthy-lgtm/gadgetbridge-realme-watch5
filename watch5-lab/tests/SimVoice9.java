// SPDX-License-Identifier: AGPL-3.0-or-later
package nodomain.freeyourgadget.gadgetbridge.service.devices.veryfit;

import java.util.Random;
import static nodomain.freeyourgadget.gadgetbridge.service.devices.veryfit.VoiceStream.Result.*;

/** Offline virtual playback head. Uses the production stream, never an audio device. */
public final class SimVoice9 implements VoiceStream.Sink {
    private final Random random;
    private final byte[] tone;
    private final int capacity, routeAt;
    private int ms, accepted, played, silence, source;
    private boolean audio;
    private static long partial, blocked, steps;

    private SimVoice9(byte[] tone, int seed, int start) {
        this.tone = tone;
        random = new Random(seed);
        source = start;
        capacity = 2 * (2880 + random.nextInt(8000));
        routeAt = random.nextInt(2500);
    }

    static void check(boolean ok) {
        if (!ok) throw new AssertionError();
    }

    public int write(byte[] data, int offset, int length) {
        int n = Math.min(length, capacity - (accepted - played));
        if (random.nextInt(10) == 0) n = 0;
        else if (random.nextBoolean()) n = 2 * random.nextInt(n / 2 + 1);
        if (n == 0) blocked++;
        else if (n < length) partial++;
        if (data == tone) {
            check(ms >= routeAt + 1500 && offset == source && played > 0);
            check(accepted + n - played <= 2 * VoiceStream.BLOCK);
            source += n;
            audio |= n > 0;
        } else {
            check(!audio);
            for (int i = 0; i < n; i++) check(data[offset + i] == 0);
            silence += n;
        }
        accepted += n;
        return n;
    }

    int run(int cut, boolean disconnect) {
        int start = source;
        VoiceStream stream = new VoiceStream(tone, start);
        while (ms < 135000) {
            int delay = 4 + random.nextInt(13);
            ms += delay;
            played = Math.min(accepted, played + delay * 96);
            int consumed = start + Math.max(0, played - silence);
            boolean drop = disconnect && consumed >= cut;
            int before = accepted;
            var result = stream.tick(ms, !drop && ms >= routeAt, played, this);
            steps++;
            if (drop) {
                check(result == LOST && before == accepted);
                check(stream.tick(ms + 100, true, played, this) == LOST && before == accepted);
                stream.observe(played); // final head read after pausing
            }
            check(stream.position() == consumed);
            if (consumed >= cut && cut < tone.length) {
                check(!stream.observe(0) && stream.position() == consumed);
                return consumed;
            }
            if (result == FINISHED) {
                check(played == accepted && consumed == tone.length && source == tone.length);
                return consumed;
            }
            check(result == START || result == PLAYING || result == WAIT);
        }
        throw new AssertionError("timeout");
    }

    public static void main(String[] args) throws Exception {
        byte[] tone = System.in.readAllBytes();
        int seconds = Integer.parseInt(args[0]);
        check(tone.length == seconds * 96000);
        // Drop the route at every millisecond of the warmup, including 845 and 859.
        // A return of the same device cannot revive a terminal stream.
        for (int drop = 1; drop <= 1500; drop++) {
            var guard = new VoiceStream(tone, 0);
            VoiceStream.Sink quiet = (data, offset, length) -> {
                check(data != tone);
                return 960;
            };
            for (int ms = 0; ms < drop; ms += 10)
                check(guard.tick(ms, true, ms * 96, quiet) == WAIT);
            check(guard.tick(drop, false, drop * 96, quiet) == LOST);
            check(guard.tick(drop + 3000, true, drop * 96, quiet) == LOST);
            check(guard.position() == 0);
        }
        System.out.println("Early route loss: 1500/1500 stopped before PCM");
        for (int seed = 0; seed < 100; seed++) {
            int pos = new SimVoice9(tone,seed,0).run(tone.length,false);
            check(pos == tone.length);
            int cut = 9600 + new Random(seed * 7919L).nextInt(tone.length - 19200);
            int resume = new SimVoice9(tone,seed + 100,0).run(cut,seed % 2 == 0);
            check(resume >= cut && resume < tone.length);
            check(new SimVoice9(tone,seed + 200,resume).run(tone.length,false) == tone.length);
        }
        System.out.printf("%ds: 100 full, 50 pause, 50 disconnect, 100 explicit resumes; ticks=%d partial=%d zero=%d%n",
                seconds,steps,partial,blocked);
    }
}
