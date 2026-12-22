package io.github.r41r41.raceline.ride;

import io.github.r41r41.raceline.core.motion.VehicleProfile;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.animal.pig.Pig;
import net.minecraft.world.entity.monster.Strider;
import net.minecraft.world.entity.animal.equine.AbstractHorse;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.vehicle.boat.AbstractBoat;

/** Which entities ride the road, and with which handling table. */
public final class RideProfiles {
    private RideProfiles() {}

    public static final VehicleProfile[] BY_ID = {VehicleProfile.ICE_BOAT, VehicleProfile.HORSE, VehicleProfile.WALKING};

    public static int idOf(VehicleProfile p) {
        for (int i = 0; i < BY_ID.length; i++) if (BY_ID[i] == p || BY_ID[i].name().equals(p.name())) return i;
        return 0;
    }

    public static VehicleProfile byId(int id) {
        return id >= 0 && id < BY_ID.length ? BY_ID[id] : VehicleProfile.ICE_BOAT;
    }

    /** Handling table for an entity that the road can carry, or null. */
    public static VehicleProfile forEntity(Entity e) {
        if (e instanceof Player) return VehicleProfile.WALKING;
        if (e instanceof AbstractBoat) return VehicleProfile.ICE_BOAT;
        if (e instanceof AbstractHorse || e instanceof Pig || e instanceof Strider) return VehicleProfile.HORSE;
        return null;
    }

    /** Non-player entities that the server may drive when no player controls them. */
    public static boolean serverDrivable(Entity e) {
        return !(e instanceof Player) && forEntity(e) != null && !(e.getControllingPassenger() instanceof Player);
    }
}
