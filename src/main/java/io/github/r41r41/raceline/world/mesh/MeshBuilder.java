package io.github.r41r41.raceline.world.mesh;

import io.github.r41r41.raceline.core.math.Vec3;
import io.github.r41r41.raceline.core.track.SurfaceType;

import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.Map;

/** 面（quad）を貯めて {@link TrackMesh.Section} にする道具（Minecraft に頼らない）。座標は origin からの差で持つ。 */
final class MeshBuilder {
    private record Key(SurfaceType surface, TrackMesh.Part part) {}

    private static final class Batch {
        int quads;
        float[] pos = new float[12 * 64];
        float[] uv = new float[8 * 64];
        float[] nrm = new float[3 * 64];
        int[] st = new int[4 * 64];
        int[] color = new int[64];

        void ensure() {
            if (quads * 12 + 12 > pos.length) {
                int cap = quads * 2 + 64;
                pos = Arrays.copyOf(pos, cap * 12);
                uv = Arrays.copyOf(uv, cap * 8);
                nrm = Arrays.copyOf(nrm, cap * 3);
                st = Arrays.copyOf(st, cap * 4);
                color = Arrays.copyOf(color, cap);
            }
        }
    }

    private final Vec3 o;
    private final Map<Key, Batch> batches = new LinkedHashMap<>();

    MeshBuilder(Vec3 origin) { this.o = origin; }

    /**
     * 面を 1 枚足す。p は 4 頂点、stn は各頂点の光の断面、uv は頂点ごとの絵の位置 [u0,v0,u1,v1,...]。
     * 面の表は expect の向き（外積の向きと合わなければ頂点の並びを反転する）。
     */
    void quad(SurfaceType surface, TrackMesh.Part part, Vec3[] p, int[] stn, float[] uv, Vec3 expect, int color) {
        Batch bd = batches.computeIfAbsent(new Key(surface, part), k -> new Batch());
        bd.ensure();
        int q = bd.quads++;
        // 面の法線: 辺の外積。ねじれた面でも向きは合う
        Vec3 nrm = p[1].sub(p[0]).add(p[2].sub(p[3])).cross(p[3].sub(p[0]).add(p[2].sub(p[1]))).normalize();
        boolean flip = nrm.dot(expect) < 0;
        int[] order = flip ? new int[]{0, 3, 2, 1} : new int[]{0, 1, 2, 3};
        if (flip) nrm = nrm.neg();
        for (int v = 0; v < 4; v++) {
            int src = order[v];
            int idx = q * 4 + v;
            bd.pos[idx * 3] = (float) (p[src].x() - o.x());
            bd.pos[idx * 3 + 1] = (float) (p[src].y() - o.y());
            bd.pos[idx * 3 + 2] = (float) (p[src].z() - o.z());
            bd.uv[idx * 2] = uv[src * 2];
            bd.uv[idx * 2 + 1] = uv[src * 2 + 1];
            bd.st[idx] = stn[src];
        }
        bd.nrm[q * 3] = (float) nrm.x();
        bd.nrm[q * 3 + 1] = (float) nrm.y();
        bd.nrm[q * 3 + 2] = (float) nrm.z();
        bd.color[q] = color;
    }

    /** 中心 c、軸 ax,ay,az（互いに直角の単位ベクトル）、半分の大きさ h の箱。絵は 1 ブロック = 1 枚。 */
    void box(TrackMesh.Part part, Vec3 c, Vec3 ax, Vec3 ay, Vec3 az, double hx, double hy, double hz, int station, int color) {
        Vec3[] axes = {ax, ay, az};
        double[] h = {hx, hy, hz};
        for (int i = 0; i < 3; i++) {
            int j = (i + 1) % 3, k = (i + 2) % 3;
            for (int sgn = -1; sgn <= 1; sgn += 2) {
                Vec3 fc = c.add(axes[i].scale(sgn * h[i]));
                Vec3 u = axes[j].scale(h[j]), v = axes[k].scale(h[k]);
                Vec3[] p = {fc.sub(u).sub(v), fc.add(u).sub(v), fc.add(u).add(v), fc.sub(u).add(v)};
                float[] uv = new float[8];
                double[][] su = {{-1, -1}, {1, -1}, {1, 1}, {-1, 1}};
                for (int q = 0; q < 4; q++) {
                    uv[q * 2] = (float) (su[q][0] * h[j]);
                    uv[q * 2 + 1] = (float) (su[q][1] * h[k]);
                }
                quad(SurfaceType.NORMAL, part, p, new int[]{station, station, station, station}, uv, axes[i].scale(sgn), color);
            }
        }
    }

    boolean isEmpty() { return batches.isEmpty(); }

    TrackMesh.Section finish(int firstStation, int lastStation) {
        double minX = Double.MAX_VALUE, minY = Double.MAX_VALUE, minZ = Double.MAX_VALUE;
        double maxX = -Double.MAX_VALUE, maxY = -Double.MAX_VALUE, maxZ = -Double.MAX_VALUE;
        TrackMesh.Batch[] out = new TrackMesh.Batch[batches.size()];
        int k = 0;
        for (Map.Entry<Key, Batch> en : batches.entrySet()) {
            Batch bd = en.getValue();
            for (int q = 0; q < bd.quads * 4; q++) {
                double x = o.x() + bd.pos[q * 3], y = o.y() + bd.pos[q * 3 + 1], z = o.z() + bd.pos[q * 3 + 2];
                minX = Math.min(minX, x); maxX = Math.max(maxX, x);
                minY = Math.min(minY, y); maxY = Math.max(maxY, y);
                minZ = Math.min(minZ, z); maxZ = Math.max(maxZ, z);
            }
            out[k++] = new TrackMesh.Batch(en.getKey().surface(), en.getKey().part(), bd.quads,
                    Arrays.copyOf(bd.pos, bd.quads * 12), Arrays.copyOf(bd.uv, bd.quads * 8),
                    Arrays.copyOf(bd.nrm, bd.quads * 3), Arrays.copyOf(bd.st, bd.quads * 4), Arrays.copyOf(bd.color, bd.quads));
        }
        if (k == 0) { minX = maxX = o.x(); minY = maxY = o.y(); minZ = maxZ = o.z(); }
        double cx = (minX + maxX) / 2, cy = (minY + maxY) / 2, cz = (minZ + maxZ) / 2;
        double r = Math.sqrt(sq(maxX - cx) + sq(maxY - cy) + sq(maxZ - cz)) + 0.01;
        return new TrackMesh.Section(o.x(), o.y(), o.z(), cx, cy, cz, r, firstStation, lastStation, out);
    }

    private static double sq(double x) { return x * x; }
}
