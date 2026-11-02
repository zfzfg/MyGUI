package io.zfzfg.mygui.client.net;

import io.zfzfg.mygui.common.protocol.Protocol;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

/**
 * Rohe Bytes auf {@code mygui:main}, ohne Längenpräfix – genau so, wie Paper Plugin-Messages liefert.
 */
public record MainPayload(byte[] data) implements CustomPacketPayload {
    public static final Type<MainPayload> TYPE = new Type<>(Identifier.fromNamespaceAndPath(Protocol.NAMESPACE, "main"));
    public static final StreamCodec<FriendlyByteBuf, MainPayload> CODEC = StreamCodec.of(
            (buf, payload) -> buf.writeBytes(payload.data),
            buf -> {
                byte[] data = new byte[buf.readableBytes()];
                buf.readBytes(data);
                return new MainPayload(data);
            });

    @Override
    public Type<MainPayload> type() {
        return TYPE;
    }
}
