package io.github.r41r41.raceline.client.hoop;

import io.github.r41r41.raceline.hoop.HoopPayloads;
import io.github.r41r41.raceline.hoop.logic.HoopCourse;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundEvents;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/** What the client knows about the hoops: the courses, the player's own run, and what just happened. Client thread only. */
final class HoopClientState {
    private HoopClientState() {}

    static final double FLASH_MS = 650, POPUP_MS = 1300, RESULT_MS = 14000, RESULT_BIG_MS = 3500, TOAST_MS = 3000, GO_MS = 900;

    static final Map<String, HoopCourse> COURSES = new TreeMap<>();
    /** Who holds the record of a course, and with what. */
    record Top(String name, int value) {}

    static final Map<String, Top> TOPS = new HashMap<>();
    /** Changes sent by this client that the server has not answered yet. Until then, its answers are older than what is shown. */
    private static final Map<String, Integer> PENDING = new HashMap<>();

    static HoopPayloads.HudS2C hud = HoopPayloads.HudS2C.NONE;
    private static long hudNano;
    /** The run began with a countdown. */
    static boolean go;
    static HoopPayloads.PassS2C pass;
    static long passNano;
    static HoopPayloads.ResultS2C result;
    static long resultNano;
    static Component toast;
    static long toastNano;

    record Flash(String course, int index, boolean bullseye, long nano) {}

    static final List<Flash> FLASHES = new ArrayList<>();
    private static int lastCount;

    static double since(long nano) { return (System.nanoTime() - nano) / 1e6; }

    static boolean running() { return hud.active(); }

    /** The course of the run, or null. */
    static HoopCourse runCourse() { return hud.active() ? COURSES.get(hud.course()) : null; }

    /** The clock of the run: negative before GO. */
    static double ms() { return hud.ms() + since(hudNano); }

    /** What the clock on the screen shows. In a time course it waits for the first hoop, also after GO. */
    static double clock() {
        HoopCourse c = runCourse();
        return go && c != null && c.mode() == HoopCourse.Mode.TIME && hud.count() == 0 ? 0 : Math.max(0, ms());
    }

    /** The course whose result is shown, or null. */
    static HoopCourse resultCourse() { return result == null || hud.active() || since(resultNano) > RESULT_MS ? null : COURSES.get(result.course()); }

    static void clear() {
        COURSES.clear();
        TOPS.clear();
        PENDING.clear();
        FLASHES.clear();
        hud = HoopPayloads.HudS2C.NONE;
        pass = null;
        result = null;
        toast = null;
    }

    static void sent(String id) { PENDING.merge(id, 1, Integer::sum); }

    static void onCourse(HoopPayloads.CourseS2C m) {
        String id = m.course().id();
        if (m.topName().isEmpty()) TOPS.remove(id);
        else TOPS.put(id, new Top(m.topName(), m.topValue()));
        int left = PENDING.getOrDefault(id, 0) - 1;
        if (left > 0) {
            PENDING.put(id, left);
            return;
        }
        PENDING.remove(id);
        if (HoopEditor.grabbing(id)) return; // it is sent when it is let go
        COURSES.put(id, m.course());
        HoopEditor.coursesChanged();
    }

    static void onRemove(String id) {
        if (id.isEmpty()) {
            clear();
            return;
        }
        PENDING.remove(id);
        COURSES.remove(id);
        TOPS.remove(id);
        HoopEditor.coursesChanged();
    }

    static void onHud(HoopPayloads.HudS2C m) {
        boolean same = m.active() && hud.active() && hud.course().equals(m.course());
        double shown = same ? ms() : 0;
        hud = m;
        hudNano = System.nanoTime();
        // the clock on the screen runs by itself; small differences (a tick, the network) must not make it jump
        if (same && Math.abs(shown - m.ms()) < 120) hudNano -= (long) ((shown - m.ms()) * 1e6);
        if (m.active() && !same) {
            result = null;
            if (since(passNano) > 250) pass = null; // the first hoop is told before the run
            go = m.ms() < 0;
            lastCount = 99;
        }
        if (m.count() > 0) go = false; // the clock starts over at the first hoop
    }

    /** Steps of a major scale: a row of hoops climbs up. */
    private static final int[] SCALE = {0, 2, 4, 5, 7, 9, 11, 12, 14, 16, 17, 19, 21, 23, 24};

    static void onPass(HoopPayloads.PassS2C m) {
        pass = m;
        passNano = System.nanoTime();
        if (!m.counted()) {
            HoopClient.sound(SoundEvents.NOTE_BLOCK_BASS.value(), 0.6f, 0.7f);
            return;
        }
        int n = Math.min(m.total() - 1, SCALE.length - 1);
        HoopClient.sound(SoundEvents.NOTE_BLOCK_BELL.value(), (float) Math.pow(2, (SCALE[Math.max(0, n)] - 12) / 12.0), 0.9f);
        if (m.bullseye() && m.points() > 0) HoopClient.sound(SoundEvents.AMETHYST_BLOCK_CHIME, 1.4f, 1f);
    }

    static void onFlash(HoopPayloads.FlashS2C m) { FLASHES.add(new Flash(m.course(), m.index(), m.bullseye(), System.nanoTime())); }

    static void onResult(HoopPayloads.ResultS2C m) {
        result = m;
        resultNano = System.nanoTime();
        if (m.place() > 0) HoopClient.sound(SoundEvents.UI_TOAST_CHALLENGE_COMPLETE/*? if >=26.1 {*/.value()/*?}*/, 1f, 0.7f);
        else HoopClient.sound(SoundEvents.PLAYER_LEVELUP, 1f, 0.6f);
    }

    static void toast(String key, Object... args) {
        toast = Component.translatable(key, args);
        toastNano = System.nanoTime();
    }

    static void tick(Minecraft mc) {
        if (mc.isPaused()) {
            hudNano += 50_000_000L;
            return;
        }
        FLASHES.removeIf(f -> since(f.nano()) > FLASH_MS);
        if (!hud.active()) return;
        // 3, 2, 1, GO
        int count = (int) Math.ceil(-ms() / 1000.0);
        if (count != lastCount && lastCount != 99 || count > 0 && lastCount == 99) {
            if (count > 0) HoopClient.sound(SoundEvents.NOTE_BLOCK_PLING.value(), 0.75f, 0.8f);
            else if (lastCount == 1) HoopClient.sound(SoundEvents.NOTE_BLOCK_PLING.value(), 1.5f, 1f);
        }
        lastCount = count;
    }
}
