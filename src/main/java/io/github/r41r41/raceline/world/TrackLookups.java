package io.github.r41r41.raceline.world;

/** Where the world layer registers the server and client track views; everything else reads from here. */
public final class TrackLookups {
    private static volatile TrackLookup server = TrackLookup.EMPTY;
    private static volatile TrackLookup client = TrackLookup.EMPTY;

    private TrackLookups() {}

    public static TrackLookup server() { return server; }
    public static TrackLookup client() { return client; }
    public static TrackLookup side(boolean clientSide) { return clientSide ? client : server; }

    public static void setServer(TrackLookup lookup) { server = lookup == null ? TrackLookup.EMPTY : lookup; }
    public static void setClient(TrackLookup lookup) { client = lookup == null ? TrackLookup.EMPTY : lookup; }
}
