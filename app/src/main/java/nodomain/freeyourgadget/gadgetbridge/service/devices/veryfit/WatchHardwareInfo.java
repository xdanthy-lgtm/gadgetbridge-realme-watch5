// SPDX-License-Identifier: AGPL-3.0-or-later
package nodomain.freeyourgadget.gadgetbridge.service.devices.veryfit;

import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import nodomain.freeyourgadget.gadgetbridge.devices.veryfit.VeryFitConstants;
import nodomain.freeyourgadget.gadgetbridge.devices.veryfit.VeryFitFeature;

/** One connection only. Retain interpreted fields, never the device-info frame or dial names. */
final class WatchHardwareInfo {
    private static final String UNKNOWN = "sin datos";
    private static final Pattern PREVIOUS = Pattern.compile(
            "Última consulta de esferas · ([0-9]{1,3}) de ([0-9]{1,4}) posiciones usadas · ([0-9]{1,10}) bytes disponibles");

    private String basic = "02 01 · sin respuesta en esta conexión";
    private String firmware = UNKNOWN;
    private String productPlatform;
    private int firmwareBytes;
    private String memory;
    private String base = UNKNOWN;
    private String extra = UNKNOWN;
    private String limits = UNKNOWN;

    private static int u16(byte[] data, int offset) {
        return (data[offset] & 255) | ((data[offset + 1] & 255) << 8);
    }

    private static long u32(byte[] data, int offset) {
        return u16(data, offset) | ((long) u16(data, offset + 2) << 16);
    }

    // IDOGetDeviceInfoOnly.md, protocol_device_info. Offsets EXCLUDE the 02 01 header.
    // The platform code identifies a family, never a specific CPU or memory configuration.
    private String device(byte[] p) {
        productPlatform = null;
        if ((p.length != 17 && p.length != 18) || u16(p, 0) == 0 || u16(p, 0) == 0xffff
                || (p[3] & 255) > 1 || (p[4] & 255) > 3 || (p[5] & 255) > 100
                || (p[6] & 255) > 1 || (p[7] & 255) > 1 || (p[8] & 255) > 1
                || (p[11] & 255) > 3 || (p[12] & 255) > 2 || (p[15] & 255) > 1) {
            return "02 01 · formato no verificado (" + p.length + " bytes de datos)";
        }
        int platform = p[10] & 255;
        productPlatform = u16(p, 0) + "_" + platform;
        String family = switch (platform) {
            case 0 -> "indeterminado (Nordic o campo vacío)";
            case 10 -> "Realtek 8762x";
            case 20 -> "Cypress PSoC 6";
            case 30 -> "Apollo3";
            case 40 -> "Goodix";
            case 50 -> "Nordic + Telink";
            case 60 -> "Telink + 5340";
            case 70 -> "Goodix + Freqchip";
            case 80 -> "5340";
            case 90 -> "Actions Technology (炬芯)";
            case 96 -> "JieLi";
            case 97 -> "BES";
            case 98 -> "SiFli (NOR)";
            case 99 -> "SiFli (NAND)";
            default -> "código sin identificar";
        };
        return String.format(Locale.ROOT,
                "Producto IDO (02 01) · %d / 0x%04X\nPlataforma IDO · %d (0x%02X) · %s"
                + "\nIndicador de versión adicional · %s", u16(p, 0), u16(p, 0), platform, platform,
                family, p[8] == 1 ? "sí" : "no");
    }

    private static String features(byte[] data, VeryFitFeature.Table table) {
        StringBuilder out = new StringBuilder().append(data.length).append(" B");
        for (VeryFitFeature f : VeryFitFeature.values()) {
            if (f.getTable() != table) continue;
            out.append("\n").append(f.name()).append(" · ");
            if (!f.isReportedIn(data)) out.append("?");
            else out.append(f.isSetIn(data) ? "sí" : "no");
        }
        return out.toString();
    }

    synchronized void observe(int key, byte[] data) {
        switch ((byte) key) {
            case VeryFitConstants.QUERY_DEVICE -> basic = device(data);
            case VeryFitConstants.QUERY_FIRMWARE -> {
                firmwareBytes = data.length;
                firmware = data.length < 3 ? UNKNOWN :
                        (data[0] & 255) + "." + (data[1] & 255) + "." + (data[2] & 255);
            }
            case VeryFitConstants.QUERY_FEATURES -> base =
                    (data.length >= 2 ? "Alarmas · " + (data[1] & 255) + "\n" : "")
                            + "Tabla 02 02 · " + features(data, VeryFitFeature.Table.BASE);
            case VeryFitConstants.QUERY_FEATURES_EXTRA -> extra =
                    features(data, VeryFitFeature.Table.EXTRA);
            case VeryFitConstants.QUERY_LIMITS -> limits =
                    data.length < 2 ? UNKNOWN : String.valueOf(u16(data, 0));
        }
    }

    // Only the sanitized fields observed in this connection. Length excludes the 02 EB header.
    synchronized String leopardIdentity() {
        if (productPlatform == null || firmwareBytes < 3 || firmwareBytes > 510) return null;
        return productPlatform + "_" + firmware + "_" + firmwareBytes;
    }

    synchronized void inventory(byte[] data, boolean valid) {
        memory = null;
        if (!valid || data.length < VeryFitConstants.WATCHFACE_LIST_HEADER_LEN) return;
        int count = data[VeryFitConstants.WATCHFACE_COUNT_OFFSET] & 255;
        int slots = u16(data, VeryFitConstants.WATCHFACE_SLOTS_OFFSET);
        if (slots == 0 || count > slots || data.length < VeryFitConstants.WATCHFACE_LIST_HEADER_LEN
                + count * VeryFitConstants.WATCHFACE_RECORD_LEN) return;
        long total = u32(data, VeryFitConstants.WATCHFACE_TOTAL_OFFSET);
        long used = u32(data, VeryFitConstants.WATCHFACE_USED_OFFSET);
        long free = u32(data, VeryFitConstants.WATCHFACE_FREE_OFFSET);
        if (total == 0 || total == 0xffffffffL || used > total || free > total) return;
        memory = "Esferas · último inventario de esta conexión\n" + count + "/" + slots
                + " posiciones · " + total + " B de cuota\n" + used + " B usados · " + free + " B libres"
                + (used + free == total ? "" : "\nEl desglose comunicado no suma la cuota.");
    }

    private static String historical(String previous) {
        Matcher match = PREVIOUS.matcher(previous == null ? "" : previous);
        if (!match.matches() || Integer.parseInt(match.group(1)) > Integer.parseInt(match.group(2))
                || Long.parseLong(match.group(3)) > 0xffffffffL) {
            return "Esferas · sin inventario en esta conexión";
        }
        return "Esferas · histórico global de la app, sin atribuir a esta conexión\n"
                + match.group(1) + "/" + match.group(2) + " posiciones · " + match.group(3) + " B libres";
    }

    synchronized String report(String dis, String previous) {
        return "Realme Watch 5 · v9.8 (272)\n\nVERYFIT · sesión actual\n" + basic
                + "\nSoC exacto y arquitectura · sin confirmar\nFirmware 02 EB · " + firmware
                + "\n\n" + dis + "\n\nMEMORIA\nRAM y flash físicas · sin datos verificables\n"
                + (memory == null ? historical(previous) : memory)
                + "\nLa cuota de esferas es un espacio lógico."
                + "\n\nCAPACIDADES VERYFIT\n? = dato ausente\nContactos (02 F9) · " + limits
                + "\n" + base + "\nTabla 02 07 · " + extra;
    }

    // Keep the shared report limited to product metadata. Exclude serial-like strings, addresses,
    // custom device names, control characters and any binary/text outside these formats.
    static String decode(int id, byte[] bytes) {
        if (id == 0x2a50) {
            if (bytes.length != 7 || (bytes[0] != 1 && bytes[0] != 2)) return "PnP no válido";
            return String.format(Locale.ROOT, "%s · VID %04X · PID %04X · versión %04X",
                    bytes[0] == 1 ? "Bluetooth SIG" : "USB-IF", u16(bytes, 1), u16(bytes, 3), u16(bytes, 5));
        }
        if (bytes.length == 0 || bytes.length > 64) return UNKNOWN;
        String s = new String(bytes, StandardCharsets.UTF_8).replaceFirst("\\x00+$", "").trim();
        if (s.isEmpty() || s.equalsIgnoreCase("N/A") || s.equalsIgnoreCase("unknown")) return "no declarado";
        if (id == 0x2a29 && s.matches("(?i)realme|veryfit|ido|actions technology|"
                + "shenzhen i?do intelligent technology|realme chongqing mobile telecommunications|"
                + "[a-z][a-z .&()-]{1,48}(?: co\\.?[,]? ?ltd\\.?| limited| inc\\.?)")) return s;
        if (id == 0x2a24 && s.matches("(?i)realme watch 5|[a-z]{1,6}[-_ ]?[0-9]{1,5}[a-z0-9]{0,2}")) return s;
        if (id == 0x2a27 && s.matches("(?i)(?:ATS|RTL|NRF|RMW|GTX|SF|MS)[0-9]{2,5}[a-z0-9]{0,3}"
                + "(?:[-_ ]v?[0-9]{1,3}(?:\\.[0-9]{1,3}){0,2})?|(?:rev|pcb|hw)[-_ ]?[a-z0-9]{1,3}")) return s;
        if (id >= 0x2a26 && id <= 0x2a28 && s.matches("(?i)(?:[a-z]{1,6}[0-9]{1,5}[-_ ])?"
                + "(?:hw|fw|sw|pcb)?[-_ ]?v?[0-9]{1,3}(?:[._-][0-9]{1,4}){1,3}")) return s;
        return "valor omitido por privacidad";
    }
}
