// SPDX-License-Identifier: AGPL-3.0-or-later
package nodomain.freeyourgadget.gadgetbridge.service.devices.veryfit;

import android.graphics.Bitmap;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;

/** Process memory only. No Context, Bluetooth service, intent or Android notification is retained. */
final class WatchPhotoHistory {
    record Photo(Bitmap bitmap, WatchMedia.Key key, int icon) {
        Photo(Bitmap bitmap, WatchMedia.Key key) { this(bitmap, key, 0); }
    }

    static synchronized java.util.Set<Integer> protectedIcons(String address) {
        java.util.Set<Integer> icons = new java.util.HashSet<>();
        if (active != null && address != null && address.equals(active.address)) {
            active.images.forEachImage(photo -> icons.add(photo.icon()), SystemClock.elapsedRealtime());
        }
        return icons;
    }

    private static WatchPhotoHistory active;
    private static final Handler timer = new Handler(Looper.getMainLooper());
    private final String address;
    private final int slot;
    private final ExpandSlots<Photo> images = new ExpandSlots<>();
    private final Runnable sweep = this::schedule;

    private WatchPhotoHistory(String address, int slot) {
        this.address = address;
        this.slot = slot;
    }

    static synchronized WatchPhotoHistory forDevice(String address, int slot) {
        if (active == null || address == null || address.isEmpty() ||
                !address.equals(active.address) || slot != active.slot) {
            clearActive();
            active = new WatchPhotoHistory(address, slot);
        }
        active.schedule();
        return active;
    }

    static synchronized void clearActive() {
        if (active != null) {
            active.images.clear();
            timer.removeCallbacks(active.sweep);
        }
    }

    private synchronized void schedule() {
        timer.removeCallbacks(sweep);
        long now = SystemClock.elapsedRealtime();
        long next = images.prune(now);
        if (next != Long.MAX_VALUE) timer.postDelayed(sweep, next - now);
    }

    void remember(int wire, int id, Photo photo, boolean demo, long lifetime) {
        images.remember(wire, id, photo, demo, SystemClock.elapsedRealtime(), lifetime);
        schedule();
    }

    ExpandSlots.Entry<Photo> lookup(int wire, int picked) {
        return images.lookup(wire, picked, slot, SystemClock.elapsedRealtime());
    }

    boolean valid(int wire, ExpandSlots.Entry<Photo> entry) {
        return images.valid(wire, entry, SystemClock.elapsedRealtime());
    }

    boolean replaceNotice(int wire, ExpandSlots.Entry<Photo> entry, int next) {
        return images.replaceNotice(wire, entry, next, SystemClock.elapsedRealtime());
    }

    boolean contains(WatchMedia.Key key) {
        return key != null && images.contains(photo -> key.equals(photo.key()), SystemClock.elapsedRealtime());
    }

    void forget(int id) { images.forget(id); }
    int size() { return images.size(SystemClock.elapsedRealtime()); }
}
