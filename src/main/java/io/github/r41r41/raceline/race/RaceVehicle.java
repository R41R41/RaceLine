package io.github.r41r41.raceline.race;

import io.github.r41r41.raceline.core.motion.VehicleProfile;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityType;
//? if >=26.1 {
import net.minecraft.world.entity.EntityTypes;
//?}
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.animal.equine.AbstractHorse;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

import java.util.Locale;

/** What the players race with. The room's owner picks it; the layer spawns and mounts it at the start. */
public enum RaceVehicle {
    BOAT, HORSE, WALK, FREE;

    /** Does the race give everybody one of these (and take it back in the end)? */
    public boolean handedOut() { return this == BOAT || this == HORSE; }

    public VehicleProfile profile() {
        return switch (this) {
            case HORSE -> VehicleProfile.HORSE;
            case WALK -> VehicleProfile.WALKING;
            default -> VehicleProfile.ICE_BOAT;
        };
    }

    public String key() { return name().toLowerCase(Locale.ROOT); }

    public static RaceVehicle parse(String s) {
        for (RaceVehicle v : values()) if (v.key().equals(s.toLowerCase(Locale.ROOT))) return v;
        return null;
    }

    /** Spawns the vehicle (a boat or a saddled tame horse) at the position, or null for walking / free. */
    public Entity spawn(ServerLevel level, double x, double y, double z, float yaw) {
        EntityType<?> type = switch (this) {
            case BOAT -> oakBoat();
            case HORSE -> horse();
            default -> null;
        };
        if (type == null) return null;
        Entity e = type.create(level, EntitySpawnReason.COMMAND);
        if (e == null) return null;
        e.snapTo(x, y, z, yaw, 0);
        if (e instanceof AbstractHorse h) {
            h.setTamed(true);
            h.setItemSlot(EquipmentSlot.SADDLE, new ItemStack(Items.SADDLE));
            h.setPersistenceRequired();
        }
        level.addFreshEntity(e);
        return e;
    }

    /** An empty boat for a bot, with its name above it. */
    public static Entity spawnBotBoat(ServerLevel level, double x, double y, double z, float yaw, String name) {
        Entity e = oakBoat().create(level, EntitySpawnReason.COMMAND);
        if (e == null) return null;
        e.snapTo(x, y, z, yaw, 0);
        e.setCustomName(Component.literal(name));
        e.setCustomNameVisible(true);
        level.addFreshEntity(e);
        return e;
    }

    // The entity type constants moved to EntityTypes in 26.x.
    private static EntityType<?> oakBoat() {
        //? if >=26.1 {
        return EntityTypes.OAK_BOAT;
        //?} else {
        /*return EntityType.OAK_BOAT;
        *///?}
    }

    private static EntityType<?> horse() {
        //? if >=26.1 {
        return EntityTypes.HORSE;
        //?} else {
        /*return EntityType.HORSE;
        *///?}
    }
}
