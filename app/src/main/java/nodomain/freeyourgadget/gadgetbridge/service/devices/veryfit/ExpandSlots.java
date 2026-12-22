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
    static final long TTL = 120000;
    record Plan(int slot, List<String> replies) {}
    record Entry<T>(int notification, T image, boolean demo, long until) {}
    private final Map<Integer, Entry<T>> entries = new LinkedHashMap<>();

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

    synchronized void remember(int wire, int id, T image, boolean demo, long now) {
        if (wire >= 0 || id <= 0 || image == null) throw new IllegalArgumentException();
        forget(id);
        if (entries.size() >= 6) entries.remove(entries.keySet().iterator().next());
        entries.put(wire, new Entry<>(id, image, demo, now + TTL));
    }

    synchronized Entry<T> take(int wire, int slot, int pinned, long now) {
        if (wire >= 0 || pinned < 1 || pinned > REPLY_SLOTS || slot != pinned) return null;
        Entry<T> entry = entries.remove(wire);
        return entry != null && now < entry.until() ? entry : null;
    }

    synchronized void forget(int id) { entries.values().removeIf(e -> e.notification() == id); }
    synchronized void expire(int wire) { entries.remove(wire); }
    synchronized void clear() { entries.clear(); }
}
