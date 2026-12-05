package app.kora;

import java.util.ArrayList;
import java.util.List;

/**
 * Meshes and models for the 3D goal replays (pure Java): a low-poly anime-style footballer built from
 * parts on a skeleton (spiky hair, big eyes, kit), the ball, the goal, and the pitch texture.
 */
final class Model3D {
    private Model3D() {}

    // ================================================================== affine matrix (3x4, row-major)

    static final class M {
        final float[] a = new float[12];

        static M id() { M m = new M(); m.a[0] = 1; m.a[5] = 1; m.a[10] = 1; return m; }

        M mul(M o) {   // this * o
            M r = new M();
            float[] x = a, y = o.a, z = r.a;
            for (int i = 0; i < 3; i++) {
                for (int j = 0; j < 3; j++)
                    z[i * 4 + j] = x[i * 4] * y[j] + x[i * 4 + 1] * y[4 + j] + x[i * 4 + 2] * y[8 + j];
                z[i * 4 + 3] = x[i * 4] * y[3] + x[i * 4 + 1] * y[7] + x[i * 4 + 2] * y[11] + x[i * 4 + 3];
            }
            return r;
        }

        static M t(float x, float y, float z) { M m = id(); m.a[3] = x; m.a[7] = y; m.a[11] = z; return m; }

        static M s(float x, float y, float z) { M m = new M(); m.a[0] = x; m.a[5] = y; m.a[10] = z; return m; }

        static M rx(float r) { M m = id(); float c = (float) Math.cos(r), s = (float) Math.sin(r); m.a[5] = c; m.a[6] = -s; m.a[9] = s; m.a[10] = c; return m; }

        static M ry(float r) { M m = id(); float c = (float) Math.cos(r), s = (float) Math.sin(r); m.a[0] = c; m.a[2] = s; m.a[8] = -s; m.a[10] = c; return m; }

        static M rz(float r) { M m = id(); float c = (float) Math.cos(r), s = (float) Math.sin(r); m.a[0] = c; m.a[1] = -s; m.a[4] = s; m.a[5] = c; return m; }

        /** Limb swing: positive = the limb (pointing down -z) moves forward (+x). */
        static M fwd(float r) { return ry(-r); }

        void apply(float x, float y, float z, float[] o, int k) {
            o[k] = a[0] * x + a[1] * y + a[2] * z + a[3];
            o[k + 1] = a[4] * x + a[5] * y + a[6] * z + a[7];
            o[k + 2] = a[8] * x + a[9] * y + a[10] * z + a[11];
        }
    }

    // ================================================================== meshes

    static final class Mesh {
        float[] v;      // xyz
        float[] n;      // vertex normals (for the outline shell)
        int[] f;        // triangles
        int[] tag;      // per triangle (e.g. ball patches)
        int color;      // base colour
    }

    /** Elliptical tapered tube from z = z0 to z = z1 with caps. */
    static Mesh tube(float z0, float z1, float rx0, float ry0, float rx1, float ry1, int seg, int col) {
        Mesh m = new Mesh();
        int nv = seg * 2 + 2;
        m.v = new float[nv * 3];
        m.n = new float[nv * 3];
        for (int i = 0; i < seg; i++) {
            double an = Math.PI * 2 * i / seg;
            float c = (float) Math.cos(an), s = (float) Math.sin(an);
            set(m.v, i, rx0 * c, ry0 * s, z0);
            set(m.v, seg + i, rx1 * c, ry1 * s, z1);
            set(m.n, i, c, s, 0);
            set(m.n, seg + i, c, s, 0);
        }
        set(m.v, 2 * seg, 0, 0, z0);
        set(m.v, 2 * seg + 1, 0, 0, z1);
        float dz = Math.signum(z0 - z1);
        set(m.n, 2 * seg, 0, 0, dz);
        set(m.n, 2 * seg + 1, 0, 0, -dz);
        List<int[]> t = new ArrayList<>();
        for (int i = 0; i < seg; i++) {
            int j = (i + 1) % seg;
            t.add(new int[]{i, j, seg + j});
            t.add(new int[]{i, seg + j, seg + i});
            t.add(new int[]{2 * seg, j, i});
            t.add(new int[]{2 * seg + 1, seg + i, seg + j});
        }
        finish(m, t, col);
        return m;
    }

    static Mesh box(float x0, float x1, float y0, float y1, float z0, float z1, int col) {
        Mesh m = new Mesh();
        m.v = new float[8 * 3];
        m.n = new float[8 * 3];
        float cx = (x0 + x1) / 2, cy = (y0 + y1) / 2, cz = (z0 + z1) / 2;
        for (int i = 0; i < 8; i++) {
            float x = (i & 1) == 0 ? x0 : x1, y = (i & 2) == 0 ? y0 : y1, z = (i & 4) == 0 ? z0 : z1;
            set(m.v, i, x, y, z);
            float nx = x - cx, ny = y - cy, nz = z - cz, l = (float) Math.sqrt(nx * nx + ny * ny + nz * nz);
            set(m.n, i, nx / l, ny / l, nz / l);
        }
        int[][] q = {{0, 2, 3, 1}, {4, 5, 7, 6}, {0, 1, 5, 4}, {2, 6, 7, 3}, {0, 4, 6, 2}, {1, 3, 7, 5}};
        List<int[]> t = new ArrayList<>();
        for (int[] f : q) { t.add(new int[]{f[0], f[1], f[2]}); t.add(new int[]{f[0], f[2], f[3]}); }
        finish(m, t, col);
        return m;
    }

    /** Icosphere (level 0 = 20 faces, 1 = 80, 2 = 320); tag = 1 on faces around the 12 original vertices. */
    static Mesh sphere(int level, float rx, float ry, float rz, float cx, float cy, float cz, int col) {
        float g = (float) ((1 + Math.sqrt(5)) / 2);
        List<float[]> vs = new ArrayList<>();
        float[][] base = {{-1, g, 0}, {1, g, 0}, {-1, -g, 0}, {1, -g, 0}, {0, -1, g}, {0, 1, g}, {0, -1, -g}, {0, 1, -g},
                {g, 0, -1}, {g, 0, 1}, {-g, 0, -1}, {-g, 0, 1}};
        for (float[] b : base) vs.add(norm(b));
        int[][] fs = {{0, 11, 5}, {0, 5, 1}, {0, 1, 7}, {0, 7, 10}, {0, 10, 11}, {1, 5, 9}, {5, 11, 4}, {11, 10, 2}, {10, 7, 6},
                {7, 1, 8}, {3, 9, 4}, {3, 4, 2}, {3, 2, 6}, {3, 6, 8}, {3, 8, 9}, {4, 9, 5}, {2, 4, 11}, {6, 2, 10}, {8, 6, 7}, {9, 8, 1}};
        List<int[]> faces = new ArrayList<>();
        for (int[] f : fs) faces.add(f);
        for (int l = 0; l < level; l++) {
            List<int[]> nf = new ArrayList<>();
            java.util.HashMap<Long, Integer> mid = new java.util.HashMap<>();
            for (int[] f : faces) {
                int a = midpoint(vs, mid, f[0], f[1]), b = midpoint(vs, mid, f[1], f[2]), c = midpoint(vs, mid, f[2], f[0]);
                nf.add(new int[]{f[0], a, c});
                nf.add(new int[]{f[1], b, a});
                nf.add(new int[]{f[2], c, b});
                nf.add(new int[]{a, b, c});
            }
            faces = nf;
        }
        Mesh m = new Mesh();
        m.v = new float[vs.size() * 3];
        m.n = new float[vs.size() * 3];
        for (int i = 0; i < vs.size(); i++) {
            float[] p = vs.get(i);
            set(m.v, i, cx + p[0] * rx, cy + p[1] * ry, cz + p[2] * rz);
            set(m.n, i, p[0], p[1], p[2]);
        }
        finish(m, faces, col);
        for (int i = 0; i < faces.size(); i++) {
            int[] f = faces.get(i);
            m.tag[i] = (f[0] < 12 || f[1] < 12 || f[2] < 12) ? 1 : 0;
        }
        return m;
    }

    /** Cone (for hair spikes) from base centre (0,0,0) radius r along +z to height len. */
    static Mesh cone(float r, float len, int seg, int col) {
        Mesh m = new Mesh();
        m.v = new float[(seg + 2) * 3];
        m.n = new float[(seg + 2) * 3];
        for (int i = 0; i < seg; i++) {
            double an = Math.PI * 2 * i / seg;
            set(m.v, i, (float) Math.cos(an) * r, (float) Math.sin(an) * r, 0);
            set(m.n, i, (float) Math.cos(an), (float) Math.sin(an), 0.3f);
        }
        set(m.v, seg, 0, 0, len);
        set(m.n, seg, 0, 0, 1);
        set(m.v, seg + 1, 0, 0, 0);
        set(m.n, seg + 1, 0, 0, -1);
        List<int[]> t = new ArrayList<>();
        for (int i = 0; i < seg; i++) {
            int j = (i + 1) % seg;
            t.add(new int[]{i, j, seg});
            t.add(new int[]{seg + 1, j, i});
        }
        finish(m, t, col);
        return m;
    }

    private static int midpoint(List<float[]> vs, java.util.HashMap<Long, Integer> mid, int a, int b) {
        long key = a < b ? ((long) a << 32) | b : ((long) b << 32) | a;
        Integer k = mid.get(key);
        if (k != null) return k;
        float[] p = vs.get(a), q = vs.get(b);
        vs.add(norm(new float[]{(p[0] + q[0]) / 2, (p[1] + q[1]) / 2, (p[2] + q[2]) / 2}));
        mid.put(key, vs.size() - 1);
        return vs.size() - 1;
    }

    private static float[] norm(float[] p) {
        float l = (float) Math.sqrt(p[0] * p[0] + p[1] * p[1] + p[2] * p[2]);
        return new float[]{p[0] / l, p[1] / l, p[2] / l};
    }

    private static void set(float[] a, int i, float x, float y, float z) { a[i * 3] = x; a[i * 3 + 1] = y; a[i * 3 + 2] = z; }

    private static void finish(Mesh m, List<int[]> t, int col) {
        m.f = new int[t.size() * 3];
        for (int i = 0; i < t.size(); i++) { int[] q = t.get(i); m.f[i * 3] = q[0]; m.f[i * 3 + 1] = q[1]; m.f[i * 3 + 2] = q[2]; }
        m.tag = new int[t.size()];
        m.color = col;
    }

    // ================================================================== drawing meshes

    private static final float[] wv = new float[3 * 400], wn = new float[3 * 400];

    /**
     * Draws a mesh with transform `m`: black outline shell first (back faces pushed out), then cel-shaded faces.
     * @param col colour override (0 = mesh colour); tagCol colour for tagged faces (0 = same)
     */
    static void draw(R3 r, Mesh mesh, M m, int col, int tagCol, float outline) {
        int nv = mesh.v.length / 3;
        float[] v = nv <= 400 ? wv : new float[nv * 3], n = nv <= 400 ? wn : new float[nv * 3];
        float[] a = m.a;
        for (int i = 0; i < nv; i++) {
            m.apply(mesh.v[i * 3], mesh.v[i * 3 + 1], mesh.v[i * 3 + 2], v, i * 3);
            float x = mesh.n[i * 3], y = mesh.n[i * 3 + 1], z = mesh.n[i * 3 + 2];
            float nx = a[0] * x + a[1] * y + a[2] * z, ny = a[4] * x + a[5] * y + a[6] * z, nz = a[8] * x + a[9] * y + a[10] * z;
            float l = (float) Math.sqrt(nx * nx + ny * ny + nz * nz);
            if (l > 0) { nx /= l; ny /= l; nz /= l; }
            n[i * 3] = nx; n[i * 3 + 1] = ny; n[i * 3 + 2] = nz;
        }
        int base = col != 0 ? col : mesh.color;
        int tris = mesh.f.length / 3;
        for (int i = 0; i < tris; i++) {
            int i0 = mesh.f[i * 3] * 3, i1 = mesh.f[i * 3 + 1] * 3, i2 = mesh.f[i * 3 + 2] * 3;
            float ux = v[i1] - v[i0], uy = v[i1 + 1] - v[i0 + 1], uz = v[i1 + 2] - v[i0 + 2];
            float wx = v[i2] - v[i0], wy = v[i2 + 1] - v[i0 + 1], wz = v[i2 + 2] - v[i0 + 2];
            float fnx = uy * wz - uz * wy, fny = uz * wx - ux * wz, fnz = ux * wy - uy * wx;
            float fl = (float) Math.sqrt(fnx * fnx + fny * fny + fnz * fnz);
            if (fl < 1e-9f) continue;
            fnx /= fl; fny /= fl; fnz /= fl;
            // make the normal point outwards (agree with vertex normals) so winding never matters
            if (fnx * (n[i0] + n[i1] + n[i2]) + fny * (n[i0 + 1] + n[i1 + 1] + n[i2 + 1]) + fnz * (n[i0 + 2] + n[i1 + 2] + n[i2 + 2]) < 0) {
                fnx = -fnx; fny = -fny; fnz = -fnz;
            }
            float vx = v[i0] - r.ex, vy = v[i0 + 1] - r.ey, vz = v[i0 + 2] - r.ez;
            boolean front = fnx * vx + fny * vy + fnz * vz < 0;
            if (front) {
                int c = mesh.tag[i] == 1 && tagCol != 0 ? tagCol : base;
                r.tri(v[i0], v[i0 + 1], v[i0 + 2], v[i1], v[i1 + 1], v[i1 + 2], v[i2], v[i2 + 1], v[i2 + 2], r.shade(c, fnx, fny, fnz));
            } else if (outline > 0) {
                r.tri(v[i0] + n[i0] * outline, v[i0 + 1] + n[i0 + 1] * outline, v[i0 + 2] + n[i0 + 2] * outline,
                        v[i1] + n[i1] * outline, v[i1 + 1] + n[i1 + 1] * outline, v[i1 + 2] + n[i1 + 2] * outline,
                        v[i2] + n[i2] * outline, v[i2 + 1] + n[i2 + 1] * outline, v[i2 + 2] + n[i2 + 2] * outline, 0xFF0C0C10);
            }
        }
    }

    // ================================================================== footballer

    static final int SKIN = 0, SHIRT = 1, SHORTS = 2, SOCKS = 3, BOOTS = 4, HAIR = 5, WHITE = 6, BLACK = 7, TRIM = 8;

    /** One part: mesh in bone-local space + which colour slot it uses. */
    private static final class Part {
        final Mesh mesh; final int slot;
        Part(Mesh m, int slot) { this.mesh = m; this.slot = slot; }
    }

    private static List<Part> pelvis, chest, head, upperArm, foreArm, thigh, shin, foot;
    private static Mesh ball;

    private static synchronized void build() {
        if (pelvis != null) return;
        pelvis = new ArrayList<>();
        pelvis.add(new Part(tube(0.1f, -0.13f, 0.15f, 0.17f, 0.15f, 0.18f, 10, 0), SHORTS));
        chest = new ArrayList<>();
        chest.add(new Part(tube(0.0f, 0.5f, 0.14f, 0.16f, 0.15f, 0.22f, 10, 0), SHIRT));
        chest.add(new Part(tube(0.47f, 0.53f, 0.09f, 0.1f, 0.07f, 0.08f, 8, 0), TRIM));        // collar
        chest.add(new Part(sphere(0, 0.075f, 0.075f, 0.075f, 0, 0.2f, 0.47f, 0), SHIRT));     // shoulders
        chest.add(new Part(sphere(0, 0.075f, 0.075f, 0.075f, 0, -0.2f, 0.47f, 0), SHIRT));
        chest.add(new Part(tube(0.5f, 0.62f, 0.045f, 0.045f, 0.045f, 0.045f, 6, 0), SKIN));    // neck
        head = new ArrayList<>();
        head.add(new Part(sphere(1, 0.13f, 0.12f, 0.145f, 0.0f, 0, 0.13f, 0), SKIN));
        // big anime eyes: white with a dark pupil
        head.add(new Part(box(0.1f, 0.122f, 0.022f, 0.068f, 0.11f, 0.17f, 0), WHITE));
        head.add(new Part(box(0.1f, 0.122f, -0.068f, -0.022f, 0.11f, 0.17f, 0), WHITE));
        head.add(new Part(box(0.108f, 0.128f, 0.032f, 0.06f, 0.112f, 0.16f, 0), BLACK));
        head.add(new Part(box(0.108f, 0.128f, -0.06f, -0.032f, 0.112f, 0.16f, 0), BLACK));
        // spiky hair: a cap and spikes sweeping back and up
        head.add(new Part(sphere(1, 0.14f, 0.135f, 0.12f, -0.02f, 0, 0.2f, 0), HAIR));
        float[][] sp = {{-0.9f, 0f, 0.55f}, {-0.7f, 0.45f, 0.6f}, {-0.7f, -0.45f, 0.6f}, {-0.2f, 0.2f, 1f}, {-0.2f, -0.2f, 1f},
                {0.45f, 0.15f, 0.85f}, {0.45f, -0.2f, 0.8f}, {-0.95f, 0.15f, 0.1f}, {-0.95f, -0.15f, 0.1f}, {0.1f, 0.7f, 0.5f}, {0.1f, -0.7f, 0.5f}};
        for (float[] d : sp) {
            float l = (float) Math.sqrt(d[0] * d[0] + d[1] * d[1] + d[2] * d[2]);
            float dx = d[0] / l, dy = d[1] / l, dz = d[2] / l;
            // rotate the cone (+z) to point along d
            float yaw = (float) Math.atan2(dy, dx), pitch = (float) Math.acos(Math.max(-1, Math.min(1, dz)));
            M mm = M.t(-0.02f + dx * 0.09f, dy * 0.09f, 0.2f + dz * 0.07f).mul(M.rz(yaw)).mul(M.ry(pitch));
            head.add(new Part(xform(cone(0.055f, 0.17f, 5, 0), mm), HAIR));
        }
        upperArm = new ArrayList<>();
        upperArm.add(new Part(tube(0.0f, -0.15f, 0.07f, 0.07f, 0.062f, 0.062f, 7, 0), SHIRT));
        upperArm.add(new Part(tube(-0.13f, -0.3f, 0.048f, 0.048f, 0.042f, 0.042f, 6, 0), SKIN));
        foreArm = new ArrayList<>();
        foreArm.add(new Part(sphere(0, 0.044f, 0.044f, 0.044f, 0, 0, 0, 0), SKIN));
        foreArm.add(new Part(tube(0.0f, -0.26f, 0.042f, 0.042f, 0.034f, 0.034f, 6, 0), SKIN));
        foreArm.add(new Part(sphere(0, 0.045f, 0.035f, 0.05f, 0, 0, -0.29f, 0), SKIN));
        thigh = new ArrayList<>();
        thigh.add(new Part(tube(0.04f, -0.22f, 0.1f, 0.1f, 0.088f, 0.088f, 8, 0), SHORTS));
        thigh.add(new Part(tube(-0.2f, -0.47f, 0.075f, 0.075f, 0.058f, 0.058f, 7, 0), SKIN));
        shin = new ArrayList<>();
        shin.add(new Part(sphere(0, 0.06f, 0.06f, 0.06f, 0, 0, 0, 0), SKIN));
        shin.add(new Part(tube(-0.03f, -0.44f, 0.064f, 0.064f, 0.045f, 0.045f, 7, 0), SOCKS));
        foot = new ArrayList<>();
        foot.add(new Part(box(-0.07f, 0.19f, -0.05f, 0.05f, -0.08f, 0.0f, 0), BOOTS));
        ball = sphere(1, 1, 1, 1, 0, 0, 0, 0xFFF5F5F5);
    }

    private static Mesh xform(Mesh m, M t) {
        int nv = m.v.length / 3;
        float[] v = new float[nv * 3], n = new float[nv * 3];
        for (int i = 0; i < nv; i++) {
            t.apply(m.v[i * 3], m.v[i * 3 + 1], m.v[i * 3 + 2], v, i * 3);
            float x = m.n[i * 3], y = m.n[i * 3 + 1], z = m.n[i * 3 + 2];
            n[i * 3] = t.a[0] * x + t.a[1] * y + t.a[2] * z;
            n[i * 3 + 1] = t.a[4] * x + t.a[5] * y + t.a[6] * z;
            n[i * 3 + 2] = t.a[8] * x + t.a[9] * y + t.a[10] * z;
        }
        m.v = v;
        m.n = n;
        return m;
    }

    /** Pose: joint angles in radians. */
    static final class Pose {
        float lean, roll, twist, headPitch, bob, jump;
        float hipL, hipR, kneeL, kneeR, footL, footR, hipSideL, hipSideR;
        float shL, shR, shSideL, shSideR, elbowL, elbowR;
    }

    static final int RUN = 0, KICK = 1, CELEBRATE = 2, KEEPER = 3, HEADER = 4, DIVE_L = 5, DIVE_R = 6, IDLE = 7;

    /**
     * @param phase running cycle (radians), speed m/s, k 0..1 progress inside a kick / header / dive
     */
    static Pose pose(int kind, float phase, float speed, float k) {
        Pose p = new Pose();
        float run = Math.min(1f, speed / 6f);
        float s = (float) Math.sin(phase), c = (float) Math.cos(phase);
        switch (kind) {
            case KICK: {
                // wind-up then strike with the right foot, arms out for balance
                float strike = k < 0.45f ? -1.1f * (k / 0.45f) : -1.1f + 2.5f * Math.min(1f, (k - 0.45f) / 0.3f);
                p.hipR = strike;
                p.kneeR = k < 0.45f ? 1.5f * (k / 0.45f) : Math.max(0.1f, 1.5f - 3f * (k - 0.45f));
                p.hipL = 0.15f; p.kneeL = 0.35f;
                p.lean = k < 0.6f ? 0.05f : -0.2f;
                p.shSideL = 0.9f; p.shSideR = 0.6f; p.shL = 0.6f; p.shR = -0.4f; p.elbowL = 0.5f; p.elbowR = 0.5f;
                p.twist = 0.25f * (k - 0.5f);
                break;
            }
            case HEADER: {
                float j = (float) Math.sin(Math.PI * Math.min(1f, k));
                p.jump = 0.55f * j;
                p.hipL = -0.2f; p.hipR = 0.3f; p.kneeL = 1.0f; p.kneeR = 0.6f;
                p.headPitch = k < 0.5f ? -0.3f : 0.5f;
                p.lean = k < 0.5f ? -0.25f : 0.3f;
                p.shL = 0.4f; p.shR = 0.4f; p.shSideL = 0.7f; p.shSideR = 0.7f; p.elbowL = 1.2f; p.elbowR = 1.2f;
                break;
            }
            case CELEBRATE: {
                p.hipL = 0.55f * s; p.hipR = -0.55f * s;
                p.kneeL = 0.3f + 0.8f * Math.max(0, -s); p.kneeR = 0.3f + 0.8f * Math.max(0, s);
                p.shL = 0.3f; p.shR = 0.3f; p.shSideL = 2.6f + 0.15f * s; p.shSideR = 2.6f - 0.15f * s;
                p.elbowL = 0.3f; p.elbowR = 0.3f; p.headPitch = -0.35f; p.lean = -0.15f;
                p.bob = 0.04f * Math.abs(c);
                break;
            }
            case KEEPER: {
                p.hipL = 0.25f; p.hipR = 0.25f; p.kneeL = 0.75f; p.kneeR = 0.75f; p.footL = -0.2f; p.footR = -0.2f;
                p.hipSideL = 0.22f; p.hipSideR = 0.22f; p.lean = 0.3f;
                p.shL = 0.7f; p.shR = 0.7f; p.shSideL = 0.55f; p.shSideR = 0.55f; p.elbowL = 0.6f; p.elbowR = 0.6f;
                p.bob = 0.02f * s;
                break;
            }
            case DIVE_L: case DIVE_R: {
                float side = kind == DIVE_L ? 1 : -1;
                float u = Math.min(1f, k);
                p.roll = -side * 1.35f * u;
                p.jump = 0.6f * (float) Math.sin(Math.PI * Math.min(1f, u * 0.9f));
                p.shSideL = 2.8f * (side > 0 ? 1 : 0.6f); p.shSideR = 2.8f * (side < 0 ? 1 : 0.6f);
                p.hipSideL = 0.3f; p.hipSideR = 0.3f; p.kneeL = 0.4f; p.kneeR = 0.2f;
                break;
            }
            case IDLE: {
                p.hipL = 0.05f; p.hipR = -0.05f; p.kneeL = 0.15f; p.kneeR = 0.15f; p.hipSideL = 0.08f; p.hipSideR = 0.08f;
                p.shL = 0.05f * s; p.shR = -0.05f * s; p.shSideL = 0.15f; p.shSideR = 0.15f; p.elbowL = 0.25f; p.elbowR = 0.25f;
                break;
            }
            default: {   // RUN — amplitude grows with speed; at 0 it's a relaxed stance
                float amp = 0.15f + 0.75f * run;
                p.hipL = amp * s; p.hipR = -amp * s;
                p.kneeL = 0.15f + (0.25f + 1.2f * run) * Math.max(0, -s) + 0.25f * run;
                p.kneeR = 0.15f + (0.25f + 1.2f * run) * Math.max(0, s) + 0.25f * run;
                p.shL = -0.75f * run * s; p.shR = 0.75f * run * s;
                p.shSideL = 0.18f; p.shSideR = 0.18f;
                p.elbowL = 0.4f + 1.0f * run; p.elbowR = 0.4f + 1.0f * run;
                p.lean = 0.28f * run;
                p.twist = 0.12f * run * s;
                p.bob = 0.05f * run * Math.abs(c);
                p.hipSideL = 0.06f; p.hipSideR = 0.06f;
            }
        }
        return p;
    }

    /**
     * Draws a footballer standing at (x, y) facing `yaw` (radians, 0 = +x).
     * @param cols colours by slot: SKIN, SHIRT, SHORTS, SOCKS, BOOTS, HAIR, WHITE, BLACK, TRIM
     */
    static void footballer(R3 r, float x, float y, float yaw, float scale, Pose p, int[] cols) {
        build();
        float out = 0.022f;
        M world = M.t(x, y, 0).mul(M.rz(yaw)).mul(M.s(scale, scale, scale));
        // pelvis at standing hip height; adjusted below so the lower foot touches the ground
        M pel0 = M.t(0, 0, 0.97f).mul(M.rx(p.roll)).mul(M.ry(p.lean * 0.2f)).mul(M.rz(p.twist * 0.5f));
        M hipLm = pel0.mul(M.t(0, 0.1f, -0.03f)).mul(M.fwd(p.hipL)).mul(M.rx(p.hipSideL));
        M hipRm = pel0.mul(M.t(0, -0.1f, -0.03f)).mul(M.fwd(p.hipR)).mul(M.rx(-p.hipSideR));
        M kneeLm = hipLm.mul(M.t(0, 0, -0.47f)).mul(M.fwd(-p.kneeL));
        M kneeRm = hipRm.mul(M.t(0, 0, -0.47f)).mul(M.fwd(-p.kneeR));
        M ankL = kneeLm.mul(M.t(0, 0, -0.44f)).mul(M.fwd(p.kneeL * 0.5f - p.hipL * 0.4f + p.footL));
        M ankR = kneeRm.mul(M.t(0, 0, -0.44f)).mul(M.fwd(p.kneeR * 0.5f - p.hipR * 0.4f + p.footR));
        float[] fa = new float[6];
        ankL.apply(0, 0, -0.08f, fa, 0);
        ankR.apply(0, 0, -0.08f, fa, 3);
        float lift = p.jump + p.bob - Math.min(fa[2], fa[5]) + (Math.abs(p.roll) > 0.6f ? 0.12f : 0);
        M root = world.mul(M.t(0, 0, lift));
        M pel = root.mul(pel0);
        M chestM = pel.mul(M.t(0, 0, 0.08f)).mul(M.ry(p.lean * 0.8f)).mul(M.rz(p.twist));
        M headM = chestM.mul(M.t(0, 0, 0.6f)).mul(M.ry(p.headPitch));
        M shL = chestM.mul(M.t(0, 0.2f, 0.47f)).mul(M.fwd(p.shL)).mul(M.rx(p.shSideL));
        M shR = chestM.mul(M.t(0, -0.2f, 0.47f)).mul(M.fwd(p.shR)).mul(M.rx(-p.shSideR));
        M elL = shL.mul(M.t(0, 0, -0.3f)).mul(M.fwd(p.elbowL));
        M elR = shR.mul(M.t(0, 0, -0.3f)).mul(M.fwd(p.elbowR));
        // back to front doesn't matter (z-buffer)
        parts(r, pelvis, pel, cols, out);
        parts(r, thigh, root.mul(hipLm), cols, out);
        parts(r, thigh, root.mul(hipRm), cols, out);
        parts(r, shin, root.mul(kneeLm), cols, out);
        parts(r, shin, root.mul(kneeRm), cols, out);
        parts(r, foot, root.mul(ankL), cols, out);
        parts(r, foot, root.mul(ankR), cols, out);
        parts(r, chest, chestM, cols, out);
        parts(r, head, headM, cols, out);
        parts(r, upperArm, shL, cols, out);
        parts(r, upperArm, shR, cols, out);
        parts(r, foreArm, elL, cols, out);
        parts(r, foreArm, elR, cols, out);
    }

    private static void parts(R3 r, List<Part> ps, M m, int[] cols, float out) {
        for (Part pt : ps) draw(r, pt.mesh, m, cols[pt.slot], 0, out);
    }

    /** The ball with its 12 dark patches, rolling. */
    static void ball(R3 r, float x, float y, float z, float radius, float spin) {
        build();
        M m = M.t(x, y, z).mul(M.ry(spin)).mul(M.rx(spin * 0.6f)).mul(M.s(radius, radius, radius));
        draw(r, ball, m, 0xFFF7F7F7, 0xFF1A1A1A, radius * 0.12f);
    }

    // ================================================================== goal

    private static Mesh post, bar;

    /** Goal at x = gx (posts at y = 34 ± 3.66), net going back by `depth` (bulge pushes the back). */
    static void goal(R3 r, float gx, float dir, float bulge) {
        if (post == null) {
            post = tube(0, 2.44f, 0.07f, 0.07f, 0.07f, 0.07f, 8, 0xFFFFFFFF);
            bar = tube(-3.73f, 3.73f, 0.07f, 0.07f, 0.07f, 0.07f, 8, 0xFFFFFFFF);
        }
        float y0 = 34 - 3.66f, y1 = 34 + 3.66f, d = 2.0f;
        // net: thin quads (drawn before posts)
        int net = 0xFFDDE3E8;
        float back = gx + dir * (d + bulge);
        for (float yy = y0; yy <= y1 + 0.01f; yy += 0.5f) {
            thinLine(r, gx, yy, 2.44f, back, yy, 2.2f, net);
            thinLine(r, back, yy, 2.2f, back, yy, 0, net);
        }
        for (float zz = 0; zz <= 2.44f; zz += 0.5f) {
            float bx = gx + dir * (d * (1 - zz / 2.44f * 0.1f) + bulge);
            thinLine(r, back, y0, Math.min(zz, 2.2f), back, y1, Math.min(zz, 2.2f), net);
            thinLine(r, gx, y0, zz, bx, y0, Math.min(zz, 2.2f), net);
            thinLine(r, gx, y1, zz, bx, y1, Math.min(zz, 2.2f), net);
        }
        for (float dd = 0; dd <= d; dd += 0.5f) {
            float xx = gx + dir * (dd + bulge * dd / d);
            float zz = 2.44f - 0.24f * dd / d;
            thinLine(r, xx, y0, zz, xx, y1, zz, net);
        }
        draw(r, post, M.t(gx, y0, 0), 0, 0, 0.03f);
        draw(r, post, M.t(gx, y1, 0), 0, 0, 0.03f);
        draw(r, bar, M.t(gx, 34, 2.44f).mul(M.rx((float) Math.PI / 2)), 0, 0, 0.03f);
    }

    /** Advertising boards around the pitch: coloured panels, 0.9 m high. */
    static void boards(R3 r, int accent) {
        int[] cols = {accent, 0xFFFFFFFF, 0xFF1565C0, 0xFF111827, 0xFFE53935, accent, 0xFFFFC107};
        int k = 0;
        for (float y = -3; y < 71; y += 6, k++) {   // behind both goals
            int c = cols[k % cols.length];
            quad(r, 108, y, 108, y + 6, 0.9f, c);
            quad(r, -3, y, -3, y + 6, 0.9f, cols[(k + 3) % cols.length]);
        }
        for (float x = -3; x < 108; x += 6, k++) {  // along the sides
            quad(r, x, -4, x + 6, -4, 0.9f, cols[k % cols.length]);
            quad(r, x, 72, x + 6, 72, 0.9f, cols[(k + 2) % cols.length]);
        }
    }

    private static void quad(R3 r, float x0, float y0, float x1, float y1, float hgt, int col) {
        int c = R3.scale(col, 0.9f);
        r.tri(x0, y0, 0, x1, y1, 0, x1, y1, hgt, c);
        r.tri(x0, y0, 0, x1, y1, hgt, x0, y0, hgt, c);
        int top = R3.scale(col, 1.1f);
        r.tri(x0, y0, hgt, x1, y1, hgt, x1, y1, hgt + 0.08f, top);
        r.tri(x0, y0, hgt, x1, y1, hgt + 0.08f, x0, y0, hgt + 0.08f, top);
    }

    /** A line as a thin camera-facing quad. */
    static void thinLine(R3 r, float x0, float y0, float z0, float x1, float y1, float z1, int col) {
        float th = 0.025f;
        // offset perpendicular to the line and the camera's forward
        float dx = x1 - x0, dy = y1 - y0, dz = z1 - z0;
        float px = dy * r.fz - dz * r.fy, py = dz * r.fx - dx * r.fz, pz = dx * r.fy - dy * r.fx;
        float l = (float) Math.sqrt(px * px + py * py + pz * pz);
        if (l < 1e-6f) return;
        px = px / l * th; py = py / l * th; pz = pz / l * th;
        r.tri(x0 - px, y0 - py, z0 - pz, x0 + px, y0 + py, z0 + pz, x1 + px, y1 + py, z1 + pz, col);
        r.tri(x0 - px, y0 - py, z0 - pz, x1 + px, y1 + py, z1 + pz, x1 - px, y1 - py, z1 - pz, col);
    }

    // ================================================================== pitch texture

    /**
     * Pitch texture (stripes + white lines) covering x in [-10, 115), y in [-10, 78) at `ppm` texels per meter.
     * Returned as {tex, width, height}; origin (-10, -10).
     */
    static int[] pitchTexture(int ppm, int grass1, int grass2, int surround, int line, int[] size) {
        float x0 = -10, y0 = -10;
        int tw = 125 * ppm, th = 88 * ppm;
        int[] tex = new int[tw * th];
        float lw = 0.075f;   // half line width (m)
        for (int j = 0; j < th; j++) {
            float y = y0 + (j + 0.5f) / ppm;
            for (int i = 0; i < tw; i++) {
                float x = x0 + (i + 0.5f) / ppm;
                int c;
                boolean in = x >= -2 && x <= 107 && y >= -2 && y <= 70;
                if (!in) c = surround;
                else c = ((int) Math.floor(x / 5.25f) & 1) == 0 ? grass1 : grass2;
                if (in && onLines(x, y, lw)) c = line;
                tex[j * tw + i] = c;
            }
        }
        size[0] = tw;
        size[1] = th;
        return tex;
    }

    private static boolean onLines(float x, float y, float lw) {
        if (y >= -lw && y <= 68 + lw && (Math.abs(x) < lw || Math.abs(x - 105) < lw || Math.abs(x - 52.5f) < lw)) return true;
        if (x >= -lw && x <= 105 + lw && (Math.abs(y) < lw || Math.abs(y - 68) < lw)) return true;
        float dc = (float) Math.hypot(x - 52.5, y - 34);
        if (Math.abs(dc - 9.15f) < lw || dc < 0.25f) return true;
        for (int e = 0; e < 2; e++) {
            float g = e == 0 ? 0 : 105, dir = e == 0 ? 1 : -1;
            float dx = (x - g) * dir;   // distance into the pitch from this goal line
            // penalty box 16.5 x 40.32, six-yard 5.5 x 18.32
            if (Math.abs(dx - 16.5f) < lw && Math.abs(y - 34) <= 20.16f) return true;
            if (dx >= 0 && dx <= 16.5f && Math.abs(Math.abs(y - 34) - 20.16f) < lw) return true;
            if (Math.abs(dx - 5.5f) < lw && Math.abs(y - 34) <= 9.16f) return true;
            if (dx >= 0 && dx <= 5.5f && Math.abs(Math.abs(y - 34) - 9.16f) < lw) return true;
            float ds = (float) Math.hypot(dx - 11, y - 34);
            if (ds < 0.25f) return true;
            if (dx > 16.5f && Math.abs(ds - 9.15f) < lw) return true;
        }
        return false;
    }
}
