package com.he.rclientv1;

public final class RadarConfig {
    public static boolean enabled = true;
    public static boolean tracers = true;
    public static boolean boxes = true;
    public static boolean nametags = true;
    public static boolean hud = true;
    public static int maxY = 0;
    public static int afkMillis = 15_000;
    public static double maxDistance = 256.0;

    public static boolean scanDeepslate = true;
    public static int scanRadiusChunks = 8;
    public static int scanChunksPerTick = 1;
    public static int activityThreshold = 8;

    public static boolean passiveOnly = true;
    public static boolean spoofBrand = true;
    public static boolean sanitizeText = true;

    private RadarConfig() {}
}
