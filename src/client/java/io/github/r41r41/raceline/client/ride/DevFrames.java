package io.github.r41r41.raceline.client.ride;

import io.github.r41r41.raceline.ride.RideRuntime;
import io.github.r41r41.raceline.ride.RideSession;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3f;

import java.io.BufferedWriter;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;

/** Dev only (-Draceline.frameLog=path): one CSV row per rendered frame, to find stalls / jumps / turns around portal crossings. */
public final class DevFrames {
    private DevFrames() {}

    private static final String PATH = System.getProperty("raceline.frameLog", "");
    private static BufferedWriter out;
    private static long t0;

    // -Draceline.frameShots=<dir>: a picture of every frame around the first crossings (14 before, 45 after), named c<k>_<+frame>.png
    private static final String SHOTS = System.getProperty("raceline.frameShots", "");
    private static final int PRE = Integer.getInteger("raceline.frameShotsPre", 14), POST = Integer.getInteger("raceline.frameShotsPost", 45), MAX_CROSSINGS = Integer.getInteger("raceline.frameShotsMax", 4);
    private static final java.util.ArrayDeque<Object[]> ring = new java.util.ArrayDeque<>();
    private static long frameNo;
    private static int crossings = 0;
    private static long crossFrame = Long.MIN_VALUE;
    private static Vec3 lastCam;
    private static double lastStep;

    private static final boolean INVERTED = Boolean.getBoolean("raceline.frameShotsInverted");
    /** -Draceline.frameShotsInBlock=true: the trigger is "the camera is inside a solid block" (black picture). */
    private static final boolean IN_BLOCK = Boolean.getBoolean("raceline.frameShotsInBlock");

    private static void shots(Vec3 camPos, float upY) {
        net.minecraft.client.Minecraft mc = net.minecraft.client.Minecraft.getInstance();
        double step = lastCam == null ? 0 : camPos.distanceTo(lastCam);
        if (lastCam != null && (IN_BLOCK ? inBlock(camPos) : INVERTED ? upY < -0.8f : step > 20 && lastStep > 0.25) && crossings < MAX_CROSSINGS && frameNo > 200
                && (crossFrame == Long.MIN_VALUE || frameNo - crossFrame > POST + (INVERTED || IN_BLOCK ? 300 : 0))) {
            crossFrame = frameNo;
            crossings++;
            synchronized (ring) {
                for (Object[] o : ring) {
                    long fn = (Long) o[0];
                    if (fn >= crossFrame - PRE) keep(fn, (com.mojang.blaze3d.platform.NativeImage) o[1]);
                    else ((com.mojang.blaze3d.platform.NativeImage) o[1]).close();
                }
                ring.clear();
            }
        }
        lastCam = camPos;
        lastStep = step > 20 ? lastStep : step;
        pendingFn = frameNo; // the picture is taken at the start of the next loop, when the main target holds this frame fully drawn
    }

    private static boolean inBlock(Vec3 p) {
        net.minecraft.client.Minecraft mc = net.minecraft.client.Minecraft.getInstance();
        return mc.level != null && mc.level.getBlockState(net.minecraft.core.BlockPos.containing(p)).canOcclude();
    }

    private static long pendingFn = -1;

    /** Called at the start of every client loop (Minecraft.runTick): takes the picture of the frame drawn just before. */
    private static boolean tuned;

    public static void captureQueued() {
        if (!tuned && enabled()) {
            // measuring: no frame-rate drop while "idle" (the vanilla AFK limit changes the frame interval from 17 ms to 33 ms after a minute)
            net.minecraft.client.Minecraft m = net.minecraft.client.Minecraft.getInstance();
            if (m.options != null) {
                tuned = true;
                m.options.inactivityFpsLimit().set(net.minecraft.client.InactivityFpsLimit.MINIMIZED);
                m.options.framerateLimit().set(60);
            }
        }
        if (pendingFn < 0 || SHOTS.isEmpty()) return;
        final long fn = pendingFn;
        pendingFn = -1;
        net.minecraft.client.Minecraft mc = net.minecraft.client.Minecraft.getInstance();
        net.minecraft.client.Screenshot.takeScreenshot(DevCapture.mainTarget(mc), image -> {
            synchronized (ring) {
                if (crossFrame != Long.MIN_VALUE && fn >= crossFrame - PRE && fn <= crossFrame + POST) {
                    keep(fn, image);
                    if (fn >= crossFrame + POST) flush();
                    return;
                }
                ring.addLast(new Object[]{fn, image});
                while (ring.size() > PRE + 4) ((com.mojang.blaze3d.platform.NativeImage) ring.pollFirst()[1]).close();
            }
        });
    }

    // The pictures around a crossing stay in memory until the last one is taken: writing PNGs on the render thread would stall
    // the frames being measured (the game, the server and the road run on while the loop writes). A worker thread writes them.
    private static final java.util.ArrayList<Object[]> kept = new java.util.ArrayList<>();
    private static final java.util.concurrent.ExecutorService WRITER = java.util.concurrent.Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "raceline-frame-writer");
        t.setDaemon(true);
        return t;
    });

    static {
        Runtime.getRuntime().addShutdownHook(new Thread(() -> {
            WRITER.shutdown();
            try {
                WRITER.awaitTermination(60, java.util.concurrent.TimeUnit.SECONDS);
            } catch (InterruptedException ignored) {
                // dev only
            }
        }));
    }

    private static void keep(long fn, com.mojang.blaze3d.platform.NativeImage img) {
        kept.add(new Object[]{crossings, fn - crossFrame, img});
    }

    private static void flush() {
        final java.util.ArrayList<Object[]> batch = new java.util.ArrayList<>(kept);
        kept.clear();
        WRITER.submit(() -> {
            for (Object[] o : batch) {
                try (com.mojang.blaze3d.platform.NativeImage img = (com.mojang.blaze3d.platform.NativeImage) o[2]) {
                    long rel = (Long) o[1];
                    Path dir = Path.of(SHOTS);
                    Files.createDirectories(dir);
                    img.writeToFile(dir.resolve(String.format(Locale.ROOT, "c%d_%s%02d.png", (Integer) o[0], rel < 0 ? "m" : "p", Math.abs(rel))));
                } catch (IOException e) {
                    // dev only
                }
            }
        });
    }

    private static Vec3 drawn(Entity v, float partial) {
        Vec3 base = new Vec3(net.minecraft.util.Mth.lerp(partial, v.xo, v.getX()), net.minecraft.util.Mth.lerp(partial, v.yo, v.getY()),
                net.minecraft.util.Mth.lerp(partial, v.zo, v.getZ()));
        return v.isVehicle() ? CrossCam.boat(base) : base.add(CrossCam.offset());
    }

    public static boolean enabled() { return !PATH.isEmpty(); }

    public static void log(Entity cam, float partial, Vec3 camPos, Vector3f fwd, Vector3f up) {
        if (!enabled() || cam == null) return;
        try {
            if (out == null) {
                out = Files.newBufferedWriter(Path.of(PATH), StandardCharsets.UTF_8);
                out.write("ms,tick,partial,dim,eid,camx,camy,camz,fx,fy,fz,ux,uy,uz,ex,ey,ez,dx,dy,dz,yrot,xrot,local,ses,s,portals,frame_age,bx,by,bz,hasveh\n");
                t0 = System.nanoTime();
            }
            frameNo++;
            if (!SHOTS.isEmpty()) shots(camPos, up.y());
            Entity v = cam.getVehicle() != null ? cam.getVehicle() : cam;
            RideSession s = RideRuntime.carrier(cam);
            Vec3 d = v.getDeltaMovement();
            out.write(String.format(Locale.ROOT, "%.1f,%d,%.3f,%s,%d,%.4f,%.4f,%.4f,%.4f,%.4f,%.4f,%.4f,%.4f,%.4f,%.4f,%.4f,%.4f,%.4f,%.4f,%.4f,%.2f,%.2f,%d,%d,%.2f,%d,%d,%.4f,%.4f,%.4f,%d%n",
                    (System.nanoTime() - t0) / 1e6, cam.level().getGameTime(), partial, cam.level().dimension().identifier().getPath(), v.getId(),
                    camPos.x, camPos.y, camPos.z, fwd.x(), fwd.y(), fwd.z(), up.x(), up.y(), up.z(),
                    net.minecraft.util.Mth.lerp(partial, v.xo, v.getX()), net.minecraft.util.Mth.lerp(partial, v.yo, v.getY()),
                    net.minecraft.util.Mth.lerp(partial, v.zo, v.getZ()), d.x, d.y, d.z,
                    cam.getYRot(), cam.getXRot(), RideLook.local() ? 1 : 0, s != null ? 1 : 0, s != null && s.state != null ? s.state.s : -1.0,
                    s != null && s.state != null ? s.state.portals : -1, s != null ? (int) (cam.level().getGameTime() - s.updateTick) : -1,
                    drawn(v, partial).x, drawn(v, partial).y, drawn(v, partial).z, cam.getVehicle() != null ? 1 : 0));
            out.flush();
        } catch (IOException e) {
            // dev only
        }
    }
}
