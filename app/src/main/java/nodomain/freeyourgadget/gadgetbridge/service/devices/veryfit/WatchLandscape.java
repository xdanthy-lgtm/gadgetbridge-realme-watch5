// SPDX-License-Identifier: AGPL-3.0-or-later
package nodomain.freeyourgadget.gadgetbridge.service.devices.veryfit;

import java.util.UUID;

/** A one-use invitation, scoped to one connection. No message, reply slot or media URI. */
final class WatchLandscape {
    static final String CHANNEL = "watch5_fixture_9";
    static final int TIMEOUT_MS = 60_000;
    private String token;
    private long until;
    private boolean allowFind;
    private long ignoreStopUntil;

    synchronized String arm(long now, boolean fromWatch) {
        token = UUID.randomUUID().toString();
        until = now + TIMEOUT_MS;
        allowFind = fromWatch;
        return token;
    }

    synchronized void reset() {
        token = null;
        ignoreStopUntil = 0;
    }

    synchronized void cancel() {
        token = null;
    }

    synchronized boolean expire(String candidate) {
        if (token == null || !token.equals(candidate)) return false;
        token = null;
        return true;
    }

    synchronized boolean take(String candidate, long now) {
        return now < until && expire(candidate);
    }

    enum Find { NORMAL, EXPAND, STOP }

    /** Only the documented Find Phone start, once, after explicit opt-in. Never a media key. */
    synchronized Find find(byte[] payload, long now) {
        if (payload.length != 2 || payload[1] != 0x0f) return Find.NORMAL;
        if (payload[0] == 1 && now < ignoreStopUntil) {
            ignoreStopUntil = 0;
            return Find.STOP;
        }
        if (payload[0] != 0) return Find.NORMAL;
        ignoreStopUntil = 0;
        if (!allowFind || !take(token, now)) return Find.NORMAL;
        ignoreStopUntil = now + TIMEOUT_MS;
        return Find.EXPAND;
    }

    // Normal listener ids on Watch 5 are positive. Never resolve a demo id in the reply map,
    // even after a process restart, an eviction or the receipt of a delayed watch packet.
    static int wireId(int id) {
        return id | Integer.MIN_VALUE;
    }

    static boolean reservedLabel(String text) {
        if (text == null) return false;
        String label = text.replaceAll("[^\\p{L}\\p{N}]", "");
        return "ampliar".equalsIgnoreCase(label) || "verimagen".equalsIgnoreCase(label);
    }
}
