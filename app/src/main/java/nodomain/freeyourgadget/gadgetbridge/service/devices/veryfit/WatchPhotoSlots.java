// SPDX-License-Identifier: AGPL-3.0-or-later
package nodomain.freeyourgadget.gadgetbridge.service.devices.veryfit;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static nodomain.freeyourgadget.gadgetbridge.devices.veryfit.VeryFitConstants.*;

/** Per watch. Persist only numeric icon IDs, oldest first. Never infer ownership from a hash alone. */
final class WatchPhotoSlots {
    // A full LIST on the 267 Pixel stopped growing at 100. This is a safety bound, not a
    // proven firmware constant. Leave room for normal apps when starting from an empty watch.
    static final int MAX_LIST = 100;
    // The IDO example derives IDs in 0..20000 and warns at 20000. This is a
    // conservative bound for NEW registrations only. Existing READY IDs need no ADD.
    static final int NEW_ID_LIMIT = 20000;
    static final int TARGET = 64;
    static final int KEEP = ExpandSlots.LIMIT;
    private static final Map<Integer, Integer> indices = new HashMap<>();
    static {
        for (int i = WatchSlots.FIRST; i < WatchSlots.END; i++) {
            int id = WatchSlots.id(i);
            indices.put(id, indices.containsKey(id) ? -1 : i);
        }
        for (int i = 0; i < WatchSlots.FIRST; i++) indices.remove(WatchSlots.id(i));
        indices.values().removeIf(index -> index < 0);
    }

    record Choice(int index, boolean overwrite) {
        int id() { return WatchSlots.id(index); }
        String name() { return WatchSlots.key(index); }
    }

    private final List<Integer> order = new ArrayList<>();
    private int cursor;
    private int ceiling = MAX_LIST;
    private final Set<Integer> rejected = new HashSet<>();

    /** A malformed or partial readback must not turn occupied entries into free slots. */
    static Map<Integer, Boolean> parse(byte[] payload) {
        if (payload.length < 5 || payload[2] != REGISTRY_LIST) return null;
        int count = payload[4] & 255;
        if (payload.length < 5 + count * REGISTRY_ENTRY_LEN) return null;
        Map<Integer, Boolean> result = new HashMap<>();
        for (int i = 0, offset = 5; i < count; i++, offset += REGISTRY_ENTRY_LEN) {
            int id = (payload[offset] & 255) | ((payload[offset + 1] & 255) << 8);
            if (result.put(id, payload[offset + 3] == APP_READY && payload[offset + 2] != 3) != null) return null;
        }
        return result;
    }

    WatchPhotoSlots(String saved, int cursor, Set<String> legacyPins, Set<Integer> ready, Set<Integer> excluded) {
        this.cursor = cursor >= WatchSlots.FIRST && cursor <= WatchSlots.END ? cursor : WatchSlots.FIRST;
        if (saved == null) {
            // v7..9.3 persisted reservations, including rejected attempts. Only import the
            // intersection with READY in the first complete read, in the old cursor's order.
            for (int i = 0; i < WatchSlots.END - WatchSlots.FIRST; i++) {
                int id = WatchSlots.id(wrap(this.cursor + i));
                if (legacyPins.contains(Integer.toString(id))) restore(id, ready, excluded);
            }
        } else {
            for (String token : saved.split(",")) {
                try { restore(Integer.parseInt(token), ready, excluded); }
                catch (NumberFormatException ignored) { /* Never claim an invalid ID. */ }
            }
        }
    }

    private static int wrap(int i) {
        return WatchSlots.FIRST + Math.floorMod(i - WatchSlots.FIRST, WatchSlots.END - WatchSlots.FIRST);
    }

    private void restore(int id, Set<Integer> ready, Set<Integer> excluded) {
        if (indices.containsKey(id) && ready.contains(id) && !excluded.contains(id) && !order.contains(id))
            order.add(id);
    }

    String save() {
        StringBuilder ids = new StringBuilder();
        for (int id : order) {
            if (ids.length() != 0) ids.append(',');
            ids.append(id);
        }
        return ids.toString();
    }

    int cursor() { return cursor; }
    int size() { return order.size(); }
    boolean owns(int id) { return order.contains(id); }

    /** A disappeared ID could later be claimed by an unrelated app. */
    boolean reconcile(Set<Integer> registered, Set<Integer> excluded) {
        return order.removeIf(id -> !registered.contains(id) || excluded.contains(id));
    }

    Choice choose(Set<Integer> registered, Set<Integer> ready, Set<Integer> excluded,
                  Set<Integer> live, boolean retry) {
        boolean room = !retry && registered.size() < ceiling;
        if (room && order.size() < TARGET) {
            Choice fresh = fresh(registered, excluded, live);
            if (fresh != null) return fresh;
        }
        // Keep the last 30 even after Android dismissal, history clearing or a process restart.
        // In addition, protect older images that still have an active Ampliar or Volver a ver ID.
        for (int i = 0; i < order.size() - KEEP; i++) {
            int id = order.get(i);
            if (registered.contains(id) && ready.contains(id) && !rejected.contains(id)
                    && !excluded.contains(id) && !live.contains(id))
                return new Choice(indices.get(id), true);
        }
        return room ? fresh(registered, excluded, live) : null;
    }

    private Choice fresh(Set<Integer> registered, Set<Integer> excluded, Set<Integer> live) {
        Set<Integer> occupied = new HashSet<>(registered);
        occupied.addAll(order);
        occupied.addAll(excluded);
        occupied.addAll(live);
        for (int i = 0; i < WatchSlots.END - WatchSlots.FIRST; i++) {
            int index = wrap(cursor + i);
            int id = WatchSlots.id(index);
            if (id < NEW_ID_LIMIT && indices.containsKey(id) && !occupied.contains(id) && !rejected.contains(id)) return new Choice(index, false);
        }
        return null;
    }

    // Do not keep trying a failing slot at the head of the queue for every new photo.
    void reject(Choice choice) { rejected.add(choice.id()); }

    // A file ACK followed by an absent new entry can also indicate a smaller firmware limit.
    void refusedAddition(int count) { ceiling = Math.min(ceiling, count); }

    boolean confirm(Choice chosen, long afterAck, long readback, Set<Integer> ready, Set<Integer> excluded) {
        int id = chosen.id();
        if (readback <= afterAck || !ready.contains(id) || excluded.contains(id)
                || !indices.containsKey(id) || chosen.overwrite() != owns(id)) return false;
        if (!chosen.overwrite()) cursor = wrap(chosen.index() + 1);
        order.remove(Integer.valueOf(id));
        order.add(id);
        return true;
    }

    boolean touch(int id) {
        if (!order.remove(Integer.valueOf(id))) return false;
        order.add(id);
        return true;
    }
}
