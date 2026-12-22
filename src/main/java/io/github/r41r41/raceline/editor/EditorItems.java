package io.github.r41r41.raceline.editor;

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

/** コースの杖。持っている間だけ、手元にエディタの表示と操作が出る（操作そのものは手元側の EditorClient）。 */
public final class EditorItems {
    private EditorItems() {}

    public static Item WAND;

    static void register() {
        Identifier id = Identifier.fromNamespaceAndPath("raceline", "course_wand");
        ResourceKey<Item> key = ResourceKey.create(Registries.ITEM, id);
        WAND = Registry.register(BuiltInRegistries.ITEM, id, new Item(new Item.Properties().setId(key).stacksTo(1)));
        //? if >=26.1 {
        CreativeModeTabEvents.modifyOutputEvent(CreativeModeTabs.TOOLS_AND_UTILITIES).register(out -> out.accept(WAND));
        //?} else {
        /*ItemGroupEvents.modifyEntriesEvent(CreativeModeTabs.TOOLS_AND_UTILITIES).register(entries -> entries.accept(WAND));
        *///?}
    }
}
