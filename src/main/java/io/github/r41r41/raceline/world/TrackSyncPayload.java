package io.github.r41r41.raceline.world;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

/**
 * サーバー → 手元へ、道を送る包み。1 本の道を JSON（gzip）にして、{@link TrackSync#PART_BYTES} ごとに分けて送る。
 *
 * <ul>
 *   <li>{@link #OP_RESET}: dimension の道を全部捨てる（入った時・移った時の先頭）。data は空。</li>
 *   <li>{@link #OP_TRACK}: 道 1 本（trackId）。part 番目 / parts 個。最初の部分で作りかけを捨てて始め、最後の部分で確定する。</li>
 *   <li>{@link #OP_REMOVE}: 道 1 本を消す。</li>
 * </ul>
 */
public record TrackSyncPayload(String dimension, int op, String trackId, int part, int parts, byte[] data)
        implements CustomPacketPayload {
    public static final int OP_RESET = 0, OP_TRACK = 1, OP_REMOVE = 2;

    public static final Type<TrackSyncPayload> TYPE = new Type<>(Identifier.fromNamespaceAndPath("raceline", "track_sync"));

    public static final StreamCodec<FriendlyByteBuf, TrackSyncPayload> CODEC = StreamCodec.of(
            (buf, p) -> {
                buf.writeUtf(p.dimension, 128);
                buf.writeByte(p.op);
                buf.writeUtf(p.trackId, 64);
                buf.writeVarInt(p.part);
                buf.writeVarInt(p.parts);
                buf.writeByteArray(p.data);
            },
            buf -> {
                String dim = buf.readUtf(128);
                int op = buf.readUnsignedByte();
                String id = buf.readUtf(64);
                int part = buf.readVarInt();
                int parts = buf.readVarInt();
                byte[] data = buf.readByteArray(1 << 17);
                return new TrackSyncPayload(dim, op, id, part, parts, data);
            });

    @Override
    public Type<? extends CustomPacketPayload> type() { return TYPE; }
}
