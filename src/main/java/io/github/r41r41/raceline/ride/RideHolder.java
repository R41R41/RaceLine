package io.github.r41r41.raceline.ride;

/** Duck interface mixed into {@code Entity}: holds the entity's on-track ride session (null when it never rode). */
public interface RideHolder {
    RideSession raceline$getRide();

    void raceline$setRide(RideSession session);
}
