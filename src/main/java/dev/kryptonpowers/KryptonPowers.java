package dev.kryptonpowers;

import net.minecraft.world.item.CreativeModeTabs;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.event.BuildCreativeModeTabContentsEvent;

@Mod(KryptonPowers.MODID)
public class KryptonPowers {
    public static final String MODID = "kryptonpowers";

    public KryptonPowers(IEventBus modBus) {
        ModAttachments.ATTACHMENTS.register(modBus);
        ModItems.ITEMS.register(modBus);
        modBus.addListener(ModNetwork::register);
        modBus.addListener(KryptonPowers::addCreative);
    }

    private static void addCreative(BuildCreativeModeTabContentsEvent event) {
        if (event.getTabKey() == CreativeModeTabs.TOOLS_AND_UTILITIES) {
            event.accept(ModItems.DNA_SYRINGE.get());
        }
    }
}
