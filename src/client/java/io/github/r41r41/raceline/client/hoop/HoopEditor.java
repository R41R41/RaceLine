package io.github.r41r41.raceline.client.hoop;

import io.github.r41r41.raceline.client.editor.EditorKeys;
import io.github.r41r41.raceline.client.editor.Ui;
import io.github.r41r41.raceline.client.race.HudCanvas;
import io.github.r41r41.raceline.core.math.Vec3;
import io.github.r41r41.raceline.hoop.HoopItems;
import io.github.r41r41.raceline.hoop.HoopPayloads;
import io.github.r41r41.raceline.hoop.logic.Hoop;
import io.github.r41r41.raceline.hoop.logic.HoopCourse;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Locale;

/**
 * The hoop wand. Right click puts a hoop where the player looks, left click takes one and carries it, the wheel sets distance and size. Every change
 * is saved at once (there is no draft to lose), and can be undone.
 */
public final class HoopEditor {
    private HoopEditor() {}

    static final int[] POINTS = {10, 20, 30, 50, 100};

    static boolean active;
    /** The course that is worked on. It may not exist yet (the first hoop creates it). */
    static String course = "";
    static int sel = -1;
    static double dist = 9, radius = 3;
    static int points = 10;
    /** The hoop a right click would put down. */
    static Hoop ghost;
    private static String hoverCourse = "";
    private static int hoverIndex = -1;
    private static boolean help;

    /** The course as it was when the hoop was taken; null = nothing is carried. */
    private static HoopCourse grabBefore;
    private static double grabDist;
    private static Vec3 grabOffset = Vec3.ZERO;

    /** before / after null: the course did not exist. */
    private record Change(HoopCourse before, HoopCourse after, String merge, long nano) {}

    private static final Deque<Change> UNDO = new ArrayDeque<>(), REDO = new ArrayDeque<>();

    // ---------------------------------------------------------------- state

    public static boolean holding(Minecraft mc) {
        return mc.player != null && mc.level != null && HoopItems.WAND != null && mc.player.getMainHandItem().getItem() == HoopItems.WAND;
    }

    static HoopCourse current() { return HoopClientState.COURSES.get(course); }

    static boolean hovers(HoopCourse c, int i) { return grabBefore == null && i == hoverIndex && c.id().equals(hoverCourse); }

    static boolean grabbing(String id) { return grabBefore != null && grabBefore.id().equals(id); }

    static void reset() {
        active = false;
        course = "";
        sel = -1;
        ghost = null;
        grabBefore = null;
        hoverIndex = -1;
        UNDO.clear();
        REDO.clear();
    }

    /** The server changed the courses: what is selected may be gone. */
    static void coursesChanged() {
        HoopCourse c = current();
        if (c == null || sel >= c.size()) sel = -1;
        if (c == null) grabBefore = null;
        hoverIndex = -1;
    }

    /** The hoop after which the next one is put. */
    static Hoop before() {
        HoopCourse c = current();
        return c == null || c.size() == 0 ? null : c.hoops().get(sel >= 0 ? sel : c.size() - 1);
    }

    static String freeName() {
        for (int i = 1; ; i++) if (!HoopClientState.COURSES.containsKey("hoops-" + i)) return "hoops-" + i;
    }

    static void pick(String id, int index) {
        course = id;
        sel = index;
    }

    // ---------------------------------------------------------------- changes

    private static void send(HoopCourse before, HoopCourse after) {
        if (after == null) {
            HoopClientState.COURSES.remove(before.id());
            ClientPlayNetworking.send(new HoopPayloads.CourseC2S(false, before.id()));
            return;
        }
        String old = before == null ? "" : before.id();
        if (!old.isEmpty() && !old.equals(after.id())) HoopClientState.COURSES.remove(old);
        HoopClientState.COURSES.put(after.id(), after);
        HoopClientState.sent(after.id());
        course = after.id();
        ClientPlayNetworking.send(new HoopPayloads.SaveC2S(old, after));
    }

    /** @param merge changes with the same text right after each other are undone together (null: never) */
    static void change(HoopCourse before, HoopCourse after, String merge) {
        if (after != null && after.equals(before)) return;
        Change last = UNDO.peek();
        long now = System.nanoTime();
        if (merge != null && last != null && merge.equals(last.merge()) && now - last.nano() < 900_000_000L) {
            UNDO.pop();
            UNDO.push(new Change(last.before(), after, merge, now));
        } else UNDO.push(new Change(before, after, merge, now));
        while (UNDO.size() > 200) UNDO.removeLast();
        REDO.clear();
        send(before, after);
    }

    static void undo(boolean redo) {
        if (grabBefore != null) return;
        Deque<Change> from = redo ? REDO : UNDO, to = redo ? UNDO : REDO;
        if (from.isEmpty()) {
            HoopClientState.toast(redo ? "raceline.hoop.msg.no_redo" : "raceline.hoop.msg.no_undo");
            return;
        }
        Change c = from.pop();
        to.push(new Change(c.before(), c.after(), null, 0));
        send(redo ? c.before() : c.after(), redo ? c.after() : c.before());
        coursesChanged();
    }

    static void place(Hoop h) {
        HoopCourse c = current();
        if (course.isEmpty()) course = freeName();
        if (c != null && c.size() >= HoopCourse.MAX_HOOPS) {
            HoopClientState.toast("raceline.hoop.msg.too_many", course);
            return;
        }
        int at = c == null ? 0 : sel >= 0 ? sel + 1 : c.size();
        change(c, (c == null ? HoopCourse.empty(course) : c).insert(at, h), null);
        sel = at;
    }

    static void deleteSelected() {
        HoopCourse c = current();
        if (c == null || sel < 0) {
            HoopClientState.toast("raceline.hoop.msg.select_first");
            return;
        }
        change(c, c.remove(sel), null);
        sel = Math.min(sel, c.size() - 2);
    }

    static void deleteCourse() {
        HoopCourse c = current();
        if (c != null) change(c, null, null);
        sel = -1;
    }

    static void newCourse() {
        course = freeName();
        sel = -1;
        HoopClientState.toast("raceline.hoop.msg.new", course);
    }

    /** Changes the selected hoop if there is one (while it is carried, only here; it is sent when it is let go). */
    static boolean edit(java.util.function.UnaryOperator<Hoop> f, String merge) {
        HoopCourse c = current();
        if (c == null || sel < 0 || sel >= c.size()) return false;
        HoopCourse n = c.set(sel, f.apply(c.hoops().get(sel)));
        if (grabBefore != null) HoopClientState.COURSES.put(n.id(), n);
        else change(c, n, merge + sel);
        return true;
    }

    /** Do the wheel and the point keys mean the selected hoop? Only while it is carried or pointed at; otherwise the next one, which is seen as a ghost. */
    private static boolean onSelected() {
        HoopCourse c = current();
        return grabBefore != null || c != null && sel >= 0 && hovers(c, sel);
    }

    /** @param selected also for the selected hoop, not only for those that are placed from now on */
    static void setRadius(double r, boolean selected) {
        radius = Math.max(Hoop.MIN_RADIUS, Math.min(Hoop.MAX_RADIUS, Math.round(r * 4) / 4.0));
        if (selected) edit(h -> h.withRadius(radius), "radius");
    }

    static void setPoints(int p, boolean selected) {
        points = p;
        if (selected) edit(h -> h.withPoints(p), "points");
    }

    private static void cyclePoints(int dir) {
        int i = 0;
        for (int k = 0; k < POINTS.length; k++) if (POINTS[k] <= points) i = k;
        setPoints(POINTS[Math.floorMod(i + dir, POINTS.length)], onSelected());
        HoopCourse c = current();
        HoopClientState.toast(c != null && c.mode() == HoopCourse.Mode.SCORE ? "raceline.hoop.msg.points" : "raceline.hoop.msg.points_time", points);
    }

    static void trial() {
        if (!HoopClientState.running() && current() == null) HoopClientState.toast("raceline.hoop.msg.select_first");
        else ClientPlayNetworking.send(new HoopPayloads.CourseC2S(true, course));
    }

    // ---------------------------------------------------------------- input

    static void tick(Minecraft mc) {
        if (!holding(mc)) {
            if (active) letGo();
            active = false;
            ghost = null;
            return;
        }
        int attacks = 0, uses = 0;
        while (mc.options.keyAttack.consumeClick()) attacks++;
        while (mc.options.keyUse.consumeClick()) uses++;
        if (HoopClientState.running()) {
            // trying the course: the wand only stops it
            active = false;
            ghost = null;
            while (EditorKeys.TRIAL.consumeClick()) trial();
            EditorKeys.drain();
            return;
        }
        if (!active) {
            active = true;
            if (current() == null) course = HoopClientState.COURSES.isEmpty() ? freeName() : nearest(mc);
        }
        if (Ui.screen(mc) != null) {
            EditorKeys.drain();
            return;
        }
        keys(mc);
        if (grabBefore != null && !mc.options.keyAttack.isDown() && !devHold) letGo();
        for (int i = 0; i < attacks; i++) take(mc);
        for (int i = 0; i < uses; i++) if (grabBefore == null && ghost != null) place(ghost);
    }

    /** The course with a hoop close by, to go on where the player is. */
    private static String nearest(Minecraft mc) {
        String dim = mc.level.dimension().identifier().toString(), best = freeName();
        Vec3 p = HoopClient.view(mc).pos();
        double d = 96;
        for (HoopCourse c : HoopClientState.COURSES.values()) {
            for (Hoop h : c.hoops()) {
                if (h.dimension().equals(dim) && h.pos().distance(p) < d) {
                    d = h.pos().distance(p);
                    best = c.id();
                }
            }
        }
        return best;
    }

    private static void keys(Minecraft mc) {
        boolean ctrl = mc.hasControlDown(), shift = mc.hasShiftDown();
        while (EditorKeys.UNDO.consumeClick()) if (ctrl) undo(false);
        while (EditorKeys.REDO.consumeClick()) if (ctrl) undo(true);
        while (EditorKeys.PALETTE.consumeClick()) Ui.setScreen(mc, new HoopScreen());
        while (EditorKeys.HELP.consumeClick()) help = !help;
        while (EditorKeys.PART_NEXT.consumeClick()) cyclePoints(1);
        while (EditorKeys.PART_PREV.consumeClick()) cyclePoints(-1);
        while (EditorKeys.DELETE.consumeClick()) if (grabBefore == null) deleteSelected();
        while (EditorKeys.BANK_LEFT.consumeClick()) turn(shift ? 0 : 15, shift ? 15 : 0);
        while (EditorKeys.BANK_RIGHT.consumeClick()) turn(shift ? 0 : -15, shift ? -15 : 0);
        while (EditorKeys.NEW.consumeClick()) newCourse();
        while (EditorKeys.TRIAL.consumeClick()) trial();
        EditorKeys.drain();
    }

    private static void turn(double yaw, double pitch) {
        if (!edit(h -> h.turned(yaw, pitch), "turn")) HoopClientState.toast("raceline.hoop.msg.select_first");
    }

    static void take(Minecraft mc) {
        if (hoverIndex < 0) {
            sel = -1;
            return;
        }
        HoopCourse c = HoopClientState.COURSES.get(hoverCourse);
        if (c == null || hoverIndex >= c.size()) return;
        course = hoverCourse;
        sel = hoverIndex;
        Hoop h = c.hoops().get(sel);
        radius = h.radius();
        points = h.points();
        HoopClient.View v = HoopClient.view(mc);
        grabBefore = c;
        grabDist = Math.max(1.5, h.pos().distance(v.pos()));
        grabOffset = h.pos().sub(v.pos().add(v.forward().scale(grabDist)));
    }

    static void letGo() {
        HoopCourse before = grabBefore, now = current();
        grabBefore = null;
        if (before != null && now != null && !now.equals(before)) change(before, now, null);
    }

    /** For the development script: carry without a held button. */
    static boolean devHold;

    /** The wheel (from the mixin). True if it was for the wand. */
    public static boolean onScroll(double dy) {
        Minecraft mc = Minecraft.getInstance();
        if (!active || dy == 0 || Ui.screen(mc) != null) return false;
        int dir = dy > 0 ? 1 : -1;
        if (mc.hasShiftDown()) setRadius(radius + dir * (radius >= 8 ? 1 : radius >= 4 ? 0.5 : 0.25), onSelected());
        else if (grabBefore != null) grabDist = Math.max(1.5, Math.min(160, grabDist + dir * Math.max(0.5, grabDist * 0.08)));
        else dist = Math.max(1.5, Math.min(120, dist + dir * Math.max(0.5, dist * 0.08)));
        return true;
    }

    // ---------------------------------------------------------------- every frame

    static void frame(Minecraft mc) {
        if (!active || Ui.screen(mc) != null && !(Ui.screen(mc) instanceof HoopScreen)) return;
        HoopClient.View v = HoopClient.view(mc);
        if (grabBefore != null) {
            Vec3 p = v.pos().add(v.forward().scale(grabDist)).add(grabOffset);
            HoopCourse c = current();
            if (c != null && sel >= 0 && sel < c.size() && c.hoops().get(sel).pos().distance(p) > 0.01) HoopClientState.COURSES.put(c.id(), c.set(sel, c.hoops().get(sel).withPos(p)));
            ghost = null;
            hoverIndex = -1;
            return;
        }
        hover(mc, v);
        ghost = hoverIndex >= 0 ? null : aim(mc, v);
    }

    /** Where the hoop would go: on the line of sight, standing on the ground if that is what is looked at. */
    static Hoop aim(Minecraft mc, HoopClient.View v) {
        Vec3 normal = mc.hasControlDown() ? v.forward() : Hoop.snap(v.forward());
        Vec3 end = v.pos().add(v.forward().scale(dist));
        net.minecraft.world.phys.Vec3 a = new net.minecraft.world.phys.Vec3(v.pos().x(), v.pos().y(), v.pos().z()), b = new net.minecraft.world.phys.Vec3(end.x(), end.y(), end.z());
        BlockHitResult hit = mc.level.clip(new ClipContext(a, b, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, mc.player));
        if (hit.getType() == HitResult.Type.BLOCK) {
            var n = hit.getDirection().getUnitVec3();
            var l = hit.getLocation();
            // looking down at the ground means "a hoop standing here", not one lying in the grass
            if (n.y > 0.5 && !mc.hasControlDown()) normal = Hoop.snap(new Vec3(v.forward().x(), 0, v.forward().z()));
            double half = radius * Math.sqrt(Math.max(0, 1 - Math.pow(normal.x() * n.x + normal.y() * n.y + normal.z() * n.z, 2)));
            double off = n.y > 0.5 ? half + 0.3 : 0.3;
            end = new Vec3(l.x + n.x * off, l.y + n.y * off, l.z + n.z * off);
        }
        return new Hoop(mc.level.dimension().identifier().toString(), end, radius, normal, points);
    }

    /** The hoop that is pointed at: by its rim, or by its middle. */
    private static void hover(Minecraft mc, HoopClient.View v) {
        String dim = mc.level.dimension().identifier().toString();
        double best = 1e9;
        hoverIndex = -1;
        for (HoopCourse c : HoopClientState.COURSES.values()) {
            for (int i = 0; i < c.size(); i++) {
                Hoop h = c.hoops().get(i);
                if (!h.dimension().equals(dim)) continue;
                double t = pointed(h, v);
                if (t >= 0 && t < 192 && t < best) {
                    best = t;
                    hoverIndex = i;
                    hoverCourse = c.id();
                }
            }
        }
    }

    private static double pointed(Hoop h, HoopClient.View v) {
        Vec3 rel = h.pos().sub(v.pos());
        double along = rel.dot(v.forward());
        if (along > 0 && rel.sub(v.forward().scale(along)).length() < Math.max(0.35, along * 0.03)) return along;
        double den = v.forward().dot(h.normal());
        if (Math.abs(den) < 0.02) return -1;
        double t = rel.dot(h.normal()) / den;
        if (t <= 0.5) return -1;
        double rho = v.pos().add(v.forward().scale(t)).distance(h.pos());
        return Math.abs(rho - h.radius()) < Math.max(0.3, t * 0.025) ? t : -1;
    }

    // ---------------------------------------------------------------- guide

    private static String k(KeyMapping m) { return EditorKeys.name(m); }

    static void guide(HudCanvas c, Minecraft mc) {
        if (Ui.screen(mc) instanceof HoopScreen) return;
        HoopCourse x = current();
        Component title = x == null ? Component.translatable("raceline.hoop.guide.title_new", course) : Component.translatable("raceline.hoop.guide.title", x.id(), x.size(), HoopRender.rules(x));
        String size = String.format(Locale.ROOT, "%.1f", radius * 2), far = String.format(Locale.ROOT, "%.0f", dist);
        String right = word("right_click"), left = word("left_click"), wheel = word("wheel"), shift = "Shift + " + wheel;
        List<List<HoopHud.Piece>> l = new ArrayList<>();
        List<HoopHud.Piece> keys = List.of(piece(k(EditorKeys.TRIAL), "try"), piece(k(EditorKeys.PALETTE), "settings"), piece(k(EditorKeys.HELP), help ? "less" : "more"));
        boolean other = grabBefore == null && x != null && hoverIndex >= 0 && hoverIndex != sel && hoverCourse.equals(x.id()); // the numbers below would be taken for those of the hoop that is pointed at
        if (grabBefore != null) l.add(List.of(piece(left, "let_go")));
        else if (x == null || x.size() == 0) l.add(List.of(piece(right, "place_first")));
        else if (other) l.add(List.of(piece(left, "select_this", hoverIndex + 1), piece(word("left_hold"), "move", hoverIndex + 1)));
        else if (sel >= 0) l.add(List.of(piece(right, "place_after", sel + 1), piece(word("left_hold"), "move", sel + 1), piece(k(EditorKeys.DELETE), "delete", sel + 1)));
        else l.add(List.of(piece(right, "place"), piece(left, "select")));
        List<HoopHud.Piece> values = new ArrayList<>(other ? List.of() : List.of(piece(wheel, "distance", far), piece(shift, "size", size)));
        // points mean nothing in a course against the clock
        if (!other && x != null && x.mode() == HoopCourse.Mode.SCORE) values.add(piece(k(EditorKeys.PART_PREV) + " " + k(EditorKeys.PART_NEXT), "points", points));
        if (!help) values.addAll(keys);
        if (!values.isEmpty()) l.add(values);
        if (help) {
            l.add(List.of(piece(k(EditorKeys.BANK_LEFT) + " " + k(EditorKeys.BANK_RIGHT), "turn"), piece("Shift + " + k(EditorKeys.BANK_LEFT) + " " + k(EditorKeys.BANK_RIGHT), "tilt"), piece("Ctrl + " + right, "exact")));
            l.add(List.of(piece("Ctrl + " + k(EditorKeys.UNDO), "undo"), piece("Ctrl + " + k(EditorKeys.REDO), "redo"), piece(k(EditorKeys.NEW), "new")));
            l.add(keys);
        }
        HoopHud.guide(c, title, l);
    }

    private static String word(String key) { return Component.translatable("raceline.hoop.key." + key).getString(); }

    private static HoopHud.Piece piece(String key, String what, Object... args) { return new HoopHud.Piece(key, Component.translatable("raceline.hoop.guide." + what, args)); }
}
