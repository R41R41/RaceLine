package io.github.r41r41.raceline.core.track;

import io.github.r41r41.raceline.core.math.Quat;
import io.github.r41r41.raceline.core.math.Vec3;

/**
 * 弧長 s での道の断面のフレーム。T 前（進む向き）、N 上（面の法線）、B 右（T × N）。右手系。
 * 曲率は dT/ds = kN·N + kB·B。kN は面の法線方向に曲がる量（ループの内側へ曲がる向きが正）、
 * kB は面の中で曲がる量（右へ曲がるが正）。tau は面が前へ進むほど N が B 方向へ倒れる量（ひねり。dN/ds = -kN·T + tau·B）。
 */
public record Frame(double s, Vec3 pos, Vec3 t, Vec3 n, Vec3 b,
                    double kN, double kB, double tau,
                    double width, SurfaceType surface, Rails rails) {

    /** 道の座標 (u, h) のワールド位置。 */
    public Vec3 at(double u, double h) {
        return pos.add(b.scale(u)).add(n.scale(h));
    }

    /** 向きの四元数。ローカル +X=左（-B）、+Y=上（N）、+Z=前（T）（Minecraft のエンティティの軸）。 */
    public Quat orientation() {
        return Quat.fromBasis(b.neg(), n, t);
    }

    /** 面の中で、T から B へ psi ラジアン回した向き。 */
    public Vec3 headingVector(double psi) {
        return t.scale(StrictMath.cos(psi)).add(b.scale(StrictMath.sin(psi)));
    }

    /** 全体の曲率の大きさ（1/半径）。 */
    public double curvature() {
        return Math.sqrt(kN * kN + kB * kB);
    }
}
