package dev.kryptonpowers;

import dev.kryptonpowers.server.Powers;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.network.registration.PayloadRegistrar;

public final class ModNetwork {
    private ModNetwork() {}

    public static void register(RegisterPayloadHandlersEvent event) {
        PayloadRegistrar registrar = event.registrar("1");
        registrar.playToServer(AbilityPayload.TYPE, AbilityPayload.CODEC, (payload, ctx) -> {
            if (!(ctx.player() instanceof ServerPlayer player)) return;
            Ability ability = Ability.byId(payload.ability());
            if (ability == null) return;
            Powers.handle(player, ability, payload.pressed());
        });
    }
}
