package io.github.r41r41.raceline.core.piece;

import io.github.r41r41.raceline.core.math.Vec3;

/**
 * 部品をつなぐ時の「今いる所」。位置 pos、進む向き t、基準の上 ref（道の形の基準。カーブはこの軸まわりに曲がる）、
 * バンク bank（ref から面の法線をひねる角。進む向きの右へ倒れる向きが正、ラジアン）。
 * ref を面の法線と分けて持つのは、バンクを 90° にしても（壁になっても）カーブが水平のまま曲がるため。
 */
public record Pose(Vec3 pos, Vec3 t, Vec3 ref, double bank) {

    public static Pose start(Vec3 pos, Vec3 forward, Vec3 up) {
        Vec3 t = forward.normalize();
        Vec3 r = up.rejectFrom(t).normalizeOr(t.anyPerpendicular());
        return new Pose(pos, t, r, 0);
    }

    /** 右（t × ref）。 */
    public Vec3 right() { return t.cross(ref); }

    /** 面の法線（バンクを含む）。 */
    public Vec3 normal() {
        return ref.scale(StrictMath.cos(bank)).add(right().scale(StrictMath.sin(bank))).normalize();
    }
}
