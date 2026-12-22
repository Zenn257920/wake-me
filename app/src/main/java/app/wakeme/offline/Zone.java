package app.wakeme.offline;

final class Zone {
    static boolean valid(double lat, double lon) {
        return Math.abs(lat) <= 90 && Math.abs(lon) <= 180;
    }
    /** Fresh enough to trust for a ring decision. */
    static boolean fresh(long ageMs) {
        return ageMs >= 0 && ageMs <= 15000;
    }
    static boolean usable(long ageMs, float accuracy) {
        return fresh(ageMs) && accuracy > 0 && accuracy <= 100;
    }
    static boolean inside(float distance, int radius, long ageMs, float accuracy) {
        if (!fresh(ageMs) || accuracy <= 0 || distance < 0) return false;
        // Good fix: ring at the radius. Rough fix (covered ferry, indoors):
        // still ring when even the far edge of the accuracy circle is inside,
        // so a ±150 m fix at the stop rings for a 1 km zone instead of never.
        return usable(ageMs, accuracy) ? distance <= radius
                                        : distance + accuracy <= radius;
    }
}
