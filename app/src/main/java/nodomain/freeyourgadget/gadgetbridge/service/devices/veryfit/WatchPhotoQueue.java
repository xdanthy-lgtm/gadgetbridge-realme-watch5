// SPDX-License-Identifier: AGPL-3.0-or-later
package nodomain.freeyourgadget.gadgetbridge.service.devices.veryfit;

import java.util.ArrayDeque;
import java.util.List;
import java.util.function.Predicate;

import nodomain.freeyourgadget.gadgetbridge.model.NotificationSpec;

/** Main looper, one thumbnail on the VeryFit file channel at a time. */
final class WatchPhotoQueue {
    record Job(NotificationSpec spec, WatchMedia media, int fixture, int fallback, boolean localOnly) {}
    private final ArrayDeque<Job> waiting = new ArrayDeque<>();
    private Job active;

    boolean isEmpty() { return waiting.isEmpty(); }

    boolean add(Job job) {
        if (waiting.size() >= ExpandSlots.LIMIT) return false;
        waiting.addLast(job);
        return true;
    }

    private boolean pending(WatchMedia.Key key) {
        if (active != null && key.equals(active.media().key)) return true;
        for (Job job : waiting) if (key.equals(job.media().key)) return true;
        return false;
    }

    /** Keep the Android id for revocation, but never copy the parent's actions or another
     * message's caption to a photo. Each acknowledged item gets its own negative wire id. */
    int group(NotificationSpec parent, WatchMedia.Batch batch, int fixture, int fallback,
              Predicate<WatchMedia.Key> known) {
        List<WatchMedia> photos = batch.photos();
        int added = 0;
        for (int i = 0; i < photos.size(); i++) {
            WatchMedia media = photos.get(i);
            if (media.key == null || pending(media.key) || known.test(media.key)) continue;
            NotificationSpec child = new NotificationSpec(parent.getId(), parent.getWhen());
            child.setSourceAppId(parent.getSourceAppId());
            child.setSourceName(parent.getSourceName());
            child.setChannelId(parent.getChannelId());
            child.setKey(parent.getKey());
            boolean single = photos.size() == 1 && batch.lastIsPhoto() && !batch.summary();
            // The parent title may identify only the latest sender in a conversation.
            child.setTitle(single ? parent.getTitle() : fixture == 9 ? "Prueba 8.3" : "WhatsApp");
            child.setBody(single ? parent.getBody() : "Fotografía " + (i + 1) + "/" + photos.size());
            if (!add(new Job(child, media, fixture, fallback, true))) break;
            added++;
        }
        return added;
    }

    Job start() { return active = waiting.removeFirst(); }

    boolean live(NotificationSpec spec) { return active != null && active.spec() == spec; }

    Job finish() {
        Job job = active;
        active = null;
        return job;
    }

    void forget(int id) {
        waiting.removeIf(job -> job.spec().getId() == id);
        if (active != null && active.spec().getId() == id) active = null;
    }

    void clear() {
        waiting.clear();
        active = null;
    }
}
