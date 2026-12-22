package io.github.r41r41.raceline.ride;

import io.github.r41r41.raceline.RaceLineMod;
import io.github.r41r41.raceline.core.math.Vec3;
import io.github.r41r41.raceline.core.track.Track;
import io.github.r41r41.raceline.world.TrackLookup;
import io.github.r41r41.raceline.world.TrackLookups;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;

/**
 * Development only: with {@code -Draceline.devTrack=true} the circuit from {@link DevTrackBuilder} is put straight into the
 * server and client {@link TrackLookups} (next to whatever the world layer registers), so rides can be tried without
 * the world layer. Optional {@code -Draceline.devTrackOrigin=x,y,z} (default 0,100,0) and {@code -Draceline.devTrackDim}
 * (default minecraft:overworld).
 */
public final class DevTrack {
    private DevTrack() {}

    public static final boolean ENABLED = Boolean.getBoolean("raceline.devTrack");

    private static Track track;
    private static String dimension = "minecraft:overworld";

    public static Track track() { return track; }

    public static Vec3 origin() {
        String s = System.getProperty("raceline.devTrackOrigin", "0,100,0");
        String[] p = s.split(",");
        return new Vec3(Double.parseDouble(p[0].trim()), Double.parseDouble(p[1].trim()), Double.parseDouble(p[2].trim()));
    }

    /** Idempotent; call again whenever the world layer may have replaced the lookups. */
    public static void install() {
        if (!ENABLED) return;
        if (track == null) {
            track = DevTrackBuilder.build(origin());
            dimension = System.getProperty("raceline.devTrackDim", "minecraft:overworld");
            RaceLineMod.LOGGER.info("[RIDE] dev track installed: id={} length={} origin={}", track.id(), String.format("%.1f", track.length()), origin());
        }
        TrackLookups.setServer(wrap(TrackLookups.server()));
        TrackLookups.setClient(wrap(TrackLookups.client()));
    }

    private static TrackLookup wrap(TrackLookup base) {
        if (base instanceof Composite c && c.dev == track) return base;
        if (base instanceof Composite c) base = c.base;
        return new Composite(base, track, dimension);
    }

    private record Composite(TrackLookup base, Track dev, String dim) implements TrackLookup {
        @Override
        public Collection<Track> tracks(String dimension) {
            Collection<Track> inner = base.tracks(dimension);
            if (!dim.equals(dimension)) return inner;
            List<Track> all = new ArrayList<>(inner);
            all.add(dev);
            return all;
        }

        @Override
        public Track get(String dimension, String trackId) {
            if (dim.equals(dimension) && dev.id().equals(trackId)) return dev;
            return base.get(dimension, trackId);
        }
    }
}
