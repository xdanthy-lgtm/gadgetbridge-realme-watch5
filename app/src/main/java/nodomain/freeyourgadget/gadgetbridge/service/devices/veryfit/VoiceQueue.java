// SPDX-License-Identifier: AGPL-3.0-or-later
package nodomain.freeyourgadget.gadgetbridge.service.devices.veryfit;

import java.util.ArrayList;
import java.util.LinkedHashSet;

/** Newest first. The selection is pinned while controlling a note, including during decode. */
final class VoiceQueue {
    private final ArrayList<VoiceNote> notes = new ArrayList<>();
    private final LinkedHashSet<VoiceNote.Attachment> seen = new LinkedHashSet<>();
    private int limit = 5;
    private VoiceNote selected;
    private long invite, stopUntil;
    private volatile long controls;

    synchronized VoiceNote selected() { return selected; }
    int count() { return notes.size(); }

    synchronized void limit(int value) {
        limit = value == 3 || value == 10 ? value : 5;
        while (notes.size() > limit) {
            int last = notes.size() - 1;
            notes.remove(notes.get(last) == selected ? last - 1 : last);
        }
    }

    synchronized boolean add(VoiceNote note, long now, boolean offerFind) {
        if (!seen.add(note.source)) return false;
        if (seen.size() > 64) seen.remove(seen.iterator().next());
        notes.add(0, note);
        if (!active(now)) {
            selected = note;
            invite = offerFind ? now + 60000 : 0;
        }
        limit(limit);
        return true;
    }

    synchronized boolean invited(long now) { return now < invite; }
    long remaining(long now) { return Math.max(0, controls - now); }
    boolean active(long now) { return now < controls; }
    // Also true between the deadline and the callback returning the display to music.
    boolean ownsDisplay() { return controls != 0; }

    synchronized void arm(long now) {
        invite = 0;
        if (selected != null) controls = now + 180000;
    }

    void move(boolean previous) {
        if (selected == null) return;
        int index = notes.indexOf(selected) + (previous ? 1 : -1);
        selected = notes.get(Math.max(0, Math.min(index, notes.size() - 1)));
    }

    enum Find { NORMAL, PLAY, STOP }
    synchronized Find find(byte[] data, long now) {
        if (data.length != 2 || data[1] != 15) return Find.NORMAL;
        if (data[0] == 1 && now < stopUntil) {
            stopUntil = 0;
            return Find.STOP;
        }
        if (data[0] != 0) return Find.NORMAL;
        stopUntil = 0;
        if (!invited(now)) return Find.NORMAL;
        arm(now);
        stopUntil = now + 60000;
        return Find.PLAY;
    }

    synchronized void cancelInvite() { invite = 0; }
    synchronized void leave() { invite = controls = stopUntil = 0; }
    synchronized void clear() {
        leave();
        notes.clear();
        seen.clear();
        selected = null;
    }
}
