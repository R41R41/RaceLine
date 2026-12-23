package io.github.r41r41.raceline.portal;

import io.github.r41r41.raceline.RaceLineMod;
import io.github.r41r41.raceline.core.math.Vec3;
import io.github.r41r41.raceline.core.track.Track;
import io.github.r41r41.raceline.world.DemoPortalCourse;
import io.github.r41r41.raceline.world.Ground;
import io.github.r41r41.raceline.world.ServerTracks;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;

import java.util.List;

/**
 * ポータル見本コースを世界に作る（板を置く・つなぐ・道を保存する）。ポータルの型は {@link PortalCompat} 越しにしか触らない。
 * 道の形の計算は {@link DemoPortalCourse}（Minecraft に頼らない）。
 */
public final class PortalDemo {
    private PortalDemo() {}

    /** 壁の板の幅・高さ。道の幅（10）より少し広く、ボートが通れる高さ。 */
    static final int WALL_W = 11, WALL_H = 5;
    /** 1 組目の 2 枚の間（横）。道 A と B が重ならない距離。 */
    static final int LATERAL = 64;

    /** @return 失敗の翻訳キー（成功は null）。結果の道の長さは out[0..1]、足元からどれだけ上げたかは out[2] に入る。 */
    /** 見本の作り直しの時に、前の走りで道の上に残った、誰も乗っていないボートを片付ける（保存された置き去りのボート）。 */
    public static int sweepBoats(ServerLevel level, net.minecraft.world.phys.Vec3 center, double radius) {
        net.minecraft.world.phys.AABB box = new net.minecraft.world.phys.AABB(center, center).inflate(radius, 80, radius);
        int n = 0;
        for (net.minecraft.world.entity.Entity e : level.getEntities((net.minecraft.world.entity.Entity) null, box,
                x -> (x.getType().toShortString().endsWith("boat") || x.getType().toShortString().endsWith("horse")) && x.getPassengers().isEmpty())) {
            e.discard();
            n++;
        }
        return n;
    }

    public static String build(ServerLevel level, String id, net.minecraft.world.phys.Vec3 pos, net.minecraft.world.phys.Vec3 look, double[] out) {
        if (!PortalCompat.available()) return "raceline.world.cmd.demo_portal.no_portal";
        sweepBoats(level, pos, 200);
        ServerTracks tracks = ServerTracks.current();
        if (tracks == null) return "raceline.world.cmd.no_server";
        String dim = level.dimension().identifier().toString();

        // 向きは東西南北のどれか（板がブロックに揃うように）
        Direction fd = Math.abs(look.x) > Math.abs(look.z) ? (look.x > 0 ? Direction.EAST : Direction.WEST) : (look.z > 0 ? Direction.SOUTH : Direction.NORTH);
        Direction rd = fd.getClockWise(); // 前の右（上から見て時計まわり）
        Vec3 f = dirVec(fd), nb = dirVec(rd);
        // 壁の板の下の縁 = 足元のブロックの下。道はそれより 0.2 上。道や床の板が地面に入る時は、全体をその分だけ上げる
        int feet = (int) Math.floor(pos.y);
        int y0 = feet + DemoPortalCourse.lift(planAt(pos, feet, f, nb), Ground.of(level));
        out[2] = y0 - feet;
        Vec3 base = new Vec3(Math.floor(pos.x) + 0.5, y0, Math.floor(pos.z) + 0.5);
        double midY = y0 + WALL_H / 2.0;
        Vec3 c1a = new Vec3(base.x(), midY, base.z()).add(f.scale(4 + DemoPortalCourse.A_TO_PLATE));
        Vec3 c1b = c1a.add(nb.scale(LATERAL));

        PortalCompat.Plate p1a = PortalCompat.place(level, PortalCompat.anchorFor(c1a, f.neg(), Vec3.Y, WALL_W, WALL_H), fd.getOpposite(), Direction.UP, WALL_W, WALL_H);
        PortalCompat.Plate p1b = PortalCompat.place(level, PortalCompat.anchorFor(c1b, nb, Vec3.Y, WALL_W, WALL_H), rd, Direction.UP, WALL_W, WALL_H);
        if (p1a == null || p1b == null) {
            RaceLineMod.LOGGER.warn("[PORTAL] demo place failed: p1a={} p1b={} base={} y0={}", p1a != null, p1b != null, base, y0);
            return "raceline.world.cmd.demo_portal.place_failed";
        }

        DemoPortalCourse.Course c = DemoPortalCourse.plan(id + "_a", id + "_b", spec(p1a), spec(p1b));
        // 2 組目: 床（飛んで落ちる所）と天井（A のスタートの上）
        int s = DemoPortalCourse.P2_SIZE;
        PortalCompat.Plate p2a = PortalCompat.place(level, PortalCompat.anchorFor(c.p2a().center(), Vec3.Y, c.p2a().up(), s, s), Direction.UP, dirOf(c.p2a().up()), s, s);
        PortalCompat.Plate p2b = PortalCompat.place(level, PortalCompat.anchorFor(c.p2b().center(), Vec3.Y.neg(), c.p2b().up(), s, s), Direction.DOWN, dirOf(c.p2b().up()), s, s);
        if (p2a == null || p2b == null) {
            RaceLineMod.LOGGER.warn("[PORTAL] demo place failed: p2a={} p2b={} at {} / {}", p2a != null, p2b != null, c.p2a().center(), c.p2b().center());
            return "raceline.world.cmd.demo_portal.place_failed";
        }
        if (!PortalCompat.link(level.getServer(), p1a, p1b) || !PortalCompat.link(level.getServer(), p2a, p2b)) return "raceline.world.cmd.demo_portal.link_failed";

        List<Track> t = DemoPortalCourse.connect(c, spec(p2b), p1a.id(), p2a.id(), null, null);
        for (Track tr : t) tracks.put(dim, tr);
        out[0] = t.get(0).length();
        out[1] = t.get(1).length();
        return null;
    }

    /** 足元の高さが y0 の時の道と板（まだ何も置かない）。 */
    private static DemoPortalCourse.Course planAt(net.minecraft.world.phys.Vec3 pos, int y0, Vec3 f, Vec3 nb) {
        Vec3 c1a = new Vec3(Math.floor(pos.x) + 0.5, y0 + WALL_H / 2.0, Math.floor(pos.z) + 0.5).add(f.scale(4 + DemoPortalCourse.A_TO_PLATE));
        return DemoPortalCourse.plan("a", "b", new DemoPortalCourse.PlateSpec(c1a, f.neg(), Vec3.Y, WALL_W, WALL_H),
                new DemoPortalCourse.PlateSpec(c1a.add(nb.scale(LATERAL)), nb, Vec3.Y, WALL_W, WALL_H));
    }

    /**
     * オーバーワールドとネザーを行き来する見本（板 2 組、どちらも壁、道の上のまま抜ける）。ネザーの道は、通り道の岩を空気に掘ってから作る。
     * 道の名前は id + "_a"（オーバーワールド）、id + "_b"（ネザー）。
     */
    public static String buildNether(ServerLevel level, String id, net.minecraft.world.phys.Vec3 pos, net.minecraft.world.phys.Vec3 look, double[] out) {
        if (!PortalCompat.available()) return "raceline.world.cmd.demo_portal.no_portal";
        ServerTracks tracks = ServerTracks.current();
        if (tracks == null) return "raceline.world.cmd.no_server";
        ServerLevel nether = level.getServer().getLevel(net.minecraft.world.level.Level.NETHER);
        if (nether == null) return "raceline.world.cmd.demo_portal.no_nether";
        String dimA = level.dimension().identifier().toString();
        String dimB = nether.dimension().identifier().toString();
        if (dimA.equals(dimB)) return "raceline.world.cmd.demo_portal.no_nether";
        sweepBoats(level, pos, 200);
        sweepBoats(nether, pos, 200);

        Direction fd = Math.abs(look.x) > Math.abs(look.z) ? (look.x > 0 ? Direction.EAST : Direction.WEST) : (look.z > 0 ? Direction.SOUTH : Direction.NORTH);
        Direction rd = fd.getClockWise();
        Vec3 f = dirVec(fd), nb = dirVec(rd);
        int y0 = (int) Math.floor(pos.y);
        Vec3 base = new Vec3(Math.floor(pos.x) + 0.5, y0, Math.floor(pos.z) + 0.5);
        double midY = y0 + WALL_H / 2.0;
        Vec3 c1a = new Vec3(base.x(), midY, base.z()).add(f.scale(4 + DemoPortalCourse.A_TO_PLATE));
        // ネザー側の B の始まり（板 P1b）。向きは f と同じ
        int ny0 = 70;
        Vec3 c1b = new Vec3(base.x(), ny0 + WALL_H / 2.0, base.z()).add(f.scale(DemoPortalCourse.B_BEFORE));

        // ネザーの道が通る所を空気にする（岩の中を走らない）。脚 1（f 方向）と脚 2（右方向）の 2 つの箱
        double fx = f.x(), fz = f.z(), rx = nb.x(), rz = nb.z();
        double len1 = DemoPortalCourse.B_BEFORE + DemoPortalCourse.N_STRAIGHT1 + DemoPortalCourse.N_RADIUS;
        double len2 = DemoPortalCourse.N_RADIUS + DemoPortalCourse.N_STRAIGHT2 + DemoPortalCourse.N_AFTER;
        // overworld side: take away the plates of earlier builds in the course area (they would catch the boats and link elsewhere)
        clear(level, base, f, nb, -14, DemoPortalCourse.A_TO_PLATE + 30, -12, 12, y0, y0 + (int) WALL_H + 4);
        clear(nether, base, f, nb, -12, len1 + 8, -9, DemoPortalCourse.N_RADIUS + 9, ny0 - 1, ny0 + 9);
        clear(nether, base, f, nb, len1 - DemoPortalCourse.N_RADIUS - 9, len1 + 9, -9, DemoPortalCourse.N_RADIUS + len2 + 9, ny0 - 1, ny0 + 9);

        PortalCompat.Plate p1a = PortalCompat.place(level, PortalCompat.anchorFor(c1a, f.neg(), Vec3.Y, WALL_W, WALL_H), fd.getOpposite(), Direction.UP, WALL_W, WALL_H);
        PortalCompat.Plate p1b = PortalCompat.place(nether, PortalCompat.anchorFor(c1b, f, Vec3.Y, WALL_W, WALL_H), fd, Direction.UP, WALL_W, WALL_H);
        if (p1a == null || p1b == null) return "raceline.world.cmd.demo_portal.place_failed";

        DemoPortalCourse.Course c = DemoPortalCourse.planNether(id + "_a", id + "_b", spec(p1a), spec(p1b));
        // B は f で始まり右へ曲がる。2 つ目の板の向きは右の逆（c.p2a の normal）。板の向きから Direction を出す
        PortalCompat.Plate p2a = PortalCompat.place(nether, PortalCompat.anchorFor(c.p2a().center(), c.p2a().normal(), Vec3.Y, WALL_W, WALL_H),
                dirOf(c.p2a().normal()), Direction.UP, WALL_W, WALL_H);
        PortalCompat.Plate p2b = PortalCompat.place(level, PortalCompat.anchorFor(c.p2b().center(), c.p2b().normal(), Vec3.Y, WALL_W, WALL_H),
                dirOf(c.p2b().normal()), Direction.UP, WALL_W, WALL_H);
        if (p2a == null || p2b == null) return "raceline.world.cmd.demo_portal.place_failed";
        if (!PortalCompat.link(level.getServer(), p1a, p1b) || !PortalCompat.link(level.getServer(), p2a, p2b)) return "raceline.world.cmd.demo_portal.link_failed";

        List<Track> t = DemoPortalCourse.connectNether(c, p1a.id(), p2a.id(), dimA, dimB);
        tracks.put(dimA, t.get(0));
        tracks.put(dimB, t.get(1));
        out[0] = t.get(0).length();
        out[1] = t.get(1).length();
        return null;
    }

    /** base を原点に、前（f）と右（r）の座標で [f0,f1] x [r0,r1]、高さ y0..y1 の箱を空気にする。 */
    private static void clear(ServerLevel lv, Vec3 base, Vec3 f, Vec3 r, double f0, double f1, double r0, double r1, int y0, int y1) {
        java.util.Set<Long> seen = new java.util.HashSet<>();
        net.minecraft.world.level.block.state.BlockState air = net.minecraft.world.level.block.Blocks.AIR.defaultBlockState();
        for (double a = f0; a <= f1; a += 0.5) {
            for (double b = r0; b <= r1; b += 0.5) {
                int x = (int) Math.floor(base.x() + f.x() * a + r.x() * b), z = (int) Math.floor(base.z() + f.z() * a + r.z() * b);
                if (!seen.add(((long) x << 32) ^ (z & 0xffffffffL))) continue;
                for (int y = y0; y <= y1; y++) lv.setBlock(new net.minecraft.core.BlockPos(x, y, z), air, 2 | 16);
            }
        }
    }

    private static DemoPortalCourse.PlateSpec spec(PortalCompat.Plate p) {
        return new DemoPortalCourse.PlateSpec(p.center(), p.normal(), p.up(), p.width(), p.height());
    }

    private static Vec3 dirVec(Direction d) { return new Vec3(d.getStepX(), d.getStepY(), d.getStepZ()); }

    private static Direction dirOf(Vec3 v) { return Direction.getApproximateNearest(v.x(), v.y(), v.z()); }
}
