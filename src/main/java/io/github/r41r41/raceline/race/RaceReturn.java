package io.github.r41r41.raceline.race;

import io.github.r41r41.raceline.RaceLineMod;
import io.github.r41r41.raceline.core.math.Vec3;
import io.github.r41r41.raceline.core.track.Track;
import io.github.r41r41.raceline.ride.RideDriver;
import io.github.r41r41.raceline.ride.RideMath;
import io.github.r41r41.raceline.world.TrackLookups;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.phys.AABB;

import java.util.Set;

/**
 * Where a human goes when the race takes the vehicle away. A road can hang in the air: whoever cannot fly would fall off it, or stand on it with no
 * way down. With ground right below, they stay where they are; else they go back to where they were before the race put them on the grid.
 */
final class RaceReturn {
    private RaceReturn() {}

    /** Ground this far below the feet is good enough (no fall damage). */
    static final int SAFE_DROP = 3;
    /** Someone who has left the vehicle and is further from any road than this went away on their own. */
    static final double NEAR_ROAD = 8;

    /** The place before the race. */
    record Spot(ServerLevel level, double x, double y, double z, float yaw, float pitch, boolean flying) {
        static Spot of(ServerPlayer p) {
            return new Spot(p.level(), p.getX(), p.getY(), p.getZ(), p.getYRot(), p.getXRot(), p.getAbilities().flying);
        }
    }

    /** Where to put the player, or null: they stay where they are. Must be asked while the player still sits in the vehicle. */
    static Spot target(ServerPlayer p, Spot back) {
        if (back == null || p.isDeadOrDying() || p.isSpectator() || p.isFallFlying() || p.getAbilities().flying) return null;
        if (!p.isPassenger() && !nearRoad(p)) return null;
        if (!Double.isNaN(ground(p, p.level(), p.getX(), p.getY(), p.getZ(), SAFE_DROP))) return null;
        // they may have been in the air before the race too (a jump, flying that is not allowed any more): then the ground right below that place
        if (back.flying && p.getAbilities().mayfly || onRoad(back)) return back;
        double y = ground(p, back.level, back.x, back.y, back.z, 4096);
        if (Double.isNaN(y)) return null;
        return back.y - y <= SAFE_DROP ? back : new Spot(back.level, back.x, y, back.z, back.yaw, back.pitch, false);
    }

    /** The vehicle is gone already: puts the player back where they were before the race. */
    static void send(ServerPlayer p, Spot back) {
        RaceLineMod.LOGGER.info("[RACE] {} is in the air at {},{},{} ({}): back to {},{},{} ({})", p.getGameProfile().name(), Math.round(p.getX()), Math.round(p.getY()),
                Math.round(p.getZ()), RideDriver.dimensionId(p.level()), Math.round(back.x), Math.round(back.y), Math.round(back.z), RideDriver.dimensionId(back.level));
        p.stopRiding();
        p.setDeltaMovement(net.minecraft.world.phys.Vec3.ZERO);
        p.fallDistance = 0;
        p.teleportTo(back.level, back.x, back.y, back.z, Set.of(), back.yaw, back.pitch, true);
        if (back.flying && p.getAbilities().mayfly) {
            p.getAbilities().flying = true;
            p.onUpdateAbilities();
        }
    }

    private static boolean nearRoad(ServerPlayer p) {
        Vec3 at = RideMath.core(p.position());
        for (Track t : TrackLookups.server().tracks(RideDriver.dimensionId(p.level()))) if (t.nearest(at, NEAR_ROAD) != null) return true;
        return false;
    }

    /** Standing on a road: it carries them again. */
    private static boolean onRoad(Spot b) {
        Vec3 at = new Vec3(b.x, b.y, b.z);
        for (Track t : TrackLookups.server().tracks(RideDriver.dimensionId(b.level))) {
            Track.Projection pr = t.nearest(at, 3.0);
            if (pr != null && Math.abs(pr.h()) <= RideDriver.CAPTURE_H && Math.abs(pr.u()) <= t.frameAt(pr.s()).width() / 2 - 0.2) return true;
        }
        return false;
    }

    /** Height of the first thing to stand on (or water) at most {@code max} blocks below the feet; NaN if there is none, or lava comes first. */
    private static double ground(ServerPlayer p, ServerLevel level, double x, double y, double z, int max) {
        level.getChunkAt(BlockPos.containing(x, y, z)); // the place before the race may have been unloaded meanwhile
        double half = p.getBbWidth() / 2 - 0.05;
        for (int d = 0; d <= max && y - d >= level.getMinY() - 1; d++) {
            var fluid = level.getFluidState(BlockPos.containing(x, y - d, z));
            if (fluid.is(FluidTags.LAVA)) return Double.NaN;
            if (fluid.is(FluidTags.WATER)) return y - d;
            if (d == 0) continue;
            double top = Double.NaN;
            for (var shape : level.getBlockCollisions(p, new AABB(x - half, y - d, z - half, x + half, y - d + 1, z + half))) {
                double h = shape.max(net.minecraft.core.Direction.Axis.Y);
                if (Double.isNaN(top) || h > top) top = h;
            }
            if (!Double.isNaN(top)) return top;
        }
        return Double.NaN;
    }
}
