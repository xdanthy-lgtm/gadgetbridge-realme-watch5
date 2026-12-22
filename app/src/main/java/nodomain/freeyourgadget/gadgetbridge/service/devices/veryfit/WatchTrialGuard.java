// SPDX-License-Identifier: AGPL-3.0-or-later
package nodomain.freeyourgadget.gadgetbridge.service.devices.veryfit;
import java.util.Set;
final class WatchTrialGuard {
    static boolean validBase(Set<String> names, String original) {
        if (original == null || names.isEmpty() || !names.contains(original)) return false;
        for (String name : names) {
            if (!name.matches("(cw[1-9]|static_[1-9][0-9]{0,2})[.]iwf")) return false;
        }
        return true;
    }

    static String next(Set<String> names) {
        int i = names.size() + 1;
        while (names.contains("static_" + i + ".iwf")) i++;
        return "static_" + i + ".iwf";
    }

    static boolean expected(Set<String> names, int n, String active, Set<String> base, String copy) {
        if (n != names.size() || !names.contains(active) || !names.containsAll(base)
                || base.contains(copy) || !next(base).equals(copy)) return false;
        return n == base.size() + (names.contains(copy) ? 1 : 0);
    }

    static boolean canRemove(Set<String> names, int n, String active, String receipt,
                             String original, Set<String> base, String copy) {
        return validBase(base, original) && expected(names, n, active, base, copy)
                && names.contains(copy) && original.equals(active) && "ack".equals(receipt);
    }
}
