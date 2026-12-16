package dev.kryptonpowers.client;

import dev.kryptonpowers.Ability;
import dev.kryptonpowers.AbilityPayload;
import dev.kryptonpowers.KryptonPowers;
import dev.kryptonpowers.ModAttachments;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;

import java.util.EnumMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

@EventBusSubscriber(modid = KryptonPowers.MODID, value = Dist.CLIENT)
public final class ClientGameEvents {
    private ClientGameEvents() {}

    private static final Map<Ability, Boolean> PREV = new EnumMap<>(Ability.class);
    private static final Set<Integer> GLOWED = new HashSet<>();
    private static boolean xray = false;
    private static final double XRAY_RANGE = 48;

    @SubscribeEvent
    public static void onTick(ClientTickEvent.Post event) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.level == null) {
            PREV.clear();
            GLOWED.clear();
            xray = false;
            return;
        }
        boolean hasPowers = mc.player.getData(ModAttachments.KRYPTONIAN);

        // Send press / release transitions to the server.
        for (Map.Entry<Ability, net.minecraft.client.KeyMapping> en : KeyBindings.ABILITY_KEYS.entrySet()) {
            boolean down = mc.screen == null && en.getValue().isDown();
            boolean prev = PREV.getOrDefault(en.getKey(), false);
            if (down != prev) {
                PREV.put(en.getKey(), down);
                PacketDistributor.sendToServer(new AbilityPayload(en.getKey().ordinal(), down));
            }
        }

        // X-ray vision: outline living entities through walls (client-side only).
        while (KeyBindings.XRAY.consumeClick()) {
            if (hasPowers) {
                xray = !xray;
                mc.player.displayClientMessage(Component.translatable(xray ? "msg.kryptonpowers.xray_on" : "msg.kryptonpowers.xray_off"), true);
            }
        }
        Set<Integer> now = new HashSet<>();
        if (xray && hasPowers) {
            double r2 = XRAY_RANGE * XRAY_RANGE;
            for (Entity e : mc.level.entitiesForRendering()) {
                if (e == mc.player || !(e instanceof LivingEntity)) continue;
                if (e.distanceToSqr(mc.player) > r2) continue;
                e.setSharedFlag(6, true);
                now.add(e.getId());
            }
        }
        for (Integer id : GLOWED) {
            if (!now.contains(id)) {
                Entity e = mc.level.getEntity(id);
                if (e != null) e.setSharedFlag(6, false);
            }
        }
        GLOWED.clear();
        GLOWED.addAll(now);
    }
}
