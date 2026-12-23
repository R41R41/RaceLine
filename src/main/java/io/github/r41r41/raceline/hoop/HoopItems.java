package io.github.r41r41.raceline.hoop;

//? if >=26.1 {
import net.fabricmc.fabric.api.creativetab.v1.CreativeModeTabEvents;
//?} else {
/*import net.fabricmc.fabric.api.itemgroup.v1.ItemGroupEvents;
*///?}
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.item.CreativeModeTabs;
import net.minecraft.world.item.Item;

/** The hoop wand: while it is held, hoops can be placed and moved (what it does is on the client, {@code client.hoop.HoopEditor}). */
public final class HoopItems {
    private HoopItems() {}

    public static Item WAND;

    static void register() {
        Identifier id = Identifier.fromNamespaceAndPath("raceline", "hoop_wand");
        ResourceKey<Item> key = ResourceKey.create(Registries.ITEM, id);
        WAND = Registry.register(BuiltInRegistries.ITEM, id, new Item(new Item.Properties().setId(key).stacksTo(1)));
        //? if >=26.1 {
        CreativeModeTabEvents.modifyOutputEvent(CreativeModeTabs.TOOLS_AND_UTILITIES).register(out -> out.accept(WAND));
        //?} else {
        /*ItemGroupEvents.modifyEntriesEvent(CreativeModeTabs.TOOLS_AND_UTILITIES).register(entries -> entries.accept(WAND));
        *///?}
    }
}
