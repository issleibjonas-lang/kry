package dev.kryptonpowers;

import net.minecraft.world.item.Item;
import net.neoforged.neoforge.registries.DeferredItem;
import net.neoforged.neoforge.registries.DeferredRegister;

public final class ModItems {
    public static final DeferredRegister.Items ITEMS = DeferredRegister.createItems(KryptonPowers.MODID);

    public static final DeferredItem<SyringeItem> DNA_SYRINGE = ITEMS.register("dna_syringe",
            () -> new SyringeItem(new Item.Properties().stacksTo(16)));

    private ModItems() {}
}
