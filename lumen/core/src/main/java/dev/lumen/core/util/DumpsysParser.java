package dev.lumen.core.util;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Pure (Android-free) parsers for {@code dumpsys display} text.
 *
 * Used as a root fallback for the hidden {@code Display.getUniqueId()} when HyperOS blocks
 * hidden-API reflection. Each AOSP DisplayInfo line carries displayId, type, uniqueId and
 * canHostTasks together, so we match per line to keep them associated.
 */
public final class DumpsysParser {
    private DumpsysParser() {
    }

    public static String parseUniqueId(String dump, int displayId) {
        if (dump == null) {
            return "";
        }
        Pattern pId = Pattern.compile("displayId\\s+" + displayId + "\\s*,");
        Pattern pUid = Pattern.compile("uniqueId\\s+\"([^\"]+)\"");
        for (String line : dump.split("\n")) {
            if (pId.matcher(line).find()) {
                Matcher m = pUid.matcher(line);
                if (m.find()) {
                    return m.group(1);
                }
            }
        }
        return "";
    }

    public static boolean parseCanHostTasks(String dump, int displayId) {
        if (dump == null) {
            return false;
        }
        Pattern pId = Pattern.compile("displayId\\s+" + displayId + "\\s*,");
        Pattern pFlag = Pattern.compile("canHostTasks\\s+(true|false)");
        for (String line : dump.split("\n")) {
            if (pId.matcher(line).find()) {
                Matcher m = pFlag.matcher(line);
                if (m.find()) {
                    return "true".equals(m.group(1));
                }
            }
        }
        return false;
    }
}
