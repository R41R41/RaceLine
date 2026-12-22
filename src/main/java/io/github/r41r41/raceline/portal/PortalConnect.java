package io.github.r41r41.raceline.portal;

import io.github.r41r41.raceline.core.track.Frame;
import io.github.r41r41.raceline.core.track.Track;
import io.github.r41r41.raceline.world.ServerTracks;
import net.minecraft.server.level.ServerLevel;

import java.util.ArrayList;
import java.util.List;

/**
 * 道の終わりを、近くのポータルへつなぐ（接合「ポータル経由」を作る）。エディタのキーとコマンドから呼ぶ。ポータルの型は触らない。
 *
 * <p>やり方: 道の終わり近くで、道が走り込む向きに表を向けた、つながっている板を探す（板の面に道が届いていること）。
 * その出口の板の近くを通る道を、同じ次元か向こうの次元から探し、その s を「つなぎ先」にする。
 */
public final class PortalConnect {
    private PortalConnect() {}

    /** 板の面から道までの許す距離（横・高さ）。 */
    static final double REACH = 4.0;
    /** 道の終わりから、板の位置までの許す道のり。 */
    static final double NEAR_END = 24.0;
    /** 出口の板から、つなぎ先の道までの許す距離。 */
    static final double EXIT_REACH = 6.0;

    /** 結果。key は言語キー、args は差し込む物。成功の時 ok = true。 */
    public record Result(boolean ok, String key, Object[] args) {}

    public static Result connectEnd(ServerLevel level, ServerTracks tracks, Track t) {
        if (!PortalCompat.available()) return new Result(false, "raceline.world.cmd.demo_portal.no_portal", new Object[0]);
        String dim = level.dimension().identifier().toString();
        double len = t.length();
        PortalCompat.Plate best = null;
        double bestS = 0, bestDist = Double.MAX_VALUE;
        for (PortalCompat.Plate p : PortalCompat.portals(level)) {
            if (p.linkId() == null) continue;
            Track.Projection pr = t.project(p.center(), len);
            if (pr.s() < len - NEAR_END) continue;
            Frame f = t.frameAt(pr.s());
            if (f.t().dot(p.normal()) >= 0) continue; // the road must run toward the front face
            double d = p.distanceTo(t.positionAt(pr.s()));
            if (d > REACH) continue;
            if (d < bestDist) {
                bestDist = d;
                best = p;
                bestS = pr.s();
            }
        }
        if (best == null) return new Result(false, "raceline.world.cmd.portal.none_near", new Object[]{(int) NEAR_END, t.id()});

        String exitDim = best.linkDimension();
        Track target = null;
        double targetS = 0, targetDist = Double.MAX_VALUE;
        for (Track c : tracks.tracks(exitDim)) {
            Track.Projection pr = c.project(best.linkCenter(), 0);
            double d = c.positionAt(pr.s()).distance(best.linkCenter());
            if (d < targetDist) {
                targetDist = d;
                target = c;
                targetS = pr.s();
            }
        }
        if (target == null || targetDist > EXIT_REACH) return new Result(false, "raceline.world.cmd.portal.no_target", new Object[0]);

        List<Track.Junction> js = new ArrayList<>();
        for (Track.Junction j : t.junctions()) if (!(j.viaPortal() && best.id().equals(j.portalId()))) js.add(j);
        js.add(new Track.Junction(bestS, target.id(), targetS, true, best.id(), exitDim.equals(dim) ? null : exitDim));
        tracks.put(dim, t.withJunctions(js));
        return new Result(true, "raceline.world.cmd.portal.connected", new Object[]{t.id(), best.id().substring(0, 8), target.id()});
    }
}
