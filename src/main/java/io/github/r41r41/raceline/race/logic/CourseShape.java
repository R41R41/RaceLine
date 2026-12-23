package io.github.r41r41.raceline.race.logic;

import io.github.r41r41.raceline.core.math.Vec3;
import io.github.r41r41.raceline.core.track.Chain;
import io.github.r41r41.raceline.core.track.Track;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.List;

/**
 * A short fingerprint of what a race is run on: records and ghosts only count for the shape they were made on.
 *
 * <p>In it: every road of the chain (dimension, where it is entered and left, open or closed, and of every node the position,
 * handles, up, width, surface and rails), whether the chain is a ring, and the free gates. Not in it: the names of the roads and
 * the ids of the portals. Numbers are rounded to 1/1000, so that moving something and moving it back gives the same shape.
 */
public final class CourseShape {
    private CourseShape() {}

    public static String of(Chain chain, List<GatePlan.Ring> rings) {
        StringBuilder b = new StringBuilder(chain.ring() ? "ring" : "line");
        for (Chain.Link l : chain.links()) {
            b.append("|road ").append(l.dimension());
            num(b, l.entryS(), l.exitS());
            b.append(l.track().closed() ? " closed" : " open");
            for (Track.Node n : l.track().nodes()) {
                b.append(';');
                vec(b, n.pos());
                vec(b, n.hIn());
                vec(b, n.hOut());
                vec(b, n.up());
                num(b, n.width());
                b.append(' ').append(n.surface().name()).append(' ').append(n.rails().name());
            }
        }
        for (GatePlan.Ring r : rings) {
            b.append("|gate");
            num(b, r.x(), r.y(), r.z(), r.radius(), r.nx(), r.ny(), r.nz(), r.lapPos());
        }
        try {
            byte[] h = MessageDigest.getInstance("SHA-256").digest(b.toString().getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(h, 0, 6);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private static void vec(StringBuilder b, Vec3 v) {
        if (v == null) b.append(" -");
        else num(b, v.x(), v.y(), v.z());
    }

    private static void num(StringBuilder b, double... values) {
        for (double v : values) b.append(' ').append(Math.round(v * 1000.0));
    }
}
