// SPDX-License-Identifier: AGPL-3.0-or-later
package nodomain.freeyourgadget.gadgetbridge.service.devices.veryfit;

import org.junit.Test;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

import static org.junit.Assert.*;
import static nodomain.freeyourgadget.gadgetbridge.devices.veryfit.VeryFitConstants.*;
import static nodomain.freeyourgadget.gadgetbridge.service.devices.veryfit.WatchSlots.id;

public class WatchPhotoSlotsTest {
    private static final Set<Integer> EXCLUDED = Set.of(19804, 30118, id(67));
    private final Set<Integer> registry = new HashSet<>();
    private final Set<Integer> ready = new HashSet<>();
    private final Set<String> pins = new HashSet<>();

    private WatchPhotoSlots legacy(int total, int owned) {
        for (int i = 0; i < owned; i++) registry.add(id(14 + i));
        for (int i = 0; i < 255; i++) pins.add(Integer.toString(id(i)));
        registry.addAll(EXCLUDED);
        registry.add(id(1));
        for (int i = 10000; registry.size() < total; i++) registry.add(i);
        ready.addAll(registry);
        return new WatchPhotoSlots(null, 244, pins, ready, EXCLUDED);
    }

    @Test public void migratesOnlyReadySameDeviceReservationsAndProtectsRecentSlots() {
        legacy(100, 48);
        pins.remove(Integer.toString(id(14)));
        ready.remove(id(15));
        WatchPhotoSlots slots = new WatchPhotoSlots(null, 244, pins, ready, EXCLUDED);
        assertEquals(46, slots.size());
        assertFalse(slots.owns(id(1)));
        assertFalse(slots.owns(id(67)));
        for (int i = 241; i <= 243; i++) {
            assertEquals(32642 + i - 241, id(i));
            assertFalse(slots.owns(id(i)));
        }
        assertEquals(id(17), slots.choose(registry, ready, EXCLUDED, Set.of(id(16)), false).id());
        WatchPhotoSlots other = new WatchPhotoSlots(null, 244, Set.of(), ready, EXCLUDED);
        assertNull(other.choose(registry, ready, EXCLUDED, Set.of(), false));
        assertNull(new WatchPhotoSlots("", 244, pins, ready, EXCLUDED)
                .choose(registry, ready, EXCLUDED, Set.of(), false));
    }

    @Test public void ackAloneOrStaleReadbackCannotConfirmAnOverwrite() {
        WatchPhotoSlots slots = legacy(100, 46);
        var slot = slots.choose(registry, ready, EXCLUDED, Set.of(), false);
        assertTrue(slot.overwrite());
        String before = slots.save();
        assertFalse(slots.confirm(slot, 10, 9, ready, EXCLUDED));
        assertFalse(slots.confirm(slot, 10, 10, ready, EXCLUDED));
        assertFalse(slots.confirm(slot, 10, 11, Set.of(), EXCLUDED));
        assertFalse(slots.confirm(slot, 10, 11, ready, Set.of(slot.id())));
        assertEquals(before, slots.save());
        registry.remove(slot.id());
        assertTrue(slots.reconcile(registry, EXCLUDED));
        registry.add(slot.id());
        assertFalse(slots.confirm(slot, 10, 12, ready, EXCLUDED));
        assertFalse(slots.owns(slot.id()));
    }

    @Test public void refusesIncompleteAndDuplicateListsAndAcceptsMoreThan100() {
        byte[] list = new byte[5 + 101 * REGISTRY_ENTRY_LEN];
        list[2] = REGISTRY_LIST;
        list[4] = 101;
        for (int i = 0; i < 101; i++) {
            list[5 + 4*i] = (byte)(i+1);
            list[8 + 4*i] = i == 4 ? APP_PENDING : APP_READY;
        }
        list[7] = 3; // Notifications disabled on the watch.
        var snapshot = WatchPhotoSlots.parse(list);
        assertEquals(Boolean.FALSE, snapshot.get(1));
        assertEquals(101, snapshot.size());
        assertEquals(Boolean.FALSE, snapshot.get(5));
        assertNull(WatchPhotoSlots.parse(java.util.Arrays.copyOf(list, list.length - 1)));
        list[5] = list[9];
        assertNull(WatchPhotoSlots.parse(list));
        list[2] = REGISTRY_ADD;
        assertNull(WatchPhotoSlots.parse(list));
    }

    @Test public void recoversAtSmallerLimitOnceAndNeverUsesPendingOrLiveEntries() {
        WatchPhotoSlots slots = legacy(73, 31);
        var missing = slots.choose(registry, ready, EXCLUDED, Set.of(), false);
        assertFalse(missing.overwrite());
        assertFalse(slots.confirm(missing, 5, 6, ready, EXCLUDED));
        slots.refusedAddition(registry.size());
        var reuse = slots.choose(registry, ready, EXCLUDED, Set.of(), true);
        assertTrue(reuse.overwrite());
        assertNull(slots.choose(registry, ready, EXCLUDED, Set.of(reuse.id()), false));
        ready.remove(reuse.id());
        assertNull(slots.choose(registry, ready, EXCLUDED, Set.of(), true));
        ready.add(reuse.id());
        assertTrue(slots.confirm(reuse, 6, 7, ready, EXCLUDED));
        assertTrue(slots.choose(registry, ready, EXCLUDED, Set.of(), false).overwrite());
        assertNotEquals(reuse.id(), slots.choose(registry, ready, EXCLUDED, Set.of(), false).id());
    }

    @Test public void saturatedWithoutSurplusLeavesEverythingAlone() {
        WatchPhotoSlots slots = legacy(100, 30);
        assertNull(slots.choose(registry, ready, EXCLUDED, Set.of(), false));
        assertFalse(slots.touch(19804));
        assertEquals(30, slots.size());
    }

    @Test public void rejectedSlotIsNotRetriedOnTheNextPhoto() {
        WatchPhotoSlots slots = legacy(100, 46);
        var first = slots.choose(registry, ready, EXCLUDED, Set.of(), false);
        slots.reject(first);
        var second = slots.choose(registry, ready, EXCLUDED, Set.of(), false);
        assertNotEquals(first.id(), second.id());
        assertTrue(second.overwrite());
    }

    private record Image(int chat, int number, int icon) {}

    @Test public void tenThousandFromFullRegistry() { simulate(100, 52); }
    @Test public void tenThousandFromNewRegistry() { simulate(12, 0); }

    private void simulate(int count, int own) {
        WatchPhotoSlots slots = legacy(count, own);
        Set<Integer> originals = new HashSet<>(registry);
        originals.removeIf(slots::owns);
        Map<Integer, Image> watch = new HashMap<>();
        ExpandSlots<Image> history = new ExpandSlots<>();
        int adds = 0;
        for (int n = 1; n <= 10000; n++) {
            if (n % 79 == 0) {
                slots = new WatchPhotoSlots(slots.save(), slots.cursor(), pins, ready, EXCLUDED);
            }
            Set<Integer> live = new HashSet<>();
            history.forEachImage(photo -> live.add(photo.icon()), n);
            var slot = slots.choose(registry, ready, EXCLUDED, live, false);
            assertNotNull(slot);
            int icon = slot.id();
            assertFalse(originals.contains(icon));
            assertFalse(live.contains(icon));
            assertEquals(registry.contains(icon), slot.overwrite());
            if (!slot.overwrite()) {
                assertTrue(icon < 20000);
                assertTrue(registry.size() < 100);
                registry.add(icon);
                ready.add(icon);
                adds++;
            }
            assertTrue(slots.confirm(slot, n, n+1, ready, EXCLUDED));
            Image image = new Image(n % 23, n, icon);
            watch.put(icon, image);
            history.remember(-n, n, image, false, n, ExpandSlots.TTL);
            if (n > 30) {
                assertNull(history.lookup(-(n-30), 1, 1, n));
                assertNull(history.lookup(-20000-(n-30), 1, 1, n));
            }
            if (n % 5 == 0) {
                var entry = history.lookup(-n, 1, 1, n);
                assertTrue(history.replaceNotice(-n, entry, -20000-n, n));
                assertTrue(slots.touch(icon));
            }
            for (int i = Math.max(1,n-29); i <= n; i++) {
                var entry = history.lookup(-i, 1, 1, n);
                assertEquals(i, entry.image().number());
                assertEquals(i % 23, entry.image().chat());
                assertSame(entry.image(), watch.get(entry.image().icon()));
                if (i % 5 == 0) assertSame(entry, history.lookup(-20000-i, 1, 1, n));
            }
        }
        assertEquals(count == 100 ? 0 : WatchPhotoSlots.TARGET, adds);
        assertEquals(count + adds, registry.size());
        assertTrue(registry.containsAll(originals));
    }
}
