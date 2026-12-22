package io.github.r41r41.raceline.world;

import io.github.r41r41.raceline.core.track.Track;

import java.util.Collection;
import java.util.List;

/**
 * Read-only view of the tracks that exist in each dimension.
 * The server side and the client side each register one implementation in {@link TrackLookups}.
 * Dimension ids are the vanilla resource-location strings, e.g. "minecraft:overworld".
 */
public interface TrackLookup {
    Collection<Track> tracks(String dimension);

    Track get(String dimension, String trackId);

    TrackLookup EMPTY = new TrackLookup() {
        @Override public Collection<Track> tracks(String dimension) { return List.of(); }
        @Override public Track get(String dimension, String trackId) { return null; }
    };
}
