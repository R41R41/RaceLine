package io.github.r41r41.raceline.world.mesh;

import io.github.r41r41.raceline.core.track.SurfaceType;
import io.github.r41r41.raceline.core.track.Track;

/**
 * 道の帯のメッシュ（Minecraft に頼らない。作った後は変えない）。
 *
 * <p>道を弧長の順の「断面（station）」に刻み、連続する断面を区間（Section、約 20 ブロック）にまとめる。
 * 区間は路面ごとの束（Batch）を持つ。1 つの面（quad）は頂点 4 つで、頂点の並びは
 * [断面 i の左, 断面 i の右, 断面 i+1 の右, 断面 i+1 の左]（表から見て反時計回り）。
 * 光は断面ごとに 1 つ（{@link Batch#st} が各頂点の断面の番号を指す）なので、光だけを後から差し替えられる。
 */
public final class TrackMesh {
    public final Track track;
    /** 断面ごとの位置・上向き（光を引く場所の計算に使う）。 */
    public final double[] stX, stY, stZ, stNx, stNy, stNz;
    public final Section[] sections;
    /** 道の下の支柱の候補（地面の高さは描く側が決める。{@link Supports}）。 */
    public final Support[] supports;
    public final int stationCount;
    public final int quadCount;

    TrackMesh(Track track, double[] stX, double[] stY, double[] stZ, double[] stNx, double[] stNy, double[] stNz,
              Section[] sections, Support[] supports) {
        this.track = track;
        this.stX = stX; this.stY = stY; this.stZ = stZ;
        this.stNx = stNx; this.stNy = stNy; this.stNz = stNz;
        this.stationCount = stX.length;
        this.sections = sections;
        this.supports = supports;
        int q = 0;
        for (Section s : sections) for (Batch b : s.batches) q += b.quads;
        this.quadCount = q;
    }

    /** 面の使い道。描く時のテクスチャが変わる（路面は路面の絵、他は決まった絵）。 */
    public enum Part { ROAD, WALL, STRIPE, SUPPORT }

    /**
     * 支柱 1 本の候補。柱の上の中心 (cx,cy,cz)、柱の太さの半分 half。side なら、柱の上から路の縁の点 (ax,ay,az) へ腕を渡す。
     * station は光を借りる断面。
     */
    public record Support(int station, double cx, double cy, double cz, double half, boolean side, double ax, double ay, double az) {}

    /** 連続する断面の区間。座標は origin からの差（float）。bounds は世界座標の球。 */
    public static final class Section {
        public final double ox, oy, oz;
        public final double cx, cy, cz, radius;
        public final int firstStation, lastStation;
        public final Batch[] batches;

        Section(double ox, double oy, double oz, double cx, double cy, double cz, double radius,
                int firstStation, int lastStation, Batch[] batches) {
            this.ox = ox; this.oy = oy; this.oz = oz;
            this.cx = cx; this.cy = cy; this.cz = cz; this.radius = radius;
            this.firstStation = firstStation; this.lastStation = lastStation;
            this.batches = batches;
        }
    }

    /** 同じ路面の面の束。quad q の頂点 v は pos[(q*4+v)*3 ..]、uv[(q*4+v)*2 ..]、nrm[q*3 ..]、st[q*4+v]。 */
    public static final class Batch {
        public final SurfaceType surface;
        public final Part part;
        public final int quads;
        public final float[] pos;
        public final float[] uv;
        public final float[] nrm;
        public final int[] st;
        /** quad ごとの色（ARGB）。 */
        public final int[] color;

        Batch(SurfaceType surface, Part part, int quads, float[] pos, float[] uv, float[] nrm, int[] st, int[] color) {
            this.surface = surface;
            this.part = part;
            this.quads = quads;
            this.pos = pos; this.uv = uv; this.nrm = nrm; this.st = st; this.color = color;
        }
    }
}
