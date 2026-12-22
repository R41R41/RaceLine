package io.github.r41r41.raceline.client.race;

import com.mojang.blaze3d.vertex.PoseStack;
import io.github.r41r41.raceline.core.math.Quat;
import io.github.r41r41.raceline.core.math.Vec3;
import io.github.r41r41.raceline.core.track.Frame;
import io.github.r41r41.raceline.core.track.Track;
import io.github.r41r41.raceline.race.RacePayloads;
import io.github.r41r41.raceline.world.TrackLookups;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.OrderedSubmitNodeCollector;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import org.joml.Quaternionf;

import java.util.ArrayList;
import java.util.List;

/**
 * What the race draws in the world: the gates (a pillar pair and a bar per path gate, a chequered strip at the line, a ring
 * for each free gate) and the ghost of the best lap. All of it is translucent boxes submitted through Mojang's render types,
 * like the road itself, so it works on every renderer backend.
 */
final class RaceWorldRender {
    private RaceWorldRender() {}

    private static final int FULL_BRIGHT = 0xF000F0;
    private static final double GATE_VIEW = 220.0;
    private static final Identifier WHITE = Identifier.withDefaultNamespace("textures/block/white_concrete.png");

    private record Quad(float[] p, float nx, float ny, float nz, int color) {}

    /** A box centred at c with orthonormal axes a, b, c3 and half sizes. Both sides of every face (the cull state is not known). */
    private static void box(List<Quad> out, Vec3 cam, Vec3 centre, Vec3 ax, Vec3 ay, Vec3 az, double hx, double hy, double hz, int color) {
        Vec3[] axes = {ax, ay, az};
        double[] h = {hx, hy, hz};
        for (int i = 0; i < 3; i++) {
            int j = (i + 1) % 3, k = (i + 2) % 3;
            for (int sgn = -1; sgn <= 1; sgn += 2) {
                Vec3 fc = centre.add(axes[i].scale(sgn * h[i]));
                Vec3 u = axes[j].scale(h[j]), v = axes[k].scale(h[k]);
                Vec3 n = axes[i].scale(sgn);
                float[] p = new float[12];
                Vec3[] corners = {fc.sub(u).sub(v), fc.add(u).sub(v), fc.add(u).add(v), fc.sub(u).add(v)};
                for (int q = 0; q < 4; q++) {
                    p[q * 3] = (float) (corners[q].x() - cam.x());
                    p[q * 3 + 1] = (float) (corners[q].y() - cam.y());
                    p[q * 3 + 2] = (float) (corners[q].z() - cam.z());
                }
                out.add(new Quad(p, (float) n.x(), (float) n.y(), (float) n.z(), color));
                float[] r = new float[12];
                for (int q = 0; q < 4; q++) System.arraycopy(p, (3 - q) * 3, r, q * 3, 3);
                out.add(new Quad(r, (float) -n.x(), (float) -n.y(), (float) -n.z(), color));
            }
        }
    }

    static void collect(OrderedSubmitNodeCollector collector, PoseStack poseStack, net.minecraft.world.phys.Vec3 camMc, Quaternionf orientation) {
        RacePayloads.Hud hud = RaceClientState.hud;
        RacePayloads.InfoS2C info = RaceClientState.info;
        Minecraft mc = Minecraft.getInstance();
        ClientLevel level = mc.level;
        if (level == null || hud == null || info == null || !info.active() || hud.phase() == RacePayloads.PHASE_NONE) return;
        if (!info.dimension().equals(level.dimension().identifier().toString())) return;
        Track track = TrackLookups.client().get(info.dimension(), info.trackId());
        if (track == null) return;
        Vec3 cam = new Vec3(camMc.x, camMc.y, camMc.z);
        List<Quad> quads = new ArrayList<>();
        gates(quads, cam, track, info);
        Vec3 ghostAt = null;
        if (hud.phase() == RacePayloads.PHASE_RUNNING && RaceClientConfig.ghost()) ghostAt = ghost(quads, cam, hud);
        if (quads.isEmpty()) return;
        collector.submitCustomGeometry(poseStack, RenderTypes.entityTranslucent(WHITE), (pose, consumer) -> {
            for (Quad q : quads) {
                for (int k = 0; k < 4; k++) {
                    consumer.addVertex(pose, q.p()[k * 3], q.p()[k * 3 + 1], q.p()[k * 3 + 2])
                            .setColor(q.color())
                            .setUv(k == 1 || k == 2 ? 1f : 0f, k >= 2 ? 1f : 0f)
                            .setOverlay(OverlayTexture.NO_OVERLAY)
                            .setLight(FULL_BRIGHT)
                            .setNormal(pose, q.nx(), q.ny(), q.nz());
                }
            }
        });
        if (ghostAt != null) ghostLabel(collector, poseStack, ghostAt, cam, orientation);
    }

    // ---------------------------------------------------------------- gates

    private static final int GATE = 0xB000E5FF, LINE = 0xC0FFD000, RING = 0xC0FF40FF, WHITE_C = 0xD0FFFFFF, BLACK_C = 0xD0101010;

    private static void gates(List<Quad> out, Vec3 cam, Track track, RacePayloads.InfoS2C info) {
        int g = Math.max(1, info.gateCount());
        for (int k = 0; k < g; k++) {
            double lapPos = k * info.lapLen() / g;
            double s = info.lineS() + lapPos;
            if (info.closed()) s = s - info.trackLength() * Math.floor(s / info.trackLength());
            Frame f = track.frameAt(s);
            if (f.pos().sub(cam).lengthSq() > GATE_VIEW * GATE_VIEW) continue;
            double w = f.width();
            boolean line = k == 0;
            int col = line ? LINE : GATE;
            box(out, cam, f.at(-w / 2, 1.6), f.b(), f.n(), f.t(), 0.14, 1.6, 0.14, col);
            box(out, cam, f.at(w / 2, 1.6), f.b(), f.n(), f.t(), 0.14, 1.6, 0.14, col);
            box(out, cam, f.at(0, 3.2), f.b(), f.n(), f.t(), w / 2, 0.12, 0.12, col);
            if (line) {
                int cells = 8;
                for (int i = 0; i < cells; i++) {
                    for (int row = 0; row < 2; row++) {
                        double u = -w / 2 + (i + 0.5) * w / cells;
                        Vec3 c = f.at(u, 0.05).add(f.t().scale((row - 0.5) * 0.5));
                        box(out, cam, c, f.b(), f.n(), f.t(), w / cells / 2, 0.03, 0.25, ((i + row) & 1) == 0 ? WHITE_C : BLACK_C);
                    }
                }
            }
        }
        for (double[] r : info.rings()) {
            Vec3 c = new Vec3(r[0], r[1], r[2]);
            if (c.sub(cam).lengthSq() > GATE_VIEW * GATE_VIEW * 4) continue;
            double rad = r[3];
            Vec3 n = new Vec3(r[4], r[5], r[6]).normalizeOr(Vec3.Z);
            Vec3 e1 = n.anyPerpendicular().normalize();
            Vec3 e2 = n.cross(e1).normalize();
            int seg = 20;
            for (int j = 0; j < seg; j++) {
                double th = 2 * Math.PI * j / seg;
                Vec3 dir = e1.scale(Math.cos(th)).add(e2.scale(Math.sin(th)));
                Vec3 tan = e1.scale(-Math.sin(th)).add(e2.scale(Math.cos(th)));
                box(out, cam, c.add(dir.scale(rad)), tan, dir, n, rad * Math.PI / seg * 1.1, 0.18, 0.18, RING);
            }
        }
    }

    // ---------------------------------------------------------------- ghost

    private static final int GHOST_HULL = 0x5890E8FF, GHOST_EDGE = 0xFF50F0FF, GHOST_BEAM = 0xA060F0FF;

    /**
     * The best lap, drawn as a translucent boat (floor, four walls, a raised bow) with a bright edge frame that is a little
     * larger than a real boat, so it stays visible when it overlaps your own boat, plus a thin beam above it and a name label.
     * Returns where the label goes (null when there is no ghost right now).
     */
    private static Vec3 ghost(List<Quad> out, Vec3 cam, RacePayloads.Hud hud) {
        float[] d = RaceClientState.ghost;
        if (d == null || d.length < 14 || hud.lapStartMs() < 0 || hud.finished()) return null;
        double t = (RaceClientState.raceMsNow() - hud.lapStartMs()) / 50.0;
        int n = d.length / 7;
        if (t < 0 || t >= n - 1) return null;
        int i = (int) Math.floor(t);
        double f = t - i;
        int a = i * 7, b = a + 7;
        Vec3 p = new Vec3(d[a] + (d[b] - d[a]) * f, d[a + 1] + (d[b + 1] - d[a + 1]) * f, d[a + 2] + (d[b + 2] - d[a + 2]) * f);
        Quat qa = new Quat(d[a + 3], d[a + 4], d[a + 5], d[a + 6]);
        Quat qb = new Quat(d[b + 3], d[b + 4], d[b + 5], d[b + 6]);
        Quat q = qa.slerp(qb, f);
        // local axes: +X left, +Y up, +Z forward
        Vec3 ax = q.rotate(Vec3.X), ay = q.rotate(Vec3.Y), az = q.rotate(Vec3.Z);
        // hull (a little bigger than the vanilla boat: 1.375 wide)
        double hw = 0.74, hl = 0.95, wallT = 0.05;
        box(out, cam, loc(p, ax, ay, az, 0, 0.12, 0), ax, ay, az, hw, 0.04, hl, GHOST_HULL);                       // floor
        box(out, cam, loc(p, ax, ay, az, hw, 0.38, 0), ax, ay, az, wallT, 0.26, hl, GHOST_HULL);                   // left wall
        box(out, cam, loc(p, ax, ay, az, -hw, 0.38, 0), ax, ay, az, wallT, 0.26, hl, GHOST_HULL);                  // right wall
        box(out, cam, loc(p, ax, ay, az, 0, 0.38, -hl), ax, ay, az, hw, 0.26, wallT, GHOST_HULL);                  // stern
        box(out, cam, loc(p, ax, ay, az, 0, 0.46, hl), ax, ay, az, hw, 0.34, wallT, GHOST_HULL);                   // bow wall (higher)
        // edge frame: the rim and the corner posts, thicker and a bit higher than the hull
        double e = 0.035, top = 0.66, fr = 0.07;
        double[][] corners = {{hw + fr, -hl - fr}, {-hw - fr, -hl - fr}, {-hw - fr, hl + fr}, {hw + fr, hl + fr}};
        for (int k = 0; k < 4; k++) {
            double[] c0 = corners[k], c1 = corners[(k + 1) % 4];
            Vec3 m = loc(p, ax, ay, az, (c0[0] + c1[0]) / 2, top, (c0[1] + c1[1]) / 2);
            boolean alongZ = Math.abs(c0[0] - c1[0]) < 1e-9;
            box(out, cam, m, ax, ay, az, alongZ ? e : Math.abs(c0[0] - c1[0]) / 2 + e, e, alongZ ? Math.abs(c0[1] - c1[1]) / 2 + e : e, GHOST_EDGE);
            box(out, cam, loc(p, ax, ay, az, c0[0], (top + 0.1) / 2, c0[1]), ax, ay, az, e, (top - 0.1) / 2, e, GHOST_EDGE);
            // the keel line on the floor too, so a side-on view still reads as a boat
            box(out, cam, loc(p, ax, ay, az, (c0[0] + c1[0]) / 2, 0.1, (c0[1] + c1[1]) / 2), ax, ay, az,
                    alongZ ? e : Math.abs(c0[0] - c1[0]) / 2 + e, e, alongZ ? Math.abs(c0[1] - c1[1]) / 2 + e : e, GHOST_EDGE);
        }
        box(out, cam, loc(p, ax, ay, az, 0, 0.9, hl + 0.3), ax, ay, az, 0.18, 0.18, 0.3, GHOST_EDGE); // bow marker
        // a thin vertical beam above the boat (world up), so it can be found from afar and from the front
        box(out, cam, p.add(Vec3.Y.scale(1.5)), Vec3.X, Vec3.Y, Vec3.Z, 0.04, 0.9, 0.04, GHOST_BEAM);
        return p.add(Vec3.Y.scale(2.6));
    }

    private static Vec3 loc(Vec3 p, Vec3 ax, Vec3 ay, Vec3 az, double x, double y, double z) {
        return p.add(ax.scale(x)).add(ay.scale(y)).add(az.scale(z));
    }

    /** The name above the ghost: always faces the camera and shows through blocks. */
    private static void ghostLabel(OrderedSubmitNodeCollector collector, PoseStack poseStack, Vec3 at, Vec3 cam, Quaternionf orientation) {
        Minecraft mc = Minecraft.getInstance();
        double dist = at.sub(cam).length();
        if (dist > 160) return;
        Component text = Component.translatable("raceline.race.ghost.label", RaceHud.time(RaceClientState.ghostLapMs));
        float scale = (float) Math.max(0.025, 0.025 * dist / 14.0); // keeps it readable from a distance
        poseStack.pushPose();
        poseStack.translate(at.x() - cam.x(), at.y() - cam.y(), at.z() - cam.z());
        poseStack.mulPose(new org.joml.Matrix4f().rotation(orientation));
        poseStack.scale(scale, -scale, scale);
        collector.submitText(poseStack, -mc.font.width(text) / 2f, 0, text.getVisualOrderText(), false,
                net.minecraft.client.gui.Font.DisplayMode.SEE_THROUGH, FULL_BRIGHT, 0xFF80F4FF, 0x90000000, 0);
        poseStack.popPose();
    }
}
