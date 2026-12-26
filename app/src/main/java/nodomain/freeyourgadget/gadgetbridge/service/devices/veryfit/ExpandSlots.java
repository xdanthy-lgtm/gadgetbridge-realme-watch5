// SPDX-License-Identifier: AGPL-3.0-or-later
package nodomain.freeyourgadget.gadgetbridge.service.devices.veryfit;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static nodomain.freeyourgadget.gadgetbridge.devices.veryfit.VeryFitConstants.REPLY_SLOTS;

/** A watch reports numbers, never the chosen text. Never silently move a reserved slot. */
final class ExpandSlots<T> {
    static final String LABEL = "Ampliar";
    static final int LIMIT = 30;
    static final long TTL = 24 * 60 * 60 * 1000L;
    record Plan(int slot, List<String> replies) {}
    record Entry<T>(int notification, T image, boolean demo, long until) {}
    private final Map<Integer, Entry<T>> entries = new LinkedHashMap<>();

    // A replacement notice shares its original entry, including expiry and FIFO position.
    private final Map<Integer, Entry<T>> replacements = new LinkedHashMap<>();

    static Plan plan(List<String> configured, int pinned) {
        if (pinned < 0 || pinned > REPLY_SLOTS || configured.size() > REPLY_SLOTS) return null;
        List<String> list = new ArrayList<>(configured);
        int existing = 0;
        for (int i = 0; i < list.size(); i++) {
            String text = list.get(i);
            if (text == null || text.trim().isEmpty()) return null;
            if (WatchLandscape.reservedLabel(text)) {
                if (existing != 0 || !LABEL.equalsIgnoreCase(text.trim())) return null;
                existing = i + 1;
                list.set(i, LABEL);
            }
        }
        int slot = existing != 0 ? existing : list.size() + 1;
        if (slot > REPLY_SLOTS || (pinned != 0 && pinned != slot)) return null;
        if (existing == 0) list.add(LABEL);
        return new Plan(slot, list);
    }

    // A single Android notification can yield several independent watch notifications.
    // Expiry and eviction use arrival time. Looking at a photo never renews its lifetime.
    synchronized void remember(int wire, int id, T image, boolean demo, long now, long lifetime) {
        if (wire >= 0 || id <= 0 || image == null || lifetime < 1 || lifetime > TTL || entries.containsKey(wire))
            throw new IllegalArgumentException();
        prune(now);
        if (replacements.containsKey(wire)) throw new IllegalArgumentException();
        if (entries.size() >= LIMIT) {
            Entry<T> oldest = entries.remove(entries.keySet().iterator().next());
            replacements.values().removeIf(entry -> entry == oldest);
        }
        entries.put(wire, new Entry<>(id, image, demo, now + lifetime));
    }

    synchronized Entry<T> lookup(int wire, int slot, int pinned, long now) {
        if (wire >= 0 || pinned < 1 || pinned > REPLY_SLOTS || slot != pinned) return null;
        prune(now);
        return entries.getOrDefault(wire, replacements.get(wire));
    }

    synchronized boolean replaceNotice(int wire, Entry<T> entry, int next, long now) {
        if (!valid(wire, entry, now) || next >= 0 || entries.containsKey(next) || replacements.containsKey(next))
            return false;
        replacements.values().removeIf(old -> old == entry);
        replacements.put(next, entry);
        return true;
    }

    synchronized boolean valid(int wire, Entry<T> expected, long now) {
        return expected != null && entries.getOrDefault(wire, replacements.get(wire)) == expected && now < expected.until();
    }

    synchronized boolean contains(java.util.function.Predicate<T> predicate, long now) {
        prune(now);
        for (Entry<T> e : entries.values()) if (predicate.test(e.image())) return true;
        return false;
    }

    synchronized void forEachImage(java.util.function.Consumer<T> visit, long now) {
        prune(now);
        for (Entry<T> entry : entries.values()) visit.accept(entry.image());
    }

    synchronized int size(long now) {
        prune(now);
        return entries.size();
    }

    synchronized long prune(long now) {
        replacements.values().removeIf(e -> now >= e.until());
        entries.values().removeIf(e -> now >= e.until());
        long next = Long.MAX_VALUE;
        for (Entry<T> e : entries.values()) next = Math.min(next, e.until());
        return next;
    }

    synchronized void forget(int id) {
        entries.values().removeIf(e -> e.notification() == id);
        replacements.values().removeIf(e -> e.notification() == id);
    }
    synchronized void clear() {
        entries.clear();
        replacements.clear();
    }
}
