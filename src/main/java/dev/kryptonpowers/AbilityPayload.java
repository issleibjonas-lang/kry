package dev.kryptonpowers;

import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/** Client -> server: an ability key was pressed (true) or released (false). */
public record AbilityPayload(int ability, boolean pressed) implements CustomPacketPayload {
    public static final Type<AbilityPayload> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath(KryptonPowers.MODID, "ability"));

    public static final StreamCodec<ByteBuf, AbilityPayload> CODEC = StreamCodec.composite(
            ByteBufCodecs.VAR_INT, AbilityPayload::ability,
            ByteBufCodecs.BOOL, AbilityPayload::pressed,
            AbilityPayload::new);

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
