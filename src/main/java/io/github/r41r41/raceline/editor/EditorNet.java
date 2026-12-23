package io.github.r41r41.raceline.editor;

import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

/**
 * エディタの通信（手元 → サーバー: 道を保存・消す・試走、サーバー → 手元: 結果の知らせ）。
 * 道は world 層の送信に倣い、JSON（gzip）を {@link #PART_BYTES} ごとに分けて送る（包みの上限より十分小さい）。
 */
public final class EditorNet {
    private EditorNet() {}

    /** 1 つの包みに入れる gzip のバイト数。 */
    public static final int PART_BYTES = 24 * 1024;
    /** 1 本の道の最大の部分数（24 KiB × 64 = 1.5 MiB）。 */
    public static final int MAX_PARTS = 64;

    private static Identifier pid(String path) { return Identifier.fromNamespaceAndPath("raceline", path); }

    /**
     * 道を保存する。oldId は手元が「サーバーにある自分の道」と確かめた名前（新しい道は空）。id と違えば名前の変更。
     * line は下書きごとの番号: 返事を待たずに続けて保存しても、サーバーがその下書きの道と分かる。
     */
    public record SaveC2S(String oldId, String id, long line, int part, int parts, byte[] data) implements CustomPacketPayload {
        public static final Type<SaveC2S> TYPE = new Type<>(pid("editor_save"));
        public static final StreamCodec<FriendlyByteBuf, SaveC2S> CODEC = StreamCodec.of(
                (buf, p) -> {
                    buf.writeUtf(p.oldId, 64);
                    buf.writeUtf(p.id, 64);
                    buf.writeLong(p.line);
                    buf.writeVarInt(p.part);
                    buf.writeVarInt(p.parts);
                    buf.writeByteArray(p.data);
                },
                buf -> new SaveC2S(buf.readUtf(64), buf.readUtf(64), buf.readLong(), buf.readVarInt(), buf.readVarInt(), buf.readByteArray(1 << 16)));

        @Override
        public Type<? extends CustomPacketPayload> type() { return TYPE; }
    }

    public record DeleteC2S(String id) implements CustomPacketPayload {
        public static final Type<DeleteC2S> TYPE = new Type<>(pid("editor_delete"));
        public static final StreamCodec<FriendlyByteBuf, DeleteC2S> CODEC = StreamCodec.of(
                (buf, p) -> buf.writeUtf(p.id, 64), buf -> new DeleteC2S(buf.readUtf(64)));

        @Override
        public Type<? extends CustomPacketPayload> type() { return TYPE; }
    }

    /** 試走。op 0 = 始める（道のスタートにボートを置いて乗せる）、1 = 終える（ボートを消して元の場所へ戻す）、2 = 道の終わりを近くのポータルへつなぐ。 */
    public record TrialC2S(int op, String id) implements CustomPacketPayload {
        public static final int START = 0, STOP = 1, PORTAL_CONNECT = 2;
        public static final Type<TrialC2S> TYPE = new Type<>(pid("editor_trial"));
        public static final StreamCodec<FriendlyByteBuf, TrialC2S> CODEC = StreamCodec.of(
                (buf, p) -> {
                    buf.writeByte(p.op);
                    buf.writeUtf(p.id, 64);
                },
                buf -> new TrialC2S(buf.readUnsignedByte(), buf.readUtf(64)));

        @Override
        public Type<? extends CustomPacketPayload> type() { return TYPE; }
    }

    /** サーバーからの結果。key は言語キー、arg は差し込む文字、kind は 0 = 知らせ、1 = 保存できた、2 = 断られた、3 = 試走が始まった、4 = 試走が終わった、5 = その名前の道が既にあって保存しなかった（arg = 名前）。 */
    public record AckS2C(int kind, String key, String arg) implements CustomPacketPayload {
        public static final int INFO = 0, SAVED = 1, DENIED = 2, TRIAL_ON = 3, TRIAL_OFF = 4, NAME_TAKEN = 5;
        public static final Type<AckS2C> TYPE = new Type<>(pid("editor_ack"));
        public static final StreamCodec<FriendlyByteBuf, AckS2C> CODEC = StreamCodec.of(
                (buf, p) -> {
                    buf.writeByte(p.kind);
                    buf.writeUtf(p.key, 128);
                    buf.writeUtf(p.arg, 128);
                },
                buf -> new AckS2C(buf.readUnsignedByte(), buf.readUtf(128), buf.readUtf(128)));

        @Override
        public Type<? extends CustomPacketPayload> type() { return TYPE; }
    }

    static void register() {
        //? if >=26.1 {
        PayloadTypeRegistry.serverboundPlay().register(SaveC2S.TYPE, SaveC2S.CODEC);
        PayloadTypeRegistry.serverboundPlay().register(DeleteC2S.TYPE, DeleteC2S.CODEC);
        PayloadTypeRegistry.serverboundPlay().register(TrialC2S.TYPE, TrialC2S.CODEC);
        PayloadTypeRegistry.clientboundPlay().register(AckS2C.TYPE, AckS2C.CODEC);
        //?} else {
        /*PayloadTypeRegistry.playC2S().register(SaveC2S.TYPE, SaveC2S.CODEC);
        PayloadTypeRegistry.playC2S().register(DeleteC2S.TYPE, DeleteC2S.CODEC);
        PayloadTypeRegistry.playC2S().register(TrialC2S.TYPE, TrialC2S.CODEC);
        PayloadTypeRegistry.playS2C().register(AckS2C.TYPE, AckS2C.CODEC);
        *///?}
    }
}
