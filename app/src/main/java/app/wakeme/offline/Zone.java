package app.wakeme.offline;

final class Zone {
    static boolean valid(double lat, double lon) {
        return Math.abs(lat) <= 90 && Math.abs(lon) <= 180;
    }
    static boolean usable(long ageMs, float accuracy) {
        return ageMs >= 0 && ageMs <= 15000 && accuracy > 0 && accuracy <= 100;
    }
    static boolean inside(float distance, int radius, long ageMs, float accuracy) {
        return usable(ageMs, accuracy) && distance >= 0 && distance <= radius;
    }
}
