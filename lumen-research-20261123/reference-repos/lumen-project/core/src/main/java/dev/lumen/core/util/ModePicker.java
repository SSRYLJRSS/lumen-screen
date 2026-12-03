package dev.lumen.core.util;

/**
 * Pure display-mode selection math (no Android dependencies -> JVM unit-testable).
 */
public final class ModePicker {
    private ModePicker() {
    }

    /**
     * Picks the modeId of the highest-refresh mode matching width/height.
     *
     * @param modes each row = {modeId, width, height, refreshMilliHz}
     * @return matching modeId, or -1 if none matches
     */
    public static int pickHighestRefresh(int[][] modes, int width, int height) {
        if (modes == null) {
            return -1;
        }
        int bestId = -1;
        int bestRefresh = -1;
        for (int[] m : modes) {
            if (m == null || m.length < 4) {
                continue;
            }
            if (m[1] == width && m[2] == height && m[3] > bestRefresh) {
                bestRefresh = m[3];
                bestId = m[0];
            }
        }
        return bestId;
    }

    public static String humanSize(int width, int height) {
        return width + "×" + height;
    }

    public static String refreshLabel(int milliHz) {
        double hz = milliHz / 1000.0;
        if (Math.abs(hz - Math.rint(hz)) < 0.01) {
            return (long) Math.rint(hz) + "Hz";
        }
        return String.format(java.util.Locale.US, "%.2fHz", hz);
    }
}
