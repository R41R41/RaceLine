package io.github.r41r41.raceline.client.ride;

import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.pipeline.RenderTarget;
import io.github.r41r41.raceline.RaceLineMod;
import io.github.r41r41.raceline.core.math.Vec3;
import io.github.r41r41.raceline.core.motion.MotionState;
import io.github.r41r41.raceline.ride.RideRuntime;
import io.github.r41r41.raceline.ride.RideSession;
import net.minecraft.client.CameraType;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;

/**
 * Development only ({@code -Draceline.devCapture=<dir>}): takes screenshots of the game's own frame at interesting points
 * of a ride (loop top, wall), alternating first and third person per lap, and logs what the camera sees.
 */
public final class DevCapture {
    private DevCapture() {}

    private static final String DIR = System.getProperty("raceline.devCapture");
    private static final int MAX_SHOTS = Integer.getInteger("raceline.devCaptureMax", 40);
    private static int shots;
    private static int lapShots;
    private static final int PER_LAP = 7;
    private static long lastShotTick = -100;
    private static int lastLap = Integer.MIN_VALUE;
    private static String lastRegion = "";

    public static boolean enabled() { return DIR != null && !DIR.isBlank(); }

    public static void tick(Minecraft mc) {
        if (!enabled() || mc.player == null || mc.level == null || shots >= MAX_SHOTS) return;
        RideSession s = RideRuntime.carrier(mc.player);
        if (s == null || s.state == null || !s.state.onTrack) return;
        MotionState st = s.state;
        long now = mc.level.getGameTime();
        // per lap alternate the camera: first person on even laps, third on odd
        if (st.laps != lastLap) {
            lastLap = st.laps;
            lapShots = 0;
            mc.options.setCameraType((st.laps & 1) == 0 ? CameraType.FIRST_PERSON : CameraType.THIRD_PERSON_BACK);
        }
        Vec3 n = st.track.frameAt(st.s).n();
        String region = n.y() < -0.85 ? "looptop" : Math.abs(n.y()) < 0.15 ? "wall" : n.y() < 0 ? "inverted" : "";
        if (region.isEmpty()) {
            lastRegion = "";
            return;
        }
        int gap = 3;
        if (!region.equals(lastRegion)) {
            lastRegion = region;
            lastShotTick = now - 100;
        }
        if (now - lastShotTick < gap || lapShots >= PER_LAP) return;
        lastShotTick = now;
        String name = String.format("lap%d_%s_%s_%03d_s%d.png", st.laps, region,
                mc.options.getCameraType().isFirstPerson() ? "first" : "third", shots, (int) st.s);
        shots++;
        lapShots++;
        RaceLineMod.LOGGER.info("[RIDE] capture {} u={} fn={} nY={} camUpY={} camFwdY={}", name, f(st.u), f(st.lastNormalForce), f(n.y()), f(RideCamera.lastUpY), f(RideCamera.lastFwdY));
        save(mc, name);
    }

    private static void save(Minecraft mc, String name) { save(mc, Paths.get(DIR), name); }

    /** Saves the game's own frame (no window border, works while the window is covered). */
    public static void save(Minecraft mc, Path dir, String name) {
        try {
            Files.createDirectories(dir);
        } catch (IOException e) {
            RaceLineMod.LOGGER.warn("[RIDE] capture dir: {}", e.toString());
            return;
        }
        RenderTarget target = mainTarget(mc);
        Screenshot.takeScreenshot(target, image -> {
            try (NativeImage img = image) {
                img.writeToFile(dir.resolve(name));
            } catch (IOException e) {
                RaceLineMod.LOGGER.warn("[RIDE] capture write: {}", e.toString());
            }
        });
    }

    static RenderTarget mainTarget(Minecraft mc) {
        //? if >=26.1 {
        return mc.gameRenderer.mainRenderTarget();
        //?} else {
        /*return mc.getMainRenderTarget();
        *///?}
    }

    private static String f(double v) { return String.format(java.util.Locale.ROOT, "%.3f", v); }
}
