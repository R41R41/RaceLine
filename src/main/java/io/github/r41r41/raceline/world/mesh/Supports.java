package io.github.r41r41.raceline.world.mesh;

import io.github.r41r41.raceline.core.math.Vec3;

/**
 * 支柱の形を作る（Minecraft に頼らない）。地面の高さ（ground[i] = i 番目の柱の足元の高さ）は描く側が世界から調べて渡す。
 * NaN は「まだ分からない」（描かない）。柱の上との差が小さすぎる所も立てない。
 */
public final class Supports {
    /** 地面が見つからない時の柱の長さ。 */
    public static final double MAX_DEPTH = 40.0;
    private static final double MIN_HEIGHT = 1.2;
    private static final int COLOR = 0xFFE4E4E4;

    private Supports() {}

    /** 柱 i の足元の高さの調べ方（地面を探す範囲の目安）。柱の上から MAX_DEPTH まで。 */
    public static double scanTop(TrackMesh.Support s) { return s.cy(); }

    public static TrackMesh.Section build(TrackMesh mesh, double[] ground) {
        TrackMesh.Support[] sup = mesh.supports;
        Vec3 origin = sup.length > 0 ? new Vec3(sup[0].cx(), sup[0].cy(), sup[0].cz()) : Vec3.ZERO;
        MeshBuilder mb = new MeshBuilder(origin);
        for (int i = 0; i < sup.length; i++) {
            double g = i < ground.length ? ground[i] : Double.NaN;
            TrackMesh.Support s = sup[i];
            if (Double.isNaN(g) || s.cy() - g < MIN_HEIGHT) continue;
            double h = s.cy() - g, half = s.half();
            Vec3 X = Vec3.X, Y = Vec3.Y, Z = Vec3.Z;
            // 柱本体
            mb.box(TrackMesh.Part.SUPPORT, new Vec3(s.cx(), g + h / 2, s.cz()), X, Y, Z, half, h / 2, half, s.station(), COLOR);
            // 足元の台
            mb.box(TrackMesh.Part.SUPPORT, new Vec3(s.cx(), g + 0.15, s.cz()), X, Y, Z, half + 0.18, 0.15, half + 0.18, s.station(), COLOR);
            // 頭（路を受ける所）
            mb.box(TrackMesh.Part.SUPPORT, new Vec3(s.cx(), s.cy() - 0.12, s.cz()), X, Y, Z, half + 0.14, 0.12, half + 0.14, s.station(), COLOR);
            if (s.side()) {
                Vec3 top = new Vec3(s.cx(), s.cy(), s.cz()), at = new Vec3(s.ax(), s.ay(), s.az());
                Vec3 d = at.sub(top);
                double len = d.length();
                if (len > 1e-3) {
                    Vec3 ex = d.scale(1 / len);
                    Vec3 ey = Y.rejectFrom(ex).normalizeOr(Z.rejectFrom(ex).normalize());
                    Vec3 ez = ex.cross(ey).normalize();
                    mb.box(TrackMesh.Part.SUPPORT, top.add(at).scale(0.5), ex, ey, ez, len / 2 + 0.1, 0.16, 0.2, s.station(), COLOR);
                }
            }
        }
        if (mb.isEmpty()) return null;
        return mb.finish(0, 0);
    }
}
