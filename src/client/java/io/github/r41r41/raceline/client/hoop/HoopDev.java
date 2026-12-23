package io.github.r41r41.raceline.client.hoop;

import io.github.r41r41.raceline.RaceLineMod;
import io.github.r41r41.raceline.client.editor.Ui;
import io.github.r41r41.raceline.core.math.Vec3;
import io.github.r41r41.raceline.hoop.logic.Hoop;
import io.github.r41r41.raceline.hoop.logic.HoopCourse;
import net.minecraft.client.Minecraft;
import net.minecraft.network.protocol.game.ServerboundPlayerCommandPacket;
import net.minecraft.world.entity.Entity;

import java.util.Locale;

/**
 * Development only: the steps of the editor script that begin with {@code hoop}.
 * take | letgo | rclick | sel I | radius R | points P | turn YAW PITCH | delete | undo | redo | new | screen | trial | dist D | wheel N |
 * cheats (allow commands in this world) | glide (open the elytra) | fly SPEED [OFFSET] (blocks per tick towards the next hoop, passing OFFSET blocks beside its middle; 0 = stop) |
 * until count|go|result (the script waits for that) | dump
 */
public final class HoopDev {
    private HoopDev() {}

    private static double speed, offset;
    private static String until = "";

    /** Is the script waiting for something in a run? */
    public static boolean holds() {
        boolean there = switch (until) {
            case "count" -> HoopClientState.running();
            case "go" -> HoopClientState.running() && HoopClientState.ms() >= 0;
            case "result" -> HoopClientState.result != null;
            default -> true;
        };
        if (there) until = "";
        return !there;
    }

    public static void run(Minecraft mc, String[] a) {
        switch (a[1]) {
            case "take" -> { HoopEditor.devHold = true; HoopEditor.take(mc); }
            case "letgo" -> { HoopEditor.letGo(); HoopEditor.devHold = false; }
            case "rclick" -> HoopEditor.place(HoopEditor.aim(mc, HoopClient.view(mc)));
            case "sel" -> HoopEditor.pick(HoopEditor.course, Integer.parseInt(a[2]));
            case "radius" -> HoopEditor.setRadius(Double.parseDouble(a[2]), false);
            case "points" -> HoopEditor.setPoints(Integer.parseInt(a[2]), false);
            case "turn" -> HoopEditor.edit(h -> h.turned(Double.parseDouble(a[2]), Double.parseDouble(a[3])), "turn");
            case "delete" -> HoopEditor.deleteSelected();
            case "undo" -> HoopEditor.undo(false);
            case "redo" -> HoopEditor.undo(true);
            case "new" -> HoopEditor.newCourse();
            case "screen" -> Ui.setScreen(mc, new HoopScreen());
            case "trial" -> HoopEditor.trial();
            case "dist" -> HoopEditor.dist = Double.parseDouble(a[2]);
            case "wheel" -> { for (int i = 0; i < Math.abs(Integer.parseInt(a[2])); i++) HoopEditor.onScroll(Integer.signum(Integer.parseInt(a[2]))); }
            case "cheats" -> {
                var srv = mc.getSingleplayerServer();
                srv.execute(() -> {
                    //? if >=26.1 {
                    srv.setWorldAllowCommands(true);
                    //?} else {
                    /*srv.getPlayerList().setAllowCommandsForAllPlayers(true);
                    for (var p : srv.getPlayerList().getPlayers()) srv.getPlayerList().sendPlayerPermissionLevel(p);
                    *///?}
                });
            }
            case "glide" -> {
                boolean ok = mc.player.tryToStartFallFlying();
                if (ok) mc.player.connection.send(new ServerboundPlayerCommandPacket(mc.player, ServerboundPlayerCommandPacket.Action.START_FALL_FLYING));
                RaceLineMod.LOGGER.info("[HOOP-DEV] glide {}", ok);
            }
            case "fly" -> { speed = Double.parseDouble(a[2]); offset = a.length > 3 ? Double.parseDouble(a[3]) : 0; }
            case "until" -> until = a[2];
            case "dump" -> {
                RaceLineMod.LOGGER.info("[HOOP-DEV] course {} sel {} run {} result {} label moves {} at {}", HoopEditor.course, HoopEditor.sel, HoopClientState.hud.active(), HoopClientState.result, HoopRender.moves, mc.player.position());
                for (HoopCourse c : HoopClientState.COURSES.values()) {
                    StringBuilder b = new StringBuilder();
                    for (Hoop h : c.hoops()) b.append(String.format(Locale.ROOT, " [%.1f %.1f %.1f r%.2f n%.2f,%.2f,%.2f p%d]", h.pos().x(), h.pos().y(), h.pos().z(), h.radius(), h.normal().x(), h.normal().y(), h.normal().z(), h.points()));
                    RaceLineMod.LOGGER.info("[HOOP-DEV]  {} {} ordered={} seconds={} top={}{}", c.id(), c.mode(), c.ordered(), c.seconds(), HoopClientState.TOPS.get(c.id()), b);
                }
            }
            default -> RaceLineMod.LOGGER.warn("[HOOP-DEV] unknown step {}", a[1]);
        }
    }

    private static Vec3 lastWay = Vec3.Z;

    /** Moves whatever the player is on towards the next hoop (or straight on after the last one). */
    public static void tick(Minecraft mc) {
        if (speed <= 0 || mc.player == null) return;
        HoopCourse c = HoopClientState.runCourse();
        int next = HoopClientState.hud.next();
        Entity e = mc.player.getRootVehicle();
        var m = mc.player.getBoundingBox().getCenter();
        Vec3 at = new Vec3(m.x, m.y, m.z);
        if (c != null && next >= 0 && c.hoops().get(next).dimension().equals(mc.level.dimension().identifier().toString())) {
            Hoop h = c.hoops().get(next);
            Vec3 to = h.pos().add(h.normal().cross(Vec3.Y).normalizeOr(Vec3.X).scale(offset));
            Vec3 way = to.sub(at);
            // through the hoop, not only up to it
            if (way.length() > speed * 1.5) lastWay = way.normalizeOr(lastWay);
        }
        e.setDeltaMovement(lastWay.x() * speed, lastWay.y() * speed, lastWay.z() * speed);
        mc.player.setYRot((float) Math.toDegrees(Math.atan2(-lastWay.x(), lastWay.z())));
        mc.player.setXRot((float) -Math.toDegrees(Math.asin(Math.max(-1, Math.min(1, lastWay.y())))));
    }
}
