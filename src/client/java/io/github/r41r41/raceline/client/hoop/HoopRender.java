package io.github.r41r41.raceline.client.hoop;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import io.github.r41r41.raceline.core.math.Vec3;
import io.github.r41r41.raceline.hoop.HoopPayloads;
import io.github.r41r41.raceline.hoop.Hoops;
import io.github.r41r41.raceline.hoop.logic.Hoop;
import io.github.r41r41.raceline.hoop.logic.HoopCourse;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.renderer.OrderedSubmitNodeCollector;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.resources.Identifier;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.HitResult;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.List;

/**
 * Draws the hoops: bright tubes with a dark edge (so that they stand out against the sky) and light around them, coloured by what they mean. Gold is
 * only for one thing: the hoop to go for next, in every kind of course. It also has an arrow and its distance, seen through walls. The ones already
 * passed are faint.
 */
final class HoopRender {
    private HoopRender() {}

    static final int START = 0x3DDC84, NEXT = 0xFFC93C, PLAIN = 0x29B6FF, SELECTED = 0xFF9130, HOVER = 0xFFFFFF;
    private static final int FULL_BRIGHT = 0xF000F0;
    private static final double VIEW = 224, VIEW_NEXT = 640;
    private static final Identifier WHITE = Identifier.fromNamespaceAndPath("raceline", "textures/misc/white.png");

    /** The colour of what a hoop is worth. No gold (the next hoop), no green (the start). */
    static int pointColor(int points) { return points <= 10 ? 0x29B6FF : points <= 20 ? 0xA76BFF : points <= 30 ? 0xFF63C4 : points <= 50 ? 0xFF4A4A : 0xFFFFFF; }

    /** In place of a colour: all of them, going around. For the hoops that are worth the most. */
    private static final int RAINBOW = -1;

    private static int ringColor(int points) { return points > 50 ? RAINBOW : pointColor(points); }

    static int rainbow(double angle) {
        double a = angle * 2 + System.nanoTime() / 1e9 * 1.6;
        int out = 0;
        for (int k = 0; k < 3; k++) out |= (int) Math.round(255 * (0.62 + 0.38 * Math.cos(a - k * 2 * Math.PI / 3))) << 16 - 8 * k;
        return out;
    }

    private static int argb(int rgb, double alpha) { return (int) Math.round(Math.max(0, Math.min(1, alpha)) * 255) << 24 | rgb & 0xFFFFFF; }

    private static int mix(int a, int b, double t) {
        int out = 0;
        for (int s = 0; s <= 16; s += 8) out |= (int) Math.round((a >> s & 255) * (1 - t) + (b >> s & 255) * t) << s;
        return out;
    }

    private enum Look {
        /** A solid tube: white in the middle, its colour at the edge. */
        TUBE,
        /** The dark edge around a tube: only what is seen beside it. */
        EDGE,
        /** Light around a tube, fading outwards: only what is seen beside it. */
        HALO,
        /** A see-through tube in one colour. */
        FAINT,
        /** The disk inside the circle. */
        DISK,
        /** A rod from the centre along the normal. */
        ROD;

        boolean solid() { return this == TUBE || this == EDGE; }
    }

    private record Shape(Look look, Vec3 centre, Vec3 e1, Vec3 e2, Vec3 normal, double radius, double tube, int color, int segments, int sides) {}

    /**
     * @param hoop     the hoop it belongs to; it stands above it, or somewhere else around it if that place is taken
     * @param above    how far above the hoop
     * @param priority the label with the higher one chooses its place first
     * @param arrow    with an arrow down to the hoop
     */
    private record Label(Hoop hoop, double above, List<Component> lines, int color, boolean through, double size, int priority, boolean arrow) {
        Label(Hoop hoop, double above, List<Component> lines, int color, boolean through, double size, int priority) { this(hoop, above, lines, color, through, size, priority, false); }
    }

    private record Block(Hoop hoop, double radius, double tube, double cost) {}

    private static final class Scene {
        final Vec3 cam;
        final List<Shape> shapes = new ArrayList<>();
        final List<Label> labels = new ArrayList<>();
        /** What labels keep off: the circles, and what it costs to stand on them. */
        final List<Block> blocks = new ArrayList<>();

        Scene(Vec3 cam) { this.cam = cam; }

        void add(Look look, Hoop h, double radius, double tube, int color) {
            Vec3 n = h.normal(), e1 = side(n), e2 = n.cross(e1).normalize();
            double d = h.pos().distance(cam);
            double seen = radius / Math.max(1, d); // how large it looks
            int seg = seen > 0.25 ? 64 : seen > 0.08 ? 40 : 24, sides = tube / Math.max(1, d) > 0.006 ? 12 : 6;
            shapes.add(new Shape(look, h.pos(), e1, e2, n, radius, tube, color, seg, sides));
        }

        /** A bright ring with its dark edge. */
        void ring(Hoop h, double radius, double tube, int rgb) {
            blocks.add(new Block(h, radius, tube, 3));
            bare(h, radius, tube, rgb);
        }

        private void bare(Hoop h, double radius, double tube, int rgb) {
            add(Look.TUBE, h, radius, tube, rgb == RAINBOW ? 0 : argb(rgb, 1)); // 0: every place has its own
            add(Look.EDGE, h, radius, tube * 1.22 + h.pos().distance(cam) * 0.0007, argb(mix(rgb == RAINBOW ? 0x6A3CFF : rgb, 0x0A1626, 0.80), 1));
        }

        void faint(Hoop h, double radius, double tube, int color) {
            blocks.add(new Block(h, radius, tube, 0.5));
            add(Look.FAINT, h, radius, tube, color);
        }

        void halo(Hoop h, double tube, int rgb, double strength) { add(Look.HALO, h, h.radius(), tube * 4.2, argb(rgb, 0.75 * strength)); }

        void disk(Hoop h, double radius, int color) { add(Look.DISK, h, radius, 0, color); }
    }

    /** A horizontal direction in the plane of the hoop, so that all hoops start at the same place. */
    private static Vec3 side(Vec3 n) { return n.cross(Vec3.Y).normalizeOr(Vec3.X); }

    /** Thick enough to be seen from far away. */
    private static double tube(Hoop h, double dist) { return Math.max(0.07 + 0.025 * h.radius(), dist * 0.0032); }

    /** The highest point of the hoop. */
    static Vec3 top(Hoop h) { return h.pos().add(Vec3.Y.scale(h.radius() * Math.sqrt(Math.max(0, 1 - h.normal().y() * h.normal().y())))); }

    static void collect(SubmitNodeCollector collector, PoseStack poseStack, net.minecraft.world.phys.Vec3 camMc, Quaternionf orientation) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) return;
        String dim = mc.level.dimension().identifier().toString();
        Vec3 cam = new Vec3(camMc.x, camMc.y, camMc.z);
        Scene s = new Scene(cam);
        HoopEditor.frame(mc);
        HoopPayloads.HudS2C hud = HoopClientState.hud;
        int then = hud.active() ? then(hud) : -1;
        for (HoopCourse c : HoopClientState.COURSES.values()) {
            boolean run = hud.active() && hud.course().equals(c.id());
            if (hud.active() && !run) continue;
            for (int i = 0; i < c.size(); i++) {
                Hoop h = c.hoops().get(i);
                if (!h.dimension().equals(dim)) continue;
                double dist = h.pos().distance(cam);
                boolean next = run && i == hud.next();
                if (dist - h.radius() > (next ? VIEW_NEXT : VIEW)) continue;
                if (HoopEditor.active) editing(s, c, i, h, dist);
                else if (run) running(s, c, i, h, dist, next, i == then);
                else idle(s, c, i, h, dist);
            }
        }
        for (HoopClientState.Flash f : HoopClientState.FLASHES) {
            HoopCourse c = HoopClientState.COURSES.get(f.course());
            if (c == null || f.index() >= c.size() || !c.hoops().get(f.index()).dimension().equals(dim)) continue;
            Hoop h = c.hoops().get(f.index());
            double t = Math.min(1, HoopClientState.since(f.nano()) / HoopClientState.FLASH_MS), out = 1 - (1 - t) * (1 - t);
            int col = f.bullseye() ? 0xFFE27A : 0xFFFFFF;
            s.faint(h, h.radius() * (1 + 0.45 * out), tube(h, h.pos().distance(cam)) * (1.4 - out), argb(col, 0.95 * (1 - t)));
            s.disk(h, h.radius(), argb(col, 0.30 * (1 - t)));
        }
        if (HoopEditor.active) ghost(s);
        submit(s, collector, poseStack);
        // after the hoops: their light must not colour the text
        layout(s, orientation, mc, (l, at, arrow) -> label(collector, poseStack, l, at, arrow, l.through() || clear(mc, camMc, at), cam, orientation));
    }

    /** No block between the eye and this place? Then a hoop in front does not hide the label. */
    private static boolean clear(Minecraft mc, net.minecraft.world.phys.Vec3 eye, Vec3 at) {
        if (mc.player == null) return false;
        var to = new net.minecraft.world.phys.Vec3(at.x(), at.y(), at.z());
        return mc.level.clip(new ClipContext(eye, to, ClipContext.Block.VISUAL, ClipContext.Fluid.NONE, mc.player)).getType() == HitResult.Type.MISS;
    }

    /** The hoop after the next one: it shows which way to turn. -1 if there is none. */
    private static int then(HoopPayloads.HudS2C hud) {
        int n = hud.passed().length;
        if (hud.next() < 0) return -1;
        for (int k = 1; k < n; k++) {
            int i = (hud.next() + k) % n;
            if (!hud.passed()[i]) return i;
        }
        return -1;
    }

    // ---------------------------------------------------------------- what is drawn

    private static double pulse() { return 0.5 + 0.5 * Math.sin(System.nanoTime() / 1e9 * Math.PI * 2 * 1.1); }

    private static double beside(double pulse) { return 1.13 + 0.06 * pulse; }

    /** The one sign for "here next": a gold ring around the hoop, and an arrow above it with the distance. */
    private static void next(Scene s, HoopCourse c, int i, Hoop h, double dist, double tube) {
        double p = pulse(), clear = Math.max(0, Math.min(1, (dist / h.radius() - 1.5) / 3.5)); // right before the hoop the way ahead matters more
        s.blocks.add(new Block(h, h.radius() * beside(0.5) + tube, tube * 0.55 + 0.03 * h.radius(), 3)); // all of the way that it moves, so that no label jumps with it
        s.bare(h, h.radius() * beside(p) + tube, tube * 0.55, NEXT);
        s.halo(h, tube * (1 + (0.3 + 0.4 * p) * clear), NEXT, 0.35 + 0.65 * clear);
        s.disk(h, h.radius(), argb(NEXT, (0.10 + 0.06 * p) * clear));
        if (dist < 3 * h.radius()) return; // it would be at the edge of the screen, under what the last hoop brought
        List<Component> lines = new ArrayList<>();
        Component far = Component.translatable("raceline.hoop.distance", Math.round(dist)).withStyle(st -> st.withColor(0xF2F5F8)); // not the colour of the number before it
        String what = text(c, i, h, false).getString();
        if (c.ordered()) what = Component.translatable("raceline.hoop.sign.number", i + 1).getString() + (what.isEmpty() ? "" : "  " + what); // "2  7 m" would read as 27 m
        lines.add(what.isEmpty() ? far : Component.literal(what + "  ").append(far));
        s.labels.add(new Label(h, 0.45 + 0.24 * h.radius() + 0.10 * p * Math.max(1, dist / 20), lines, 0xFFFFD75E, true, 2.0, 1000, true));
    }

    private static int color(HoopCourse c, int i, Hoop h) { return i == 0 ? START : c.mode() == HoopCourse.Mode.SCORE ? ringColor(h.points()) : PLAIN; }

    /** The middle that counts double. */
    private static void bullseye(Scene s, HoopCourse c, Hoop h, double dist, boolean main) {
        if (c.mode() != HoopCourse.Mode.SCORE || dist > 64) return;
        double tube = tube(h, dist) * 0.4;
        if (main) s.ring(h, h.radius() * Hoop.BULLSEYE, tube, 0xFFFFFF);
        else s.ring(h, h.radius() * Hoop.BULLSEYE, tube * 0.75, 0xDDE5EC); // so that two of them behind each other are told apart
    }

    /** What a hoop says: its number where the order matters, its points where they count. */
    private static Component text(HoopCourse c, int i, Hoop h, boolean number) {
        var t = Component.literal(number ? String.valueOf(i + 1) : "");
        if (c.mode() != HoopCourse.Mode.SCORE) return t;
        return number ? t.append("  ").append(points(h.points())) : points(h.points());
    }

    /** "30 points" in the colour of such a hoop, without a plus: that one is for points that somebody just got. The ones that are worth the most have all colours, like their hoop. */
    private static MutableComponent points(int points) {
        String s = Component.translatable("raceline.hoop.sign.points", points).getString();
        if (ringColor(points) != RAINBOW) return Component.literal(s).withStyle(st -> st.withColor(bright(pointColor(points)) & 0xFFFFFF));
        MutableComponent out = Component.empty();
        for (int k = 0; k < s.length(); k++) {
            int col = mix(rainbow(Math.PI * k / s.length()), 0xFFFFFF, 0.6);
            out.append(Component.literal(s.substring(k, k + 1)).withStyle(st -> st.withColor(col)));
        }
        return out;
    }

    static int bright(int rgb) { return 0xFF000000 | mix(rgb, 0xFFFFFF, 0.55); } // white for the rainbow

    private static void idle(Scene s, HoopCourse c, int i, Hoop h, double dist) {
        int rgb = color(c, i, h);
        double tube = tube(h, dist);
        if (i != 0 || !c.playable()) {
            other(s, c, i, h, dist, rgb, 0.35);
            return;
        }
        start(s, h, tube);
        bullseye(s, c, h, dist, true);
        if (c == HoopClientState.resultCourse()) {
            // the result says the rest
            if (dist > 2.5 * h.radius()) s.labels.add(new Label(h, 0.5, List.of(Component.translatable("raceline.hoop.sign.again", Math.round(dist))), 0xFF9CFFC4, true, 1.7, 1000, true));
            return;
        }
        List<Component> lines = new ArrayList<>();
        var first = Component.translatable("raceline.hoop.sign.start", c.id());
        lines.add(c.mode() == HoopCourse.Mode.SCORE ? first.append("\u3000 ").append(points(h.points())) : first);
        if (dist < 56) {
            lines.add(Component.translatable("raceline.hoop.sign.rules", c.size(), rules(c)));
            if (c.mode() == HoopCourse.Mode.SCORE) lines.add(Component.translatable("raceline.hoop.sign.bullseye"));
            HoopClientState.Top top = HoopClientState.TOPS.get(c.id());
            if (top != null) lines.add(Component.translatable("raceline.hoop.sign.record", value(c, top.value()), top.name()));
        }
        s.labels.add(new Label(h, 0.5, lines, 0xFFFFFFFF, false, 1.25, 900));
    }

    private static void start(Scene s, Hoop h, double tube) {
        double p = pulse();
        s.ring(h, h.radius(), tube * 1.25, START);
        s.halo(h, tube * (0.65 + 0.2 * p), START, 0.8);
        s.disk(h, h.radius(), argb(START, 0.10 + 0.04 * p));
    }

    /** A hoop that counts, but is not the one to go for: clear when it is near, only a hint of the way when it is far. */
    private static void other(Scene s, HoopCourse c, int i, Hoop h, double dist, int rgb, double above) {
        double tube = tube(h, dist);
        double far = Math.max(0, Math.min(1, (dist - 60) / 100));
        if (far < 1) s.ring(h, h.radius(), tube * (0.95 - 0.35 * far), rgb == RAINBOW ? rgb : mix(rgb, 0x0A1626, 0.18 * far));
        else s.faint(h, h.radius(), tube * 0.7, argb(mix(rgb, 0x0A1626, 0.35), 0.7));
        bullseye(s, c, h, dist, false);
        // a number only where the order matters, so that nobody looks for an order that is not there
        Component t = text(c, i, h, c.ordered());
        if (dist < 56 && !t.getString().isEmpty()) s.labels.add(new Label(h, above, List.of(t), bright(rgb), false, 1.5, (int) (500 - dist)));
    }

    private static void running(Scene s, HoopCourse c, int i, Hoop h, double dist, boolean next, boolean then) {
        boolean[] passed = HoopClientState.hud.passed();
        double tube = tube(h, dist);
        if (i < passed.length && passed[i]) {
            s.faint(h, h.radius(), tube * 0.6, argb(0x8C98A4, 0.30));
            return;
        }
        boolean scoring = c.mode() == HoopCourse.Mode.SCORE;
        if (HoopClientState.ms() < 0 && i == 0) {
            start(s, h, tube); // green until the start, as before
            bullseye(s, c, h, dist, true);
            return;
        }
        if (next) {
            s.ring(h, h.radius(), tube * 1.15, scoring ? ringColor(h.points()) : NEXT);
            bullseye(s, c, h, dist, true);
            next(s, c, i, h, dist, tube);
            return;
        }
        int rgb = scoring ? ringColor(h.points()) : PLAIN;
        double above = then ? 0.45 + 0.24 * h.radius() : 0.35; // outside of the gold line
        // a thin gold line, without light and arrow: this one comes after the next
        if (then) s.ring(h, h.radius() * 1.13 + tube, Math.max(tube * 0.45, dist * 0.0022), NEXT);
        if (!c.ordered()) {
            other(s, c, i, h, dist, rgb, above); // counts as well
            return;
        }
        s.faint(h, h.radius(), tube * 0.8, argb(mix(rgb, 0x0A1626, 0.15), 0.55)); // has to wait
        if (dist < 48) s.labels.add(new Label(h, above, List.of(text(c, i, h, true)), bright(rgb), false, 1.5, (int) (500 - dist)));
    }

    private static void editing(Scene s, HoopCourse c, int i, Hoop h, double dist) {
        boolean mine = c.id().equals(HoopEditor.course), sel = mine && i == HoopEditor.sel, hover = HoopEditor.hovers(c, i);
        int rgb = sel ? SELECTED : hover ? HOVER : color(c, i, h);
        double tube = tube(h, dist);
        if (!mine) {
            s.faint(h, h.radius(), tube * (hover ? 1 : 0.7), argb(rgb, hover ? 0.9 : 0.4));
            if (i == 0 || hover) s.labels.add(new Label(h, 0.35, List.of(Component.literal(c.id())), 0xFFC8D0D8, false, 1.1, 100));
            return;
        }
        s.ring(h, h.radius(), tube * (sel || hover ? 1.3 : 1), rgb);
        if (sel) s.halo(h, Math.max(tube * 0.55, dist * 0.0036), rgb, 0.8); // also seen from far away
        s.ring(h, Math.max(0.10, dist * 0.006), Math.max(0.05, dist * 0.004), rgb); // the middle: where it can be taken
        bullseye(s, c, h, dist, sel);
        if (dist < 128) s.labels.add(new Label(h, 0.35, List.of(text(c, i, h, true)), bright(rgb), sel, 1.5, sel ? 999 : (int) (500 - dist)));
        // the way from the hoop before
        if (i > 0 && c.hoops().get(i - 1).dimension().equals(h.dimension())) link(s, c.hoops().get(i - 1).pos(), h.pos(), 0xFFFFFF, 0.8);
        if (sel || i == 0) link(s, h.pos(), h.pos().add(h.normal().scale(1.2 + 0.4 * h.radius())), rgb, 0.9);
    }

    /** The hoop that a right click would put down. */
    private static void ghost(Scene s) {
        Hoop g = HoopEditor.ghost;
        if (g == null) return;
        HoopCourse c = HoopEditor.current();
        double dist = g.pos().distance(s.cam);
        int rgb = c == null || c.size() == 0 ? START : c.mode() == HoopCourse.Mode.SCORE ? pointColor(g.points()) : PLAIN;
        double tube = tube(g, dist);
        // lighter than one that is there. Not see-through: the clouds would lie on it
        s.blocks.add(new Block(g, g.radius(), tube, 0.5));
        s.bare(g, g.radius(), tube * 0.9, mix(rgb, 0xFFFFFF, 0.5 + 0.3 * pulse()));
        s.disk(g, g.radius(), argb(rgb, 0.08));
        link(s, g.pos(), g.pos().add(g.normal().scale(1.2 + 0.4 * g.radius())), rgb, 0.6);
        Hoop before = HoopEditor.before();
        if (before != null && before.dimension().equals(g.dimension())) link(s, before.pos(), g.pos(), 0xFFFFFF, 0.8);
    }

    /** A thin rod from a to b. */
    private static void link(Scene s, Vec3 a, Vec3 b, int rgb, double alpha) {
        double len = a.distance(b);
        if (len < 1e-3) return;
        Vec3 n = b.sub(a).scale(1 / len);
        double w = Math.max(0.03, a.lerp(b, 0.5).distance(s.cam) * 0.0016);
        Vec3 e1 = n.anyPerpendicular().normalize();
        s.shapes.add(new Shape(Look.ROD, a, e1, n.cross(e1), n.scale(len), w * 2.2, 0, argb(0x0A1626, alpha * 0.45), 5, 1));
        s.shapes.add(new Shape(Look.ROD, a, e1, n.cross(e1), n.scale(len), w, 0, argb(rgb, alpha), 5, 1));
    }

    // ---------------------------------------------------------------- vertices

    /** The way a beacon beam is drawn: the colours come out as they are, without shade. The solid parts first, the see-through ones after them. */
    private static void submit(Scene s, OrderedSubmitNodeCollector collector, PoseStack poseStack) {
        for (boolean solid : new boolean[]{true, false}) {
            if (s.shapes.stream().noneMatch(x -> x.look().solid() == solid)) continue;
            collector.submitCustomGeometry(poseStack, RenderTypes.beaconBeam(WHITE, !solid), (pose, out) -> {
                for (Shape x : s.shapes) {
                    if (x.look().solid() != solid) continue;
                    switch (x.look()) {
                        case DISK -> disk(x, s.cam, pose, out);
                        case ROD -> rod(x, s.cam, pose, out);
                        default -> torus(x, s.cam, pose, out);
                    }
                }
            });
        }
    }

    private static Vec3 around(Shape x, double a) { return x.e1().scale(Math.cos(a)).add(x.e2().scale(Math.sin(a))); }

    /** One corner of a tube: where it is and which way it looks. */
    private record Corner(Vec3 at, Vec3 normal, double angle) {
        /** How far it is turned to the camera (which is at the origin): 1 = straight at it, below 0 = away. */
        double facing() { return -normal.dot(at) / Math.max(1e-6, at.length()); }
    }

    private static void torus(Shape x, Vec3 cam, PoseStack.Pose pose, VertexConsumer out) {
        Vec3 c = x.centre().sub(cam);
        int n = x.segments(), m = x.sides();
        Corner[] before = null, first = null;
        for (int j = 0; j <= n; j++) {
            Corner[] row = new Corner[m];
            if (j == n) row = first;
            else {
                double angle = 2 * Math.PI * j / n;
                Vec3 r = around(x, angle);
                for (int k = 0; k < m; k++) {
                    double a = 2 * Math.PI * k / m;
                    Vec3 nn = r.scale(Math.cos(a)).add(x.normal().scale(Math.sin(a)));
                    row[k] = new Corner(c.add(r.scale(x.radius())).add(nn.scale(x.tube())), nn, angle);
                }
            }
            if (j == 0) first = row;
            else for (int k = 0; k < m; k++) face(x, before[k], row[k], row[(k + 1) % m], before[(k + 1) % m], pose, out);
            before = row;
        }
    }

    /** One face of a tube, always wound towards the camera. The edge and the light are the far side of a thicker tube: the tube itself covers their middle. */
    private static void face(Shape x, Corner a, Corner b, Corner c, Corner d, PoseStack.Pose pose, VertexConsumer out) {
        Vec3 mid = a.at().add(c.at()).scale(0.5), n = a.normal().add(b.normal()).add(c.normal()).add(d.normal());
        boolean front = n.dot(mid) < 0;
        if (front == (x.look() == Look.EDGE || x.look() == Look.HALO)) return;
        boolean turned = b.at().sub(a.at()).cross(c.at().sub(a.at())).dot(mid) > 0;
        for (Corner q : turned ? new Corner[]{a, d, c, b} : new Corner[]{a, b, c, d}) vertex(out, pose, q.at(), shade(x, q));
    }

    private static int shade(Shape x, Corner q) {
        double f = Math.max(0, Math.min(1, Math.abs(q.facing())));
        int col = x.color() == 0 ? rainbow(q.angle()) : x.color();
        return switch (x.look()) {
            case TUBE -> 0xFF000000 | mix(mix(col, 0x0A1626, 0.18), mix(col, 0xFFFFFF, x.color() == 0 ? 0.25 : 0.45), f * f);
            case HALO -> (int) Math.round((x.color() >>> 24) * f * f) << 24 | x.color() & 0xFFFFFF;
            default -> x.color();
        };
    }

    private static void rod(Shape x, Vec3 cam, PoseStack.Pose pose, VertexConsumer out) {
        Vec3 a = x.centre().sub(cam), b = a.add(x.normal());
        for (int j = 0; j < x.segments(); j++) {
            Vec3 r0 = around(x, 2 * Math.PI * j / x.segments()).scale(x.radius()), r1 = around(x, 2 * Math.PI * (j + 1) / x.segments()).scale(x.radius());
            quad(x.color(), a.add(r0), a.add(r1), b.add(r1), b.add(r0), pose, out);
        }
    }

    private static void disk(Shape x, Vec3 cam, PoseStack.Pose pose, VertexConsumer out) {
        Vec3 c = x.centre().sub(cam);
        for (int j = 0; j < x.segments(); j += 2) {
            Vec3[] p = new Vec3[3];
            for (int k = 0; k < 3; k++) p[k] = c.add(around(x, 2 * Math.PI * (j + k) / x.segments()).scale(x.radius()));
            quad(x.color(), c, p[0], p[1], p[2], pose, out);
        }
    }

    /** A flat piece that is seen from both sides. */
    private static void quad(int color, Vec3 a, Vec3 b, Vec3 c, Vec3 d, PoseStack.Pose pose, VertexConsumer out) {
        boolean turned = b.sub(a).cross(c.sub(a)).dot(a.add(c)) > 0;
        for (Vec3 q : turned ? new Vec3[]{a, d, c, b} : new Vec3[]{a, b, c, d}) vertex(out, pose, q, color);
    }

    private static void vertex(VertexConsumer out, PoseStack.Pose pose, Vec3 at, int color) {
        out.addVertex(pose, (float) at.x(), (float) at.y(), (float) at.z()).setColor(color).setUv(0.5f, 0.5f).setOverlay(OverlayTexture.NO_OVERLAY).setLight(FULL_BRIGHT).setNormal(pose, 0, 1, 0);
    }

    // ---------------------------------------------------------------- text

    static Component rules(HoopCourse c) {
        Component order = Component.translatable(c.ordered() ? "raceline.hoop.ordered" : "raceline.hoop.any_order");
        return c.mode() == HoopCourse.Mode.TIME ? Component.translatable("raceline.hoop.rules.time", order)
                : c.seconds() == 0 ? Component.translatable("raceline.hoop.rules.score_free", order) : Component.translatable("raceline.hoop.rules.score", c.seconds(), order);
    }

    static String value(HoopCourse c, int v) { return c.mode() == HoopCourse.Mode.SCORE ? Component.translatable("raceline.hoop.points", v).getString() : Hoops.time(v); }

    /** The size on the screen hardly changes with the distance. */
    private static double scale(Label l, double dist) { return l.size() * Math.max(0.028, 0.0032 * dist); }

    /** The places around a hoop where its label can stand, the best first: above, below, beside, at the corners, in its middle, inside at the top and at the bottom (between its edge and the small ring), and eight on the ring itself, for a hoop of which only a part is seen behind others. */
    private static final double[] PLACE_COST = {0, 0.3, 0.4, 0.4, 0.5, 0.5, 0.6, 0.6, 1.2, 1.3, 1.4, 1.6, 1.6, 1.6, 1.6, 1.6, 1.6, 1.6, 1.6};
    private static final int ON_RING = 11;
    /** Where a label stands, and when that was the best place for the last time: it stays for a moment, so that it does not jump to and fro. */
    private record Stand(int index, long best) {}

    private static final long STAY_NANO = 350_000_000L;
    /** How often a label has changed its place (for the tests). */
    static int moves;
    private static java.util.Map<Hoop, Stand> places = new java.util.HashMap<>();

    /** The screen, measured in the plane one block in front of the eye. */
    private record Screen(Vec3 cam, Vec3 right, Vec3 up, Vec3 forward) {
        /** Where a place is seen (to the right, up), and how far in front of the eye it is. */
        double[] see(Vec3 at) {
            Vec3 d = at.sub(cam);
            double depth = d.dot(forward);
            return new double[]{d.dot(right) / depth, d.dot(up) / depth, depth};
        }

        Vec3 at(double x, double y, double depth) { return cam.add(right.scale(x).add(up.scale(y)).add(forward).scale(depth)); }

        double[][] circle(Vec3 centre, Vec3 e1, Vec3 e2, double radius) {
            double[][] line = new double[32][];
            for (int k = 0; k < line.length; k++) {
                double a = 2 * Math.PI * k / line.length;
                line[k] = see(centre.add(e1.scale(radius * Math.cos(a))).add(e2.scale(radius * Math.sin(a))));
            }
            return line;
        }
    }

    /** A hoop as it is seen: its circle in the plane of the screen, and how thick it is there. */
    private record Seen(Vec3 centre, double radius, double[][] line, double tube, double cost, boolean[] hidden) {
        /** The same, without the parts that lie under one of the others. */
        Seen under(List<Seen> others, Vec3 cam) {
            boolean[] out = new boolean[line.length];
            double far = centre.distance(cam);
            for (Seen h : others) {
                if (h.cost <= 1 || h.radius <= 0.4 || h.centre.distance(centre) < 0.01 || h.centre.distance(cam) >= far) continue;
                for (int k = 0; k < line.length; k++) if (!out[k] && h.nearest(line[k][0], line[k][1])[2] < h.tube) out[k] = true;
            }
            return new Seen(centre, radius, line, tube, cost, out);
        }

        boolean crosses(double[] r) {
            for (int k = 0; k < line.length; k++) {
                double[] a = line[k], b = line[(k + 1) % line.length];
                if (a[2] > 0.05 && b[2] > 0.05 && meets(a, b, r[0] - tube, r[1] - tube, r[2] + tube, r[3] + tube)) return true;
            }
            return false;
        }

        boolean holds(double x, double y) {
            boolean in = false;
            for (int k = 0; k < line.length; k++) {
                double[] a = line[k], b = line[(k + 1) % line.length];
                if (a[2] <= 0.05 || b[2] <= 0.05) return false;
                if (a[1] > y != b[1] > y && x < (b[0] - a[0]) * (y - a[1]) / (b[1] - a[1]) + a[0]) in = !in;
            }
            return in;
        }

        /** Is the ring between two places on the screen? */
        boolean between(double x0, double y0, double x1, double y1) {
            for (int k = 0; k < line.length; k++) {
                double[] a = line[k], b = line[(k + 1) % line.length];
                if (a[2] <= 0.05 || b[2] <= 0.05) continue;
                double a0 = (x1 - x0) * (a[1] - y0) - (y1 - y0) * (a[0] - x0), b0 = (x1 - x0) * (b[1] - y0) - (y1 - y0) * (b[0] - x0);
                double p0 = (b[0] - a[0]) * (y0 - a[1]) - (b[1] - a[1]) * (x0 - a[0]), p1 = (b[0] - a[0]) * (y1 - a[1]) - (b[1] - a[1]) * (x1 - a[0]);
                if (a0 > 0 != b0 > 0 && p0 > 0 != p1 > 0) return true;
            }
            return false;
        }

        /** The point of the ring that is the nearest to a place on the screen, and how far that is. */
        double[] nearest(double x, double y) {
            double[] out = {x, y, Double.MAX_VALUE};
            for (int k = 0; k < line.length; k++) {
                if (hidden != null && (hidden[k] || hidden[(k + 1) % line.length])) continue;
                double[] a = line[k], b = line[(k + 1) % line.length];
                if (a[2] <= 0.05 || b[2] <= 0.05) continue;
                double dx = b[0] - a[0], dy = b[1] - a[1], t = Math.max(0, Math.min(1, ((x - a[0]) * dx + (y - a[1]) * dy) / Math.max(1e-12, dx * dx + dy * dy)));
                double px = a[0] + t * dx, py = a[1] + t * dy, far = Math.hypot(px - x, py - y);
                if (far < out[2]) out = new double[]{px, py, far};
            }
            return out;
        }
    }

    /** Does the line from a to b touch the rectangle? */
    private static boolean meets(double[] a, double[] b, double x0, double y0, double x1, double y1) {
        double from = 0, to = 1;
        for (int k = 0; k < 2; k++) {
            double d = b[k] - a[k], lo = (k == 0 ? x0 : y0) - a[k], hi = (k == 0 ? x1 : y1) - a[k];
            if (Math.abs(d) < 1e-12) {
                if (lo > 0 || hi < 0) return false;
                continue;
            }
            from = Math.max(from, Math.min(lo / d, hi / d));
            to = Math.min(to, Math.max(lo / d, hi / d));
        }
        return from <= to;
    }

    /** The arrow: 0 = none, 1 = below the text, 2 = above it. */
    private interface Out { void put(Label l, Vec3 at, int arrow); }

    private static int arrowAt(Label l, int place) { return !l.arrow() || place > 1 ? 0 : place + 1; }

    private record Place(int index, Vec3 at, double[] rect, double cost) {}

    /**
     * Gives every label its place around its hoop: on the screen, not under a panel, not on a more important label, and if possible not across another
     * hoop or nearer to another one, which it would seem to belong to. The arrow is only there when the label is above or below. A label without a place is left out.
     */
    private static void layout(Scene s, Quaternionf orientation, Minecraft mc, Out out) {
        Vector3f x = orientation.transform(new Vector3f(1, 0, 0)), y = orientation.transform(new Vector3f(0, 1, 0)), z = orientation.transform(new Vector3f(0, 0, -1));
        Screen screen = new Screen(s.cam, new Vec3(x.x(), x.y(), x.z()), new Vec3(y.x(), y.y(), y.z()), new Vec3(z.x(), z.y(), z.z()));
        double ty = HoopHud.tangent(mc), px = 2 * ty / Math.max(1, HoopHud.height), tx = HoopHud.width * px / 2;
        List<double[]> taken = new ArrayList<>();
        for (int[] r : HoopHud.COVERED) taken.add(new double[]{(r[0] - HoopHud.width / 2.0) * px, (HoopHud.height / 2.0 - r[3]) * px, (r[2] - HoopHud.width / 2.0) * px, (HoopHud.height / 2.0 - r[1]) * px});
        List<Seen> hoops = new ArrayList<>();
        if (!s.labels.isEmpty()) for (Block b : s.blocks) {
            Vec3 c = b.hoop().pos(), e1 = side(b.hoop().normal());
            hoops.add(new Seen(c, b.radius(), screen.circle(c, e1, b.hoop().normal().cross(e1).normalize(), b.radius()), b.tube() / Math.max(1, c.distance(s.cam)), b.cost(), null));
        }
        List<Label> sorted = new ArrayList<>(s.labels);
        sorted.sort(java.util.Comparator.comparingInt(l -> -l.priority()));
        java.util.Map<Hoop, Stand> now = new java.util.HashMap<>();
        long time = System.nanoTime();
        boolean panel = io.github.r41r41.raceline.client.editor.Ui.screen(mc) instanceof HoopScreen;
        for (Label l : sorted) {
            int width = 0;
            for (Component t : l.lines()) width = Math.max(width, mc.font.width(t));
            Vec3[] around = around(l, width, screen);
            List<Place> free = new ArrayList<>();
            // it has to stand at what can be seen of its hoop
            List<Seen> self = hoops.stream().filter(h -> h.cost() >= 1 && h.centre().distance(l.hoop().pos()) < 0.01).map(h -> h.under(hoops, s.cam)).toList();
            for (int i = 0; i < PLACE_COST.length; i++) {
                Vec3 at = around[i];
                if (at == null) continue;
                double[] p = screen.see(at);
                if (p[2] < 0.1) continue; // behind the camera
                double k = scale(l, at.distance(s.cam)) / p[2];
                int high = 10 * l.lines().size() + (arrowAt(l, i) > 0 ? ARROW : 0);
                double[] r = {p[0] - (width / 2.0 + 2) * k, p[1] - k, p[0] + (width / 2.0 + 2) * k, p[1] + (high + 1) * k};
                if (r[0] < -tx || r[2] > tx || r[1] < -ty || r[3] > ty) continue;
                if (taken.stream().anyMatch(t -> r[2] >= t[0] && r[0] <= t[2] && r[3] >= t[1] && r[1] <= t[3])) continue;
                double cost = PLACE_COST[i] + (l.priority() >= 900 && i > 0 ? 1 : 0); // the important ones belong above
                double my = (r[1] + r[3]) / 2, other = Double.MAX_VALUE;
                double[] own = {0, 0, Double.MAX_VALUE};
                for (Seen h : hoops) {
                    boolean mine = h.centre().distance(l.hoop().pos()) < 0.01;
                    if (h.crosses(r)) cost += mine && i >= ON_RING && h.radius() >= l.hoop().radius() * 0.99 ? 0 : h.cost();
                    else if (!mine && h.cost() > 1 && h.radius() > 0.4 && h.holds(p[0], my)) cost += 0.7;
                    if (!mine && h.cost() >= 1) other = Math.min(other, h.nearest(p[0], my)[2]);
                }
                for (Seen h : self) {
                    double[] q = h.nearest(p[0], my);
                    if (q[2] < own[2]) own = q;
                }
                // it would be taken for a label of the other one
                if (other < own[2]) cost += 1.5;
                else if (0.8 * other < own[2]) cost += 0.8;
                double[] to = own;
                if (hoops.stream().anyMatch(h -> h.cost() > 1 && h.radius() > 0.4 && h.centre().distance(l.hoop().pos()) > 0.01 && h.between(p[0], my, to[0], to[1]))) cost += 2;
                free.add(new Place(i, at, r, cost));
            }
            free.sort(java.util.Comparator.comparingDouble(Place::cost));
            var eye = new net.minecraft.world.phys.Vec3(s.cam.x(), s.cam.y(), s.cam.z());
            if (panel) free.removeIf(p -> p.cost() >= 1); // the panel says which hoop it is
            else free.removeIf(p -> l.priority() < 900 && p.cost() >= 3 && !HoopEditor.active); // across another hoop: better none
            Place best = null, old = null;
            Stand last = places.get(l.hoop());
            for (Place p : free) {
                boolean stood = last != null && last.index() == p.index();
                if (best != null && !stood || p.index() != 0 && !clear(mc, eye, p.at())) continue; // not into the ground
                if (best == null) best = p;
                if (stood) old = p;
            }
            if (best == null) continue;
            boolean stay = old != null && old != best && old.cost() < best.cost() + 1.3 && time - last.best() < STAY_NANO;
            Place p = stay ? old : best;
            if (last != null && last.index() != p.index()) moves++;
            now.put(l.hoop(), new Stand(p.index(), stay ? last.best() : time));
            taken.add(p.rect());
            out.put(l, p.at(), arrowAt(l, p.index()));
        }
        places = now;
    }

    /** The places of {@link #PLACE_COST} for a label: the middle of its lower edge, or null. All but the first are measured on the screen. */
    private static Vec3[] around(Label l, int width, Screen v) {
        Hoop h = l.hoop();
        Vec3[] out = new Vec3[PLACE_COST.length];
        out[0] = top(h).add(Vec3.Y.scale(l.above()));
        double[] c = v.see(h.pos());
        if (c[2] < 0.1) return out;
        double x0 = c[0], x1 = c[0], y0 = c[1], y1 = c[1], k = scale(l, h.pos().distance(v.cam())) / c[2], high = 10 * l.lines().size() * k, half = (width / 2.0 + 2) * k, gap = 2 * k;
        Vec3 e1 = side(h.normal());
        for (double[] p : v.circle(h.pos(), e1, h.normal().cross(e1).normalize(), h.radius() + 0.8 * l.above())) {
            if (p[2] < 0.1) return out; // the hoop is all around: no place beside it
            x0 = Math.min(x0, p[0]);
            x1 = Math.max(x1, p[0]);
            y0 = Math.min(y0, p[1]);
            y1 = Math.max(y1, p[1]);
        }
        double cx = (x0 + x1) / 2, cy = (y0 + y1) / 2, wide = (x1 - x0) / 2, tall = (y1 - y0) / 2;
        out[1] = v.at(cx, y0 - gap - high - (l.arrow() ? ARROW * k : 0), c[2]);
        for (int i = 2; i < 8; i++) {
            int side = i % 2 == 0 ? 1 : -1; // right, left
            double far = i < 4 ? 1 : 0.71, y = i < 4 ? cy - high / 2 : i < 6 ? cy + 0.71 * tall : cy - 0.71 * tall - high;
            out[i] = v.at(cx + side * (far * wide + gap + half), y, c[2]);
        }
        out[8] = v.at(cx, cy + 0.2 * tall, c[2]);
        // as close to the edge as its corners let it
        double corner = (half + gap) * tall / Math.max(1e-6, wide), room = Math.sqrt(Math.max(0, 0.6 * tall * tall - corner * corner));
        out[9] = v.at(cx, cy + room - gap - high, c[2]);
        out[10] = v.at(cx, cy - room + gap, c[2]);
        double[][] ring = v.circle(h.pos(), e1, h.normal().cross(e1).normalize(), h.radius());
        for (int i = 0; i < 8; i++) out[ON_RING + i] = v.at(ring[4 * i][0], ring[4 * i][1] - high / 2, c[2]);
        return out;
    }

    /** How much room the arrow takes under the text. */
    private static final int ARROW = 15;

    /** A triangle that points to the hoop, with a dark edge, seen through walls like the text above it. */
    private static void arrow(PoseStack.Pose pose, VertexConsumer out, float half, float top, float tip, float z, int color) {
        float side = top < tip ? half : -half; // wound towards the eye
        float[][] q = {{-side, top}, {0, tip}, {0, tip}, {side, top}};
        for (float[] v : q) out.addVertex(pose, v[0], v[1], z).setColor(color).setUv(0.5f, 0.5f).setOverlay(OverlayTexture.NO_OVERLAY).setLight(FULL_BRIGHT).setNormal(pose, 0, 1, 0);
    }

    /** What the lines of a label stand on: one for all of them. */
    private static void plate(PoseStack.Pose pose, VertexConsumer out, float wide, float top, float bottom, float z, int color) {
        float x0 = -wide / 2 - 2, x1 = wide / 2 + 1, y0 = top - 2, y1 = bottom;
        float[][] q = {{x0, y0}, {x0, y1}, {x1, y1}, {x1, y0}};
        for (float[] v : q) out.addVertex(pose, v[0], v[1], z).setColor(color).setUv(0.5f, 0.5f).setOverlay(OverlayTexture.NO_OVERLAY).setLight(FULL_BRIGHT).setNormal(pose, 0, 1, 0);
    }

    /** Lines above a place, facing the camera. */
    private static void label(net.minecraft.client.renderer.SubmitNodeCollector all, PoseStack poseStack, Label l, Vec3 at, int arrow, boolean through, Vec3 cam, Quaternionf orientation) {
        Font font = Minecraft.getInstance().font;
        float scale = (float) scale(l, at.distance(cam));
        poseStack.pushPose();
        poseStack.translate(at.x() - cam.x(), at.y() - cam.y(), at.z() - cam.z());
        poseStack.mulPose(new org.joml.Matrix4f().rotation(orientation));
        poseStack.scale(scale, -scale, scale);
        int n = l.lines().size();
        OrderedSubmitNodeCollector collector = all.order(1);
        float wide = (float) l.lines().stream().mapToInt(font::width).max().orElse(0), bottom = arrow == 1 ? -ARROW : 0;
        // a plate that is drawn like the hoops, before the text: the text alone leaves nothing in the depth, and the clouds would lie on it
        all.order(0).submitCustomGeometry(poseStack, RenderTypes.beaconBeam(WHITE, false), (pose, out) -> {
            plate(pose, out, wide, bottom - 10 * n, bottom, -0.3f, 0xFF2A3B57);
        });
        if (through) all.order(0).submitCustomGeometry(poseStack, RenderTypes.textSeeThrough(WHITE), (pose, out) -> plate(pose, out, wide, bottom - 10 * n, bottom, -0.2f, 0x8C0A1626));
        for (int i = 0; i < n; i++) {
            Component t = l.lines().get(i);
            collector.submitText(poseStack, -font.width(t) / 2f, -10 * (n - i) - (arrow == 1 ? ARROW : 0), t.getVisualOrderText(), false,
                    through ? Font.DisplayMode.SEE_THROUGH : Font.DisplayMode.NORMAL, FULL_BRIGHT, i == 0 || l.through() ? l.color() : 0xFFE4EAF0, 0, 0);
        }
        // twice: through walls, and the way the hoops are drawn, or the clouds would lie on it
        if (arrow > 0) for (var type : List.of(RenderTypes.textSeeThrough(WHITE), RenderTypes.beaconBeam(WHITE, false))) collector.submitCustomGeometry(poseStack, type, (pose, out) -> {
            float y = arrow == 1 ? 0 : -10 * n - ARROW, d = arrow == 1 ? -1 : 1; // the tip, and the way from it to the text
            arrow(pose, out, 8.6f, y + 12.6f * d, y, 0, 0xFF0A1626);
            arrow(pose, out, 6.4f, y + 11.6f * d, y + 2.2f * d, 0.4f, l.color());
        });
        poseStack.popPose();
    }
}
