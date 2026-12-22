package io.github.r41r41.raceline.portal;

import io.github.r41r41.raceline.RaceLineMod;
import io.github.r41r41.raceline.core.math.Vec3;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;

import java.util.List;

/**
 * ポータルMOD（RenderingPortalMod）との任意のつなぎ。このクラスはポータルの型を一切参照しない（ポータルMOD が無くても読み込める）。
 * ポータルの型を触る物は {@link PortalHooks} に分け、ポータルMOD が入っている時だけ、ここから呼ぶ（そうでなければクラスが読み込まれない）。
 */
public final class PortalCompat {
    private PortalCompat() {}

    public static final String MOD_ID = "renderingportalmod";

    private static final boolean AVAILABLE = FabricLoader.getInstance().isModLoaded(MOD_ID);
    private static boolean broken;

    /** ポータル 1 枚の写し（ポータルMOD の PortalInfo を、型を使わずに持つ）。link* は出口（つながっていなければ linkId が null）。 */
    public record Plate(String id, String dimension, Vec3 center, Vec3 normal, Vec3 up, int width, int height,
                        String linkId, String linkDimension, Vec3 linkCenter, Vec3 linkNormal, Vec3 linkUp, int linkWidth, int linkHeight) {
        public Vec3 right() { return normal.cross(up); }

        /** 板（長方形）の上の点までの、最も近い距離。 */
        public double distanceTo(Vec3 p) {
            Vec3 d = p.sub(center);
            double x = Math.max(0, Math.abs(d.dot(right())) - width / 2.0);
            double y = Math.max(0, Math.abs(d.dot(up)) - height / 2.0);
            double z = d.dot(normal);
            return Math.sqrt(x * x + y * y + z * z);
        }

        /** Does the way from a to b lead through this plate (give or take {@code margin} at its edges), and on to somewhere? */
        public boolean leadsThrough(Vec3 a, Vec3 b, double margin) {
            if (linkId == null) return false;
            double za = a.sub(center).dot(normal), zb = b.sub(center).dot(normal);
            if (za == zb || za * zb > 0) return false;
            Vec3 d = a.add(b.sub(a).scale(za / (za - zb))).sub(center);
            return Math.abs(d.dot(right())) <= width / 2.0 + margin && Math.abs(d.dot(up)) <= height / 2.0 + margin;
        }
    }

    /** ポータルMOD が入っていて、つなぎが働いているか。 */
    public static boolean available() { return AVAILABLE && !broken; }

    /** RaceLineMod から 1 回。ポータルMOD があれば、通り抜けの前後を聞くようにする。 */
    public static void init() {
        if (!AVAILABLE) {
            RaceLineMod.LOGGER.info("portal mod not installed: portal junctions are switched off (roads still work)");
            return;
        }
        try {
            PortalHooks.register();
            RaceLineMod.LOGGER.info("portal mod found: roads can continue through portals");
        } catch (LinkageError | RuntimeException e) {
            broken = true;
            RaceLineMod.LOGGER.warn("portal mod found but its API did not match; portal junctions are off", e);
        }
    }

    /** そのディメンションに読み込まれているポータル。ポータルMOD が無ければ空。 */
    public static List<Plate> portals(ServerLevel level) {
        return available() ? PortalHooks.portals(level) : List.of();
    }

    /** 板を 1 枚置く（サーバー）。失敗・ポータルMOD 無しは null。 */
    public static Plate place(ServerLevel level, BlockPos anchor, Direction facing, Direction upDir, int width, int height) {
        return available() ? PortalHooks.place(level, anchor, facing, upDir, width, height) : null;
    }

    /** 2 枚を互いにつなぐ（別のディメンションでもよい）。 */
    public static boolean link(MinecraftServer server, Plate a, Plate b) {
        return available() && PortalHooks.link(server, a, b);
    }

    private static boolean poseBroken;

    /**
     * ポータルの向こうの絵の中に、本人の乗り物と乗り手が「写した姿」で置かれている間の、門の回転（描画スレッドだけ）。
     * 道の枠の向きは入口側の物なので、描く時はこれを掛ける。写した姿でない実体は null。
     */
    public static io.github.r41r41.raceline.core.math.Quat poseRotation(net.minecraft.world.entity.Entity e) {
        if (!available() || poseBroken) return null;
        try {
            return PortalHooks.poseRotation(e);
        } catch (LinkageError err) {
            poseBroken = true; // 古いポータルMOD: 向こうの絵の中の船の向きだけが合わない
            return null;
        }
    }

    /** 板の大きさと向きから、置く錨のブロックを出す（板の面がブロックの中心を通る）。center は板の中心。 */
    public static BlockPos anchorFor(Vec3 center, Vec3 normal, Vec3 up, int width, int height) {
        Vec3 right = normal.cross(up);
        double rightOffset = (minIndex(width) + maxIndex(width)) * 0.5;
        double upOffset = (height - 1.0) * 0.5;
        Vec3 anchorCenter = center.sub(right.scale(rightOffset)).sub(up.scale(upOffset));
        return BlockPos.containing(anchorCenter.x(), anchorCenter.y(), anchorCenter.z());
    }

    private static int minIndex(int width) { return -((width - 1) / 2); }

    private static int maxIndex(int width) { return minIndex(width) + width - 1; }
}
