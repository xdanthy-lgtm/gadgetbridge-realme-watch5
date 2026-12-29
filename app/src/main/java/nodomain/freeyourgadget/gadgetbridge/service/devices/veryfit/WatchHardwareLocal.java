// SPDX-License-Identifier: AGPL-3.0-or-later
package nodomain.freeyourgadget.gadgetbridge.service.devices.veryfit;

import java.nio.charset.StandardCharsets;
import java.util.regex.Pattern;

/** One dialog, one optional reveal. Neither raw packets nor these strings enter the report. */
final class WatchHardwareLocal {
    private static final Pattern LABEL = Pattern.compile("[\\p{L}\\p{M}\\p{N} .,_&()+/\\-，。·]+");
    private static final Pattern IDENTIFIER = Pattern.compile(
            "(?i)(?:[a-f0-9]{2}[ ._-]?){5}[a-f0-9]{2}|(?:\\d[ ._-]?){7}|"
            + "\\b(?:s/?n|serial|imei|uuid|mac|address)[ ._-]*[a-z0-9]");
    private String model;
    private String manufacturer;
    private boolean cleared;

    synchronized void accept(int id, byte[] value) {
        if (cleared || (id != 0x2a24 && id != 0x2a29)) return;
        String label = decode(value);
        if (id == 0x2a24) model = label;
        else manufacturer = label;
    }

    private static String decode(byte[] value) {
        if (value.length == 0) return "vacío";
        if (value.length > 96) return "valor largo oculto";
        String s = new String(value, StandardCharsets.UTF_8).replaceFirst("\\x00+$", "");
        if (s.isEmpty()) return "vacío";
        if (!LABEL.matcher(s).matches() || IDENTIFIER.matcher(s).find()) {
            return "formato protegido (" + value.length + " B)";
        }
        s = s.trim();
        if (s.isEmpty() || s.equalsIgnoreCase("N/A") || s.equalsIgnoreCase("unknown")) {
            return "no declarado";
        }
        return s;
    }

    synchronized boolean available() {
        return model != null || manufacturer != null;
    }

    synchronized String take() {
        if (!available()) return null;
        String text = "Modelo (2A24)\n" + (model == null ? "sin lectura" : model)
                + "\n\nFabricante del producto (2A29)\n" + (manufacturer == null ? "sin lectura" : manufacturer)
                + "\n\nSolo en este teléfono durante 20 s. Comparte únicamente referencias de producto.";
        clear();
        return text;
    }

    synchronized void clear() {
        cleared = true;
        model = manufacturer = null;
    }
}
