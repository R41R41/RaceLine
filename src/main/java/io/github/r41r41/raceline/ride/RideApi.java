package io.github.r41r41.raceline.ride;

import io.github.r41r41.raceline.core.motion.Input;
import io.github.r41r41.raceline.core.motion.MotionState;
import io.github.r41r41.raceline.core.track.Track;
import net.minecraft.world.entity.Entity;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Function;
import java.util.function.UnaryOperator;

/**
 * What the race layer uses to ask "who is where on which road". Server side (also usable on the client for what the
 * client knows).
 *
 * <ul>
 *   <li>{@link #info(Entity)}: where one entity is (road, s, u, laps, speed), or null if it is not on a road.</li>
 *   <li>{@link #addListener}: be told about start / progress / end of rides.</li>
 *   <li>{@link #gateCrossed}: did a ride pass a gate at distance {@code gateS} between two progress values.</li>
 * </ul>
 */
public final class RideApi {
    private RideApi() {}

    private static final List<RideListener> LISTENERS = new CopyOnWriteArrayList<>();

    // Hooks for the race layer (added for it; the ride layer itself leaves both at their neutral value).
    private static volatile Function<Entity, Input> serverInput = e -> Input.NONE;
    private static volatile UnaryOperator<Input> clientInputFilter = in -> in;

    /** Who steers an entity that no player controls (bots). Called on the server thread every tick; must not return null. */
    public static void setServerInput(Function<Entity, Input> f) { serverInput = f == null ? e -> Input.NONE : f; }

    public static Input serverInput(Entity e) {
        Input in = serverInput.apply(e);
        return in == null ? Input.NONE : in;
    }

    /** Client side: last word on the local player's input (the race layer holds the vehicle still before GO). */
    public static void setClientInputFilter(UnaryOperator<Input> f) { clientInputFilter = f == null ? in -> in : f; }

    public static Input filterClientInput(Input in) { return clientInputFilter.apply(in); }

    public record Info(Track track, double s, double u, double h, int laps, double progress, boolean onTrack, double speed, int portals) {}

    public static void addListener(RideListener l) { LISTENERS.add(l); }

    public static void removeListener(RideListener l) { LISTENERS.remove(l); }

    /** The entity's own ride, or that of the vehicle it sits in. Null if it is not carried by a road. */
    public static Info info(Entity e) {
        RideSession s = RideRuntime.carrier(e);
        if (s == null || s.state == null) return null;
        MotionState st = s.state;
        return new Info(st.track, st.s, st.u, st.h, st.laps, progress(st), st.onTrack, st.speed(), st.portals);
    }

    /** Unwrapped distance along the road (keeps counting across portal jumps to another road; see {@link MotionState#progressBase}). */
    public static double progress(MotionState st) {
        return st.progress();
    }

    /**
     * True if the progress went from {@code before} to {@code after} across a gate at arc length {@code gateS}.
     * On a closed road the gate repeats every lap; on an open road it is a single point. Going backwards does not count.
     */
    public static boolean gateCrossed(Track track, double before, double after, double gateS) {
        if (after <= before) return false;
        if (!track.closed()) return before < gateS && gateS <= after;
        double len = track.length();
        return Math.floor((before - gateS) / len) < Math.floor((after - gateS) / len);
    }

    // ---- called by the ride layer

    static void fireStart(Entity e, MotionState st) {
        if (e.level().isClientSide()) return;
        for (RideListener l : LISTENERS) l.onStart(e, st.track, st);
    }

    static void fireProgress(Entity e, MotionState st, double before) {
        if (e.level().isClientSide() || LISTENERS.isEmpty()) return;
        double after = progress(st);
        for (RideListener l : LISTENERS) l.onProgress(e, st.track, before, after, st);
    }

    static void fireEnd(Entity e, Track track, String reason) {
        if (e.level().isClientSide()) return;
        for (RideListener l : LISTENERS) l.onEnd(e, track, reason);
    }
}
