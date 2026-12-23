package io.github.r41r41.raceline.client.editor;

import io.github.r41r41.raceline.RaceLineMod;
import io.github.r41r41.raceline.core.math.Vec3;
import io.github.r41r41.raceline.core.motion.Validator;
import io.github.r41r41.raceline.core.track.SurfaceType;
import io.github.r41r41.raceline.core.track.Track;
import io.github.r41r41.raceline.editor.EditorItems;
import io.github.r41r41.raceline.editor.model.Draft;
import io.github.r41r41.raceline.editor.model.PartKind;
import net.minecraft.client.Minecraft;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Development only ({@code -Draceline.editorScript=<file>}): runs a script of editor operations, one line per step, calling the
 * same state operations the wand's keys and clicks call. Lines: wait N | say TEXT | cmd COMMAND | wand | look YAW PITCH | dist D |
 * rclick | lclick | place X Y Z | part KIND [v0 v1 ..] | confirm | sel I | move DX DY DZ | bank DEG | insert | delete | close | open |
 * undo | redo | save NAME | trial | trialstop | validate on|off | entry MPS | record | palette [TAB] | closescreen | new | surface NAME |
 * dump | hidegui on|off | stp X Y Z YAW PITCH | sgm MODE | sdemo ID | sfly | swand | pos | ground X Z | camera first|third | shot NAME (saved next to the script) | scmd COMMAND (run by the server, needs no cheats) | hoop ... (see client.hoop.HoopDev) | quit. A step runs after the previous one's wait; log lines start with [EDITOR-DEV].
 */
final class EditorDev {
    private EditorDev() {}

    private static final String SCRIPT = System.getProperty("raceline.editorScript", "");
    private static List<String> steps = new ArrayList<>();
    private static int pc;
    private static int wait = 120;

    static void init() {
        if (SCRIPT.isBlank()) return;
        try {
            for (String l : Files.readAllLines(Path.of(SCRIPT), StandardCharsets.UTF_8)) {
                l = l.strip();
                if (!l.isEmpty() && !l.startsWith("#")) steps.add(l);
            }
            RaceLineMod.LOGGER.info("[EDITOR-DEV] script {} ({} steps)", SCRIPT, steps.size());
        } catch (IOException e) {
            RaceLineMod.LOGGER.warn("[EDITOR-DEV] cannot read script: {}", e.toString());
        }
    }

    private static final boolean WATCH = Boolean.getBoolean("raceline.editorLog");
    private static String lastState = "";
    private static int watchClock;

    /** raceline.editorLog: 状態が変わるたびに 1 行ログに出す（本物の入力で試した結果を確かめるため）。 */
    private static void watch(Minecraft mc) {
        if (mc.player == null || ++watchClock % 4 != 0) return;
        EditorState s = EditorState.I;
        String st = "active=" + EditorClient.active() + " nodes=" + (s.draft == null ? -1 : s.draft.size())
                + " closed=" + (s.draft != null && s.draft.closed()) + " len=" + (s.draft == null || s.draft.build() == null ? "-" : String.format(Locale.ROOT, "%.1f", s.draft.build().length())) + " pos=" + (s.draft == null || s.sel < 0 || s.sel >= s.draft.size() ? "-" : String.format(Locale.ROOT, "%.1f,%.1f,%.1f", s.draft.nodes().get(s.sel).pos().x(), s.draft.nodes().get(s.sel).pos().y(), s.draft.nodes().get(s.sel).pos().z())) + " sel=" + s.sel + " mode=" + s.mode
                + " screen=" + (Ui.screen(mc) == null ? "none" : Ui.screen(mc).getClass().getSimpleName())
                + " hover=" + EditorView.hover.kind() + " place=" + String.format(Locale.ROOT, "%.1f", s.placeDist)
                + " undo=" + s.history.canUndo() + " rec=" + s.recording + " trial=" + s.trial
                + " check=" + (s.validation == null ? "-" : String.valueOf(s.validation.report().completed()));
        if (!st.equals(lastState)) {
            lastState = st;
            RaceLineMod.LOGGER.info("[EDITOR-DEV] state {}", st);
        }
    }

    static void tick(Minecraft mc) {
        if (WATCH) watch(mc);
        if (steps.isEmpty() || pc >= steps.size() || mc.player == null || mc.level == null) return;
        if (walk > 0) {
            mc.options.keyUp.setDown(--walk > 0);
            trace(mc);
        } else if (traceTicks > 0) {
            traceTicks--;
            trace(mc);
        }
        io.github.r41r41.raceline.client.hoop.HoopDev.tick(mc);
        if (io.github.r41r41.raceline.client.hoop.HoopDev.holds()) return;
        if (wait > 0) { wait--; return; }
        String line = steps.get(pc++);
        RaceLineMod.LOGGER.info("[EDITOR-DEV] > {}", line);
        try {
            run(mc, line.split("\\s+"));
        } catch (RuntimeException e) {
            RaceLineMod.LOGGER.warn("[EDITOR-DEV] step failed: {}", e.toString());
        }
    }

    private static int walk;
    private static int traceTicks;

    private static void trace(Minecraft mc) {
        var p = mc.player;
        RaceLineMod.LOGGER.info(String.format(Locale.ROOT, "[EDITOR-DEV] t pos %.2f %.2f %.2f v %.3f %.3f %.3f yaw %.0f pitch %.0f ground %b", p.getX(), p.getY(), p.getZ(),
                p.getDeltaMovement().x, p.getDeltaMovement().y, p.getDeltaMovement().z, p.getYRot(), p.getXRot(), p.onGround()));
    }

    private static double d(String[] a, int i) { return Double.parseDouble(a[i]); }

    private static void run(Minecraft mc, String[] a) {
        EditorState s = EditorState.I;
        switch (a[0]) {
            case "wait" -> wait = Integer.parseInt(a[1]);
            case "walk" -> { walk = Integer.parseInt(a[1]); mc.options.keyUp.setDown(true); } // 前へ歩く（待たずに次の行へ進む）
            case "trace" -> traceTicks = Integer.parseInt(a[1]);
            case "say" -> RaceLineMod.LOGGER.info("[EDITOR-DEV] say {}", String.join(" ", java.util.Arrays.copyOfRange(a, 1, a.length)));
            case "cmd" -> mc.player.connection.sendCommand(String.join(" ", java.util.Arrays.copyOfRange(a, 1, a.length)));
            case "wand" -> {
                var inv = mc.player.getInventory();
                for (int i = 0; i < 9; i++) {
                    if (inv.getItem(i).getItem() == EditorItems.WAND) { inv.setSelectedSlot(i); return; }
                }
                mc.player.connection.sendCommand("raceline editor wand");
                wait = 20;
                pc--; // もう一度
            }
            case "look" -> { mc.player.setYRot((float) d(a, 1)); mc.player.setXRot((float) d(a, 2)); }
            case "dist" -> s.placeDist = d(a, 1);
            case "rclick" -> { EditorView.computeTarget(mc, s.placeDist); EditorInput.onRightClick(mc, s); }
            case "lclick" -> { EditorView.computeHover(s, mc); EditorInput.onLeftClick(mc, s); }
            case "place" -> s.placePoint(new Vec3(d(a, 1), d(a, 2), d(a, 3)), new Vec3(-Math.sin(Math.toRadians(mc.player.getYRot())), 0, Math.cos(Math.toRadians(mc.player.getYRot()))));
            case "part" -> {
                PartKind k = PartKind.valueOf(a[1].toUpperCase(Locale.ROOT));
                s.startPart(k);
                double[] v = s.values(k);
                for (int i = 2; i < a.length && i - 2 < v.length; i++) v[i - 2] = d(a, i);
                s.updateGhost();
            }
            case "confirm" -> s.confirmPart();
            case "sel" -> s.sel = Integer.parseInt(a[1]);
            case "move" -> {
                Vec3 p = s.draft.nodes().get(s.sel).pos();
                s.change(s.draft.move(s.sel, p.add(new Vec3(d(a, 1), d(a, 2), d(a, 3)))));
            }
            case "bank" -> s.bankSelected(d(a, 1));
            case "insert" -> s.insertAfterSelected();
            case "delete" -> s.deleteSelected();
            case "close" -> s.setClosed(true);
            case "open" -> s.setClosed(false);
            case "undo" -> s.undo();
            case "redo" -> s.redo();
            case "save" -> s.save(a[1]);
            case "trial" -> s.startTrial();
            case "trialstop" -> s.stopTrial();
            case "validate" -> s.setValidate(a[1].equals("on"));
            case "entry" -> { s.entrySpeedMps = d(a, 1); s.requestValidation(); }
            case "record" -> s.toggleRecording(mc);
            case "palette" -> {
                if (a.length > 1) { try { var f = PaletteScreen.class.getDeclaredField("lastTab"); f.setAccessible(true); f.setInt(null, Integer.parseInt(a[1])); } catch (ReflectiveOperationException ignored) {} }
                Ui.setScreen(mc, new PaletteScreen());
            }
            case "closescreen" -> Ui.setScreen(mc, null);
            case "new" -> s.newTrack();
            case "sample" -> s.placeSample(mc);
            case "pause" -> Ui.setScreen(mc, new net.minecraft.client.gui.screens.PauseScreen(true));
            case "press" -> press(mc, String.join(" ", java.util.Arrays.copyOfRange(a, 1, a.length)));
            case "wandslot" -> { // give nothing, only take the wand that is there
                for (int i = 0; i < 9; i++) if (mc.player.getInventory().getItem(i).getItem() == EditorItems.WAND) mc.player.getInventory().setSelectedSlot(i);
            }
            case "pick" -> s.selectTrack(io.github.r41r41.raceline.world.TrackLookups.client().get(s.dimension(), a[1]));
            case "surface" -> s.setPenSurface(SurfaceType.valueOf(a[1].toUpperCase(Locale.ROOT)));
            case "shot" -> {
                RaceLineMod.LOGGER.info("[EDITOR-DEV] SHOT {}", a[1]);
                io.github.r41r41.raceline.client.ride.DevCapture.save(mc, Path.of(System.getProperty("raceline.editorScript")).toAbsolutePath().getParent(), a[1] + ".png");
            }
            case "dump" -> dump(s);
            //? if >=26.1 {
            case "hidegui" -> RaceLineMod.LOGGER.info("[EDITOR-DEV] hidegui is not available on this version");
            //?} else {
            /*case "hidegui" -> mc.options.hideGui = a[1].equals("on");
            *///?}
            case "pos" -> RaceLineMod.LOGGER.info("[EDITOR-DEV] pos {} {} {} yaw {} pitch {}", mc.player.getX(), mc.player.getY(), mc.player.getZ(), mc.player.getYRot(), mc.player.getXRot());
            case "ground" -> RaceLineMod.LOGGER.info("[EDITOR-DEV] ground {} {} = {}", a[1], a[2],
                    mc.level.getHeight(net.minecraft.world.level.levelgen.Heightmap.Types.MOTION_BLOCKING, (int) d(a, 1), (int) d(a, 2)));
            case "stp" -> serverDo(mc, (srv, sp) -> sp.teleportTo(sp.level(), d(a, 1), d(a, 2), d(a, 3), java.util.Set.of(), (float) d(a, 4), (float) d(a, 5), true));
            case "sgm" -> serverDo(mc, (srv, sp) -> sp.setGameMode(net.minecraft.world.level.GameType.valueOf(a[1].toUpperCase(Locale.ROOT))));
            case "sdemo" -> serverDo(mc, (srv, sp) -> {
                var f = sp.position();
                var look = sp.getLookAngle();
                Track t = io.github.r41r41.raceline.world.DemoTracks.build(a[1], new Vec3(f.x, f.y + 0.4, f.z), new Vec3(look.x, 0, look.z));
                io.github.r41r41.raceline.world.TrackWorld.server().put(sp.level().dimension().identifier().toString(), t);
                RaceLineMod.LOGGER.info("[EDITOR-DEV] demo track {} built at {} {} {}", a[1], f.x, f.y, f.z);
            });
            case "sfly" -> serverDo(mc, (srv, sp) -> {
                sp.getAbilities().mayfly = true;
                sp.getAbilities().flying = true;
                sp.onUpdateAbilities();
            });
            case "scmd" -> serverDo(mc, (srv, sp) -> srv.getCommands().performPrefixedCommand(
                    srv.createCommandSourceStack().withEntity(sp).withLevel(sp.level()).withPosition(sp.position()).withRotation(sp.getRotationVector()),
                    String.join(" ", java.util.Arrays.copyOfRange(a, 1, a.length))));
            case "swand" -> serverDo(mc, (srv, sp) -> sp.getInventory().add(new net.minecraft.world.item.ItemStack(EditorItems.WAND)));
            case "camera" -> mc.options.setCameraType(a[1].equals("third") ? net.minecraft.client.CameraType.THIRD_PERSON_BACK : net.minecraft.client.CameraType.FIRST_PERSON);
            case "hoop" -> io.github.r41r41.raceline.client.hoop.HoopDev.run(mc, a);
            case "quit" -> mc.stop();
            default -> RaceLineMod.LOGGER.warn("[EDITOR-DEV] unknown step {}", a[0]);
        }
    }

    /** Clicks the button of the open screen whose text contains this (a language key is translated first), the way the mouse would. */
    private static void press(Minecraft mc, String text) {
        var screen = Ui.screen(mc);
        String want = net.minecraft.network.chat.Component.translatable(text).getString();
        var all = new ArrayList<net.minecraft.client.gui.components.AbstractWidget>();
        if (screen != null) widgets(screen, all);
        for (var w : all) {
            if (!w.isActive() || !w.getMessage().getString().contains(want)) continue;
            var e = new net.minecraft.client.input.MouseButtonEvent(w.getX() + w.getWidth() / 2.0, w.getY() + w.getHeight() / 2.0, new net.minecraft.client.input.MouseButtonInfo(com.mojang.blaze3d.platform.InputConstants.MOUSE_BUTTON_LEFT, 0));
            mc.setLastInputType(net.minecraft.client.InputType.MOUSE);
            boolean ok = screen.mouseClicked(e, false);
            screen.mouseReleased(e);
            RaceLineMod.LOGGER.info("[EDITOR-DEV] pressed '{}' {} -> {}", w.getMessage().getString(), ok, Ui.screen(mc) == null ? "none" : Ui.screen(mc).getClass().getSimpleName());
            return;
        }
        RaceLineMod.LOGGER.warn("[EDITOR-DEV] no button '{}' among {}", want, all.stream().map(w -> w.getMessage().getString()).toList());
    }

    private static void widgets(net.minecraft.client.gui.components.events.ContainerEventHandler c, List<net.minecraft.client.gui.components.AbstractWidget> out) {
        for (var x : c.children()) {
            if (x instanceof net.minecraft.client.gui.components.events.ContainerEventHandler k) widgets(k, out);
            if (x instanceof net.minecraft.client.gui.components.AbstractWidget w) out.add(w);
        }
    }

    private static void serverDo(Minecraft mc, java.util.function.BiConsumer<net.minecraft.server.MinecraftServer, net.minecraft.server.level.ServerPlayer> f) {
        var srv = mc.getSingleplayerServer();
        if (srv == null || mc.player == null) return;
        java.util.UUID id = mc.player.getUUID();
        srv.execute(() -> {
            var sp = srv.getPlayerList().getPlayer(id);
            if (sp != null) f.accept(srv, sp);
        });
    }

    private static void dump(EditorState s) {
        Draft dr = s.draft;
        if (dr == null) { RaceLineMod.LOGGER.info("[EDITOR-DEV] dump: no draft"); return; }
        Track t = dr.build();
        StringBuilder sb = new StringBuilder("[EDITOR-DEV] dump: id=" + dr.id() + " nodes=" + dr.size() + " closed=" + dr.closed()
                + " len=" + (t == null ? "n/a" : String.format(Locale.ROOT, "%.1f", t.length())) + " sel=" + s.sel + " mode=" + s.mode
                + " hist(undo=" + s.history.canUndo() + ",redo=" + s.history.canRedo() + ") server=" + s.serverId);
        EditorState.ValResult v = s.validation;
        if (v != null) {
            sb.append(" check{completed=").append(v.report().completed()).append(" exit=")
                    .append(String.format(Locale.ROOT, "%.1f", v.report().exitSpeed() * 20)).append("m/s issues=[");
            for (Validator.Issue is : v.report().issues()) {
                sb.append(is.kind()).append('@').append(String.format(Locale.ROOT, "%.0f-%.0f ", is.s0(), is.s1()));
            }
            sb.append("]}");
        } else sb.append(" check=none");
        RaceLineMod.LOGGER.info(sb.toString());
    }
}
