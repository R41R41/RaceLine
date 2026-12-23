package io.github.r41r41.raceline.portal;

import com.renderingportal.api.PortalApi;
import com.renderingportal.api.PortalCrossEvent;
import com.renderingportal.api.PortalEvents;
import com.renderingportal.api.PortalInfo;
import com.renderingportal.api.PortalLink;
import com.renderingportal.api.PortalTransformation;
import io.github.r41r41.raceline.RaceLineMod;
import io.github.r41r41.raceline.core.math.Vec3;
import io.github.r41r41.raceline.core.motion.Xform;
import io.github.r41r41.raceline.ride.RideMath;
import io.github.r41r41.raceline.ride.RidePortal;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;

import java.util.ArrayList;
import java.util.List;

/**
 * ポータルMOD の型に触れる所のすべて。{@link PortalCompat} が、ポータルMOD が入っている時だけ呼ぶ。
 * （ここを直に読み込む物を他に作らない。ポータルMOD が無い環境でクラス読み込みが落ちる。）
 */
final class PortalHooks {
    private PortalHooks() {}

    private static int errors;

    static void register() {
        PortalEvents.BEFORE_CROSS.register(event -> {
            try {
                if (event.clientSide() && event.entity() != null && !event.exit().dimension().equals(event.entity().level().dimension())
                        && isLocalRider(event.entity())) {
                    PortalTransit.mark(); // 向こうの次元へ抜ける: 読み込み画面と乗り直しの案内を出さない
                }
                RidePortal.before(pass(event), event.entity());
            } catch (RuntimeException e) {
                if (errors++ < 5) RaceLineMod.LOGGER.error("[PORTAL] before-cross handler failed", e);
            }
            return true; // 通り抜けを止めない
        });
        PortalEvents.AFTER_CROSS.register(event -> {
            try {
                RidePortal.after(pass(event), event.entity());
                if (!event.clientSide() && event.entity() != null) io.github.r41r41.raceline.hoop.Hoops.throughPortal(event.entity(), pass(event).xform());
            } catch (RuntimeException e) {
                if (errors++ < 5) RaceLineMod.LOGGER.error("[PORTAL] after-cross handler failed", e);
            }
        });
        RidePortal.setCrosser((entity, from, to) -> PortalApi.tryCross(entity, RideMath.mc(from), RideMath.mc(to)));
    }

    static io.github.r41r41.raceline.core.math.Quat poseRotation(net.minecraft.world.entity.Entity e) {
        org.joml.Quaterniondc q = com.renderingportal.api.PortalEntityPose.rotation(e);
        return q == null ? null : new io.github.r41r41.raceline.core.math.Quat(q.w(), q.x(), q.y(), q.z());
    }

    /** この端末のプレイヤー本人か、本人が乗っている乗り物か。 */
    private static boolean isLocalRider(net.minecraft.world.entity.Entity e) {
        if (!e.level().isClientSide()) return false;
        if (e instanceof net.minecraft.world.entity.player.Player p) return p.isLocalPlayer();
        for (net.minecraft.world.entity.Entity r : e.getPassengers()) {
            if (isLocalRider(r)) return true;
        }
        return false;
    }

    private static RidePortal.Pass pass(PortalCrossEvent event) {
        PortalTransformation t = event.transformation();
        Xform x = Xform.of(t.rotationMatrix(), RideMath.core(t.point(net.minecraft.world.phys.Vec3.ZERO)));
        return new RidePortal.Pass(event.clientSide(), event.entrance().id().toString(), event.exit().id().toString(), x);
    }

    static List<PortalCompat.Plate> portals(ServerLevel level) {
        List<PortalCompat.Plate> out = new ArrayList<>();
        for (PortalInfo p : PortalApi.getPortals(level)) out.add(plate(p));
        return out;
    }

    static PortalCompat.Plate place(ServerLevel level, BlockPos anchor, Direction facing, Direction upDir, int width, int height) {
        return PortalApi.place(level, anchor, facing, upDir, width, height).map(PortalHooks::plate).orElse(null);
    }

    static boolean link(MinecraftServer server, PortalCompat.Plate a, PortalCompat.Plate b) {
        PortalInfo ia = find(server, a), ib = find(server, b);
        return ia != null && ib != null && PortalApi.link(server, ia, ib);
    }

    private static PortalInfo find(MinecraftServer server, PortalCompat.Plate p) {
        for (ServerLevel level : server.getAllLevels()) {
            if (!level.dimension().identifier().toString().equals(p.dimension())) continue;
            return PortalApi.getPortal(level, java.util.UUID.fromString(p.id())).orElse(null);
        }
        return null;
    }

    private static PortalCompat.Plate plate(PortalInfo p) {
        PortalLink l = p.link().orElse(null);
        return new PortalCompat.Plate(p.id().toString(), p.dimension().identifier().toString(), v(p.center()), v(p.normal()), v(p.up()),
                (int) Math.round(p.width()), (int) Math.round(p.height()),
                l == null ? null : l.id().toString(), l == null ? null : l.dimension().identifier().toString(),
                l == null ? null : v(l.center()), l == null ? null : v(l.normal()), l == null ? null : v(l.up()),
                l == null ? 0 : (int) Math.round(l.width()), l == null ? 0 : (int) Math.round(l.height()));
    }

    private static Vec3 v(net.minecraft.world.phys.Vec3 v) { return RideMath.core(v); }
}
