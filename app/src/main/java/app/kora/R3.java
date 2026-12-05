package app.kora;

/**
 * A small software 3D renderer (pure Java, no Android classes) for the anime goal replays:
 * a camera, a z-buffer, flat "cel" shading in a few bands, black inverted-hull outlines,
 * a textured pitch, sky and stands. Renders into an int[] ARGB buffer.
 *
 * World: x along the pitch (0..105, attack towards 105), y across (0..68), z up, meters.
 */
final class R3 {
    final int w, h;
    final int[] color;
    final float[] invZ;          // 1 / view depth (bigger = nearer); 0 = empty

    // camera
    float ex, ey, ez;            // eye
    float fx, fy, fz;            // forward (unit)
    float rx, ry, rz;            // right (unit, horizontal)
    float ux, uy, uz;            // up (unit)
    float focal;                 // pixels
    float cxp, cyp;              // principal point
    static final float NEAR = 0.25f;

    // light (world, unit) — the sun from the camera's upper left
    float lx = -0.35f, ly = 0.55f, lz = 0.76f;

    R3(int w, int h) {
        this.w = w;
        this.h = h;
        color = new int[w * h];
        invZ = new float[w * h];
    }

    // ------------------------------------------------------------------ camera

    /** Look from eye at target; vertical field of view in degrees. Screen right = +y side of the pitch view. */
    void lookAt(float ex, float ey, float ez, float tx, float ty, float tz, float fovY) {
        this.ex = ex; this.ey = ey; this.ez = ez;
        float dx = tx - ex, dy = ty - ey, dz = tz - ez;
        float l = (float) Math.sqrt(dx * dx + dy * dy + dz * dz);
        fx = dx / l; fy = dy / l; fz = dz / l;
        // right = horizontal, perpendicular to forward; chosen so that +y (the pitch's right side as Gemini
        // describes it, looking towards the attacked goal) appears on the right of the screen
        float hx = fx, hy = fy, hl = (float) Math.sqrt(hx * hx + hy * hy);
        if (hl < 1e-4f) { hx = 1; hy = 0; hl = 1; }
        hx /= hl; hy /= hl;
        rx = -hy; ry = hx; rz = 0;              // rotate forward 90° (x→y): looking along +x, right is +y
        // up = right × forward (keeps up pointing to +z)
        ux = ry * fz - rz * fy;
        uy = rz * fx - rx * fz;
        uz = rx * fy - ry * fx;
        if (uz < 0) { ux = -ux; uy = -uy; uz = -uz; }
        focal = (float) (h / 2.0 / Math.tan(Math.toRadians(fovY) / 2));
        cxp = w / 2f;
        cyp = h / 2f;
    }

    /** World → {screenX, screenY, viewDepth}; depth <= 0 means behind the camera. */
    float[] project(float x, float y, float z) {
        float px = x - ex, py = y - ey, pz = z - ez;
        float vz = px * fx + py * fy + pz * fz;
        float vx = px * rx + py * ry + pz * rz;
        float vy = px * ux + py * uy + pz * uz;
        if (vz <= 1e-4f) return new float[]{-99999, -99999, vz};
        return new float[]{cxp + focal * vx / vz, cyp - focal * vy / vz, vz};
    }

    // ------------------------------------------------------------------ background: sky, stands, pitch

    /**
     * Fills every pixel: sky and stands above the horizon, the textured ground below it.
     * @param tex pitch texture covering world x in [tx0, tx0 + tw/ppm), y in [ty0, ty0 + th/ppm)
     */
    void ground(int[] tex, int tw, int th, float tx0, float ty0, float ppm, int skyTop, int skyBottom, int stands, long seed) {
        java.util.Arrays.fill(invZ, 0f);
        for (int row = 0; row < h; row++) {
            // ray direction for pixel (col,row) = fwd + a*right + b*up, with a = (col-cx)/focal, b = -(row-cy)/focal
            float b = -(row + 0.5f - cyp) / focal;
            float dzRow = fz + b * uz;                      // z of the ray (right has no z)
            int base = row * w;
            if (dzRow >= -1e-4f) {                           // above the horizon: sky + stands
                float horizonDist = dzRow;                   // 0 at horizon
                int c;
                if (horizonDist < 0.075f) {
                    // stands: dark band with crowd specks
                    float u = horizonDist / 0.075f;
                    int band = mixRgb(stands, 0xFF05070A, u * 0.7f);
                    for (int col = 0; col < w; col++) {
                        int hsh = hash(col / 3, row / 3, seed);
                        int pc = band;
                        if ((hsh & 7) == 0) pc = mixRgb(band, 0xFFFFFFFF, 0.25f + ((hsh >> 4) & 15) / 60f);
                        else if ((hsh & 31) == 1) pc = mixRgb(band, 0xFFFF5252, 0.35f);
                        else if ((hsh & 31) == 2) pc = mixRgb(band, 0xFF64B5F6, 0.35f);
                        color[base + col] = pc;
                    }
                    continue;
                }
                float u = Math.min(1f, (horizonDist - 0.075f) / 0.5f);
                c = mixRgb(skyBottom, skyTop, u);
                for (int col = 0; col < w; col++) color[base + col] = c;
                continue;
            }
            // below the horizon: intersect z = 0
            // dir(col) = D0 + col * Dc  (linear in col)
            float a0 = -(cxp - 0.5f) / focal, ac = 1f / focal;
            float d0x = fx + a0 * rx + b * ux, d0y = fy + a0 * ry + b * uy;
            float dcx = ac * rx, dcy = ac * ry;
            float t = -ez / dzRow;                           // same for the whole row (dir z is constant)
            float wx = ex + t * d0x, wy = ey + t * d0y;
            float sx = t * dcx, sy = t * dcy;
            float iz = 1f / t;                               // view depth along forward = t (forward component of dir is 1)
            float fog = Math.min(1f, Math.max(0f, (t - 70f) / 140f));
            for (int col = 0; col < w; col++) {
                int c;
                if (wx > 109 || wx < -4 || wy < -6 || wy > 74) {
                    // the stands, seen beyond the boards: a speckled crowd
                    int hsh = hash((int) Math.floor(wx * 1.6f), (int) Math.floor(wy * 1.6f), seed);
                    c = stands;
                    int k = hsh & 15;
                    if (k < 5) c = mixRgb(stands, 0xFFFFFFFF, 0.12f + k * 0.04f);
                    else if (k == 5) c = mixRgb(stands, 0xFFE53935, 0.45f);
                    else if (k == 6) c = mixRgb(stands, 0xFF1E88E5, 0.45f);
                    else if (k == 7) c = mixRgb(stands, 0xFFFFD600, 0.35f);
                } else {
                    int ix = (int) ((wx - tx0) * ppm), iy = (int) ((wy - ty0) * ppm);
                    c = (ix >= 0 && iy >= 0 && ix < tw && iy < th) ? tex[iy * tw + ix] : 0xFF1E5E2E;
                }
                if (fog > 0) c = mixRgb(c, skyBottom, fog * 0.5f);
                color[base + col] = c;
                invZ[base + col] = iz;
                wx += sx;
                wy += sy;
            }
        }
    }

    // ------------------------------------------------------------------ triangles

    private final float[] pa = new float[3], pb = new float[3], pc = new float[3];

    /** Fills a triangle given in world space with one colour (depth tested). */
    void tri(float ax, float ay, float az, float bx, float by, float bz, float cx, float cy, float cz, int col) {
        if (!proj(ax, ay, az, pa) || !proj(bx, by, bz, pb) || !proj(cx, cy, cz, pc)) return;
        raster(pa, pb, pc, col);
    }

    private boolean proj(float x, float y, float z, float[] o) {
        float px = x - ex, py = y - ey, pz = z - ez;
        float vz = px * fx + py * fy + pz * fz;
        if (vz < NEAR) return false;
        float vx = px * rx + py * ry + pz * rz;
        float vy = px * ux + py * uy + pz * uz;
        o[0] = cxp + focal * vx / vz;
        o[1] = cyp - focal * vy / vz;
        o[2] = 1f / vz;
        return true;
    }

    private void raster(float[] a, float[] b, float[] c, int col) {
        float area = (b[0] - a[0]) * (c[1] - a[1]) - (b[1] - a[1]) * (c[0] - a[0]);
        if (Math.abs(area) < 1e-6f) return;
        int minX = Math.max(0, (int) Math.floor(Math.min(a[0], Math.min(b[0], c[0]))));
        int maxX = Math.min(w - 1, (int) Math.ceil(Math.max(a[0], Math.max(b[0], c[0]))));
        int minY = Math.max(0, (int) Math.floor(Math.min(a[1], Math.min(b[1], c[1]))));
        int maxY = Math.min(h - 1, (int) Math.ceil(Math.max(a[1], Math.max(b[1], c[1]))));
        if (minX > maxX || minY > maxY) return;
        if ((long) (maxX - minX + 1) * (maxY - minY + 1) > (long) w * h) return;
        float inv = 1f / area;
        for (int y = minY; y <= maxY; y++) {
            float py = y + 0.5f;
            int row = y * w;
            for (int x = minX; x <= maxX; x++) {
                float px = x + 0.5f;
                float w0 = ((b[0] - px) * (c[1] - py) - (b[1] - py) * (c[0] - px)) * inv;
                float w1 = ((c[0] - px) * (a[1] - py) - (c[1] - py) * (a[0] - px)) * inv;
                float w2 = 1 - w0 - w1;
                if (w0 < 0 || w1 < 0 || w2 < 0) continue;
                float z = w0 * a[2] + w1 * b[2] + w2 * c[2];
                int k = row + x;
                if (z > invZ[k]) {
                    invZ[k] = z;
                    color[k] = col;
                }
            }
        }
    }

    /** Cel shading: three bands by the face's angle to the sun. */
    int shade(int base, float nx, float ny, float nz) {
        float d = nx * lx + ny * ly + nz * lz;
        float k = d > 0.3f ? 1f : d > -0.15f ? 0.8f : 0.6f;
        // a little rim light where the face turns away from the camera
        float facing = -(nx * fx + ny * fy + nz * fz);
        if (facing < 0.22f && d > -0.3f) k = Math.min(1.15f, k + 0.18f);
        return scale(base, k);
    }

    // ------------------------------------------------------------------ colour helpers

    static int scale(int c, float k) {
        int r = Math.min(255, (int) (((c >> 16) & 255) * k));
        int g = Math.min(255, (int) (((c >> 8) & 255) * k));
        int b = Math.min(255, (int) ((c & 255) * k));
        return 0xFF000000 | (r << 16) | (g << 8) | b;
    }

    static int mixRgb(int a, int b, float t) {
        t = Math.max(0, Math.min(1, t));
        int r = (int) (((a >> 16) & 255) + ((((b >> 16) & 255) - ((a >> 16) & 255)) * t));
        int g = (int) (((a >> 8) & 255) + ((((b >> 8) & 255) - ((a >> 8) & 255)) * t));
        int bl = (int) ((a & 255) + (((b & 255) - (a & 255)) * t));
        return 0xFF000000 | (r << 16) | (g << 8) | bl;
    }

    static int hash(int x, int y, long seed) {
        long v = x * 374761393L + y * 668265263L + seed * 2246822519L;
        v = (v ^ (v >>> 13)) * 1274126177L;
        return (int) (v ^ (v >>> 16)) & 0x7FFFFFFF;
    }
}
