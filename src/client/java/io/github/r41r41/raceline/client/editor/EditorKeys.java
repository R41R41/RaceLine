package io.github.r41r41.raceline.client.editor;

import com.mojang.blaze3d.platform.InputConstants;
//? if >=26.1 {
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
//?} else {
/*import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
*///?}
import net.minecraft.client.KeyMapping;
import net.minecraft.resources.Identifier;

import java.util.ArrayList;
import java.util.List;

/**
 * エディタのキー（設定の「操作」で変えられる）。既定はバニラの操作とぶつからない文字キー
 * （R J K B M N O H V G は、バニラでは何にも使われていない）。杖を持っている間だけ働く。
 */
final class EditorKeys {
    private EditorKeys() {}

    static final KeyMapping.Category CATEGORY = KeyMapping.Category.register(Identifier.fromNamespaceAndPath("raceline", "editor"));
    private static final List<KeyMapping> ALL = new ArrayList<>();

    static final KeyMapping PALETTE = make("palette", InputConstants.KEY_R);
    static final KeyMapping GRAB = make("grab", InputConstants.KEY_G);
    static final KeyMapping INSERT = make("insert", InputConstants.KEY_V);
    static final KeyMapping DELETE = make("delete", InputConstants.KEY_DELETE);
    static final KeyMapping BANK_LEFT = make("bank_left", InputConstants.KEY_J);
    static final KeyMapping BANK_RIGHT = make("bank_right", InputConstants.KEY_K);
    static final KeyMapping TRIAL = make("trial", InputConstants.KEY_B);
    static final KeyMapping RECORD = make("record", InputConstants.KEY_M);
    static final KeyMapping CLOSE = make("close", InputConstants.KEY_O);
    static final KeyMapping NEW = make("new", InputConstants.KEY_N);
    static final KeyMapping SAVE = make("save", InputConstants.KEY_H);
    /** 道の終わりを近くのポータルへつなぐ。 */
    static final KeyMapping PORTAL = make("portal", InputConstants.KEY_U);
    /** 部品を直接選んで置き始める（パレットを開かずに）。バニラでは使われていない記号キー。 */
    static final KeyMapping PART_NEXT = make("part_next", InputConstants.KEY_PERIOD);
    static final KeyMapping PART_PREV = make("part_prev", InputConstants.KEY_COMMA);
    /** 案内の詳しい版を開く・閉じる。 */
    static final KeyMapping HELP = make("help", InputConstants.KEY_F6);
    /** Ctrl を押しながらで元に戻す・やり直す。 */
    static final KeyMapping UNDO = make("undo", InputConstants.KEY_Z);
    static final KeyMapping REDO = make("redo", InputConstants.KEY_Y);

    private static KeyMapping make(String name, int key) {
        KeyMapping km = new KeyMapping("key.raceline.editor." + name, key, CATEGORY);
        //? if >=26.1 {
        KeyMappingHelper.registerKeyMapping(km);
        //?} else {
        /*KeyBindingHelper.registerKeyBinding(km);
        *///?}
        ALL.add(km);
        return km;
    }

    static void init() {} // クラスを読み込んで登録させる

    /** 押された分を捨てる（杖を持っていない間に溜まった操作を、持った時に実行しないため）。 */
    static void drain() {
        for (KeyMapping k : ALL) while (k.consumeClick()) { /* 捨てる */ }
    }

    static String name(KeyMapping k) { return k.getTranslatedKeyMessage().getString(); }
}
