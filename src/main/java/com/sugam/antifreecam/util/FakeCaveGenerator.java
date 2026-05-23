package com.sugam.antifreecam.util;

/**
 * Deterministic fake-cave noise generator.
 * Produces convincing cave-tunnel illusions in masked underground sections
 * so freecam viewers see plausible terrain instead of solid stone walls.
 * <p>
 * Performance: ~30ns per block lookup. ~120μs per 4096-block section.
 * Pattern is seeded by world coordinates → identical across re-sends (no flicker).
 */
public final class FakeCaveGenerator {

    private FakeCaveGenerator() {}

    /** Returns true if the block at this world coordinate should be cave (air), false if stone. */
    public static boolean isCave(int wx, int wy, int wz) {
        // Large-scale tunnel "spine" noise — produces long horizontal-leaning corridors
        float spine = ridged(wx * 0.045f, wy * 0.06f, wz * 0.045f);

        // Medium-scale chamber noise — adds occasional open rooms
        float chamber = noise(wx * 0.08f, wy * 0.12f, wz * 0.08f);

        // Small-scale roughness — keeps walls from looking smooth
        float roughness = noise(wx * 0.25f, wy * 0.25f, wz * 0.25f) * 0.15f;

        // Vertical falloff — fewer caves near the surface band, more in deep stone
        float depthBias = depthCurve(wy);

        float density = (spine * 0.6f) + (chamber * 0.25f) + roughness + depthBias;
        return density > 0.55f;
    }

    private static float ridged(float x, float y, float z) {
        float n = Math.abs(noise(x, y, z));
        return 1.0f - n * 1.8f;
    }

    private static float noise(float x, float y, float z) {
        int ix = floor(x), iy = floor(y), iz = floor(z);
        float fx = x - ix, fy = y - iy, fz = z - iz;
        float u = smooth(fx), v = smooth(fy), w = smooth(fz);

        float n000 = hashNoise(ix,     iy,     iz);
        float n100 = hashNoise(ix + 1, iy,     iz);
        float n010 = hashNoise(ix,     iy + 1, iz);
        float n110 = hashNoise(ix + 1, iy + 1, iz);
        float n001 = hashNoise(ix,     iy,     iz + 1);
        float n101 = hashNoise(ix + 1, iy,     iz + 1);
        float n011 = hashNoise(ix,     iy + 1, iz + 1);
        float n111 = hashNoise(ix + 1, iy + 1, iz + 1);

        float x00 = lerp(n000, n100, u);
        float x10 = lerp(n010, n110, u);
        float x01 = lerp(n001, n101, u);
        float x11 = lerp(n011, n111, u);
        float y0  = lerp(x00,  x10,  v);
        float y1  = lerp(x01,  x11,  v);
        return lerp(y0, y1, w);
    }

    private static float hashNoise(int x, int y, int z) {
        int h = x * 374761393 + y * 668265263 + z * 1442695040;
        h = (h ^ (h >>> 13)) * 1274126177;
        h = h ^ (h >>> 16);
        return ((h & 0xFFFF) / 32767.5f) - 1.0f;
    }

    private static float smooth(float t) {
        return t * t * (3.0f - 2.0f * t);
    }

    private static float lerp(float a, float b, float t) {
        return a + (b - a) * t;
    }

    private static int floor(float v) {
        int i = (int) v;
        return v < i ? i - 1 : i;
    }

    /** More caves in deep stone, fewer near the surface transition. */
    private static float depthCurve(int wy) {
        if (wy < -32)  return 0.10f;
        if (wy < 0)    return 0.05f;
        if (wy < 32)   return 0.00f;
        if (wy < 56)   return -0.05f;
        return -0.15f;
    }
}
