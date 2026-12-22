package io.github.r41r41.raceline.client.race;

import io.github.r41r41.raceline.race.RacePayloads;

/** What the server last told this client about the race it is in (client thread only). */
public final class RaceClientState {
    private RaceClientState() {}

    static RacePayloads.Hud hud;
    static long hudNano;
    static RacePayloads.InfoS2C info;
    static float[] ghost = new float[0];
    static int ghostLapMs;
    static RacePayloads.ResultS2C result;
    static long resultNano;

    /** Entity ids of the other racers of the room (vehicles and riders); empty outside a race. */
    static volatile int[] otherRacers = new int[0];

    private static final java.util.HashMap<Integer, Boolean> HIDDEN = new java.util.HashMap<>();
    private static final java.util.HashMap<Integer, Boolean> GHOST = new java.util.HashMap<>();
    /** When a hidden racer first got farther than the "off" distance (nanoTime), to come back only after HOLD. */
    private static final java.util.HashMap<Integer, Long> AWAY = new java.util.HashMap<>();
    static final double HOLD_BAND = 1.5;
    static final long HOLD_NANOS = (long) (dp("raceline.race.hideHold", 0.5) * 1e9);

    private static boolean isRacer(int id) {
        for (int i : otherRacers) if (i == id) return true;
        return false;
    }

    /** Distance from the camera to the middle of the body, at the position the renderer draws (interpolated), not the tick position. */
    private static double dist(net.minecraft.world.entity.Entity e, double cx, double cy, double cz) {
        double dx, dy, dz;
        if (LEGACY) {
            dx = e.getX() - cx; dy = e.getY() + e.getBbHeight() * 0.5 - cy; dz = e.getZ() - cz;
        } else {
            float pt = net.minecraft.client.Minecraft.getInstance().getDeltaTracker().getGameTimeDeltaPartialTick(false);
            net.minecraft.world.phys.Vec3 v = e.getPosition(pt);
            dx = v.x - cx; dy = v.y + e.getBbHeight() * 0.5 - cy; dz = v.z - cz;
        }
        return Math.sqrt(dx * dx + dy * dy + dz * dz);
    }

    /**
     * Called for every entity the renderer considers ("draw it from this camera position?"). For another racer's vehicle that is not a
     * living thing (the boat) the answer is "no" while the camera is near; its rider (or a walker) is drawn translucent instead
     * ({@link #ghostNear}), so the name tag stays. Coming back needs a larger distance than going away (no flicker at the border).
     */
    public static boolean hideNearRacer(net.minecraft.world.entity.Entity e, double cx, double cy, double cz) {
        if (otherRacers.length == 0 || devHideOff() || !isRacer(e.getId())) return false;
        double d = dist(e, cx, cy, cz);
        boolean living = e instanceof net.minecraft.world.entity.LivingEntity;
        boolean was = Boolean.TRUE.equals((living ? GHOST : HIDDEN).get(e.getId()));
        double on = living ? GHOST_ON : HIDE_ON, off = living ? GHOST_OFF : HIDE_OFF;
        boolean now;
        if (LEGACY) now = d < HIDE_LEGACY;
        else if (!was) now = d < on;
        else if (d < off) { AWAY.remove(e.getId()); now = true; }
        else if (d >= off + HOLD_BAND) { AWAY.remove(e.getId()); now = false; }
        else {
            // Just past the border (the distance wobbles by about half a block when two racers run side by side): come back only after staying
            // out for HOLD seconds. Without this, one pass alongside flipped the state up to eleven times in a row (measured with logNear).
            long t = System.nanoTime();
            long since = AWAY.computeIfAbsent(e.getId(), k -> t);
            now = t - since < HOLD_NANOS;
            if (!now) AWAY.remove(e.getId());
        }
        (living ? GHOST : HIDDEN).put(e.getId(), now);
        if (LOG_NEAR) logNear(e.getId(), living, d, now);
        return !living && now;
    }

    /** Is this (living) racer to be drawn translucent now? Decided in {@link #hideNearRacer}. */
    public static boolean ghostNear(net.minecraft.world.entity.Entity e) {
        return !devHideOff() && Boolean.TRUE.equals(GHOST.get(e.getId())) && isRacer(e.getId());
    }

    private static final boolean LEGACY = Boolean.getBoolean("raceline.race.hideLegacy");
    private static final boolean LOG_NEAR = Boolean.getBoolean("raceline.race.logNear");
    private static java.io.PrintWriter nearLog;

    private static void logNear(int id, boolean living, double d, boolean hidden) {
        try {
            if (nearLog == null) nearLog = new java.io.PrintWriter(new java.io.FileWriter("raceline-near-" + System.getProperty("raceline.race.nearTag", "x") + (LEGACY ? "-legacy" : "-new") + ".log", false), true);
            nearLog.println(System.nanoTime() / 1000 + " " + id + " " + (living ? "L" : "B") + " " + String.format(java.util.Locale.ROOT, "%.3f", d) + " " + (hidden ? 1 : 0));
        } catch (java.io.IOException ignored) {
        }
    }

    /** Development: while the file named by -Draceline.race.hideFlag exists, nothing is hidden (for before/after screenshots in one run). */
    private static final String HIDE_FLAG = System.getProperty("raceline.race.hideFlag", "");
    private static long flagChecked;
    private static boolean flagOn;

    private static boolean devHideOff() {
        if (HIDE_FLAG.isEmpty()) return false;
        long now = System.currentTimeMillis();
        if (now - flagChecked > 500) {
            flagChecked = now;
            flagOn = new java.io.File(HIDE_FLAG).exists();
        }
        return flagOn;
    }

    // blocks, to the middle of the body; provisional. Boats: hidden below HIDE_ON, shown again above HIDE_OFF. Riders: translucent below GHOST_ON.
    static final double HIDE_ON = dp("raceline.race.hideOn", 2.4), HIDE_OFF = dp("raceline.race.hideOff", 3.0);
    static final double GHOST_ON = dp("raceline.race.ghostOn", 3.6), GHOST_OFF = dp("raceline.race.ghostOff", 4.2);
    static final double HIDE_LEGACY = 2.6;

    private static double dp(String k, double d) { return Double.parseDouble(System.getProperty(k, String.valueOf(d))); }

    static void setHud(RacePayloads.Hud h) {
        hud = h;
        hudNano = System.nanoTime();
        if (h.phase() == RacePayloads.PHASE_NONE) {
            otherRacers = new int[0];
            HIDDEN.clear();
            GHOST.clear();
            AWAY.clear();
            result = null;
            info = null;
        }
    }

    /** Is the vehicle to be held still (before GO)? Times out so a dead server cannot freeze the player for good. */
    /** When the server last put us on the grid (PlaceS2C); the HUD that follows is the first of the round. */
    static volatile long placeNano;

    static boolean frozen() {
        RacePayloads.Hud h = hud;
        // Just put on the grid and no HUD from this round yet: hold still too (the first HUD takes a moment; a walker driven in that gap left the grid
        // and the race was voided as a false start).
        long placed = placeNano;
        if (placed != 0 && hudNano < placed && System.nanoTime() - placed < 3_000_000_000L) return true;
        return h != null && h.frozen() && System.nanoTime() - hudNano < 1_000_000_000L;
    }

    public static boolean inRace() {
        RacePayloads.Hud h = hud;
        return h != null && h.phase() != RacePayloads.PHASE_NONE;
    }

    /** Race time in ms now, extrapolated from the last packet while racing; -1 if there is none. */
    static double raceMsNow() {
        RacePayloads.Hud h = hud;
        if (h == null || h.raceMs() < 0) return -1;
        if (h.phase() != RacePayloads.PHASE_RUNNING || h.finished()) return h.raceMs();
        return h.raceMs() + (System.nanoTime() - hudNano) / 1.0e6;
    }
}
