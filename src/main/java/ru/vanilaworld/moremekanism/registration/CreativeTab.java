package ru.vanilaworld.moremekanism.registration;

import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;
import ru.vanilaworld.moremekanism.Moremekanism;

public class CreativeTab {
    public static final DeferredRegister<CreativeModeTab> CREATIVE_MODE_TABS =
            DeferredRegister.create(Registries.CREATIVE_MODE_TAB, Moremekanism.MODID);

    public static final DeferredHolder<CreativeModeTab, CreativeModeTab> MORE_MEKANISM_TAB =
            CREATIVE_MODE_TABS.register("moremekanism_tab", () -> CreativeModeTab.builder()
                    .title(Component.translatable("itemGroup.moremekanism"))
                    .icon(() -> new ItemStack(Items.ENERGY_SHIELD_CASE.get()))
                    .displayItems((parameters, output) -> {
                        // Добавляем блоки
                        output.accept(Blocks.NUCLEAR_BOMB.get());

                        // Добавляем предметы
                        output.accept(Items.ENERGY_SHIELD_CASE.get());
                        output.accept(Items.ENERGY_SHIELD.get());
                        output.accept(Items.ENERGY_SHIELD_ADVANCED.get());
                        output.accept(Items.ENERGY_SHIELD_ELITE.get());
                        output.accept(Items.ENERGY_SHIELD_ULTIMATE.get());
                        output.accept(Items.MAGNETIC_FIELD_GENERATOR.get());
                        output.accept(Items.ENERGY_GLOVE.get());
                        output.accept(Items.ANTIGRAVITY_JETPACK.get());
                    })
                    .build()
            );
}