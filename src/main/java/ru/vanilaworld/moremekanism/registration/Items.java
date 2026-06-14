package ru.vanilaworld.moremekanism.registration;

import mekanism.api.functions.ConstantPredicates;
import mekanism.common.attachments.containers.ContainerType;
import mekanism.common.attachments.containers.energy.EnergyContainersBuilder;
import mekanism.common.config.MekanismConfig;
import mekanism.common.registration.impl.ItemDeferredRegister;
import mekanism.common.registration.impl.ItemRegistryObject;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.food.FoodProperties;
import net.minecraft.world.item.Rarity;
import net.neoforged.neoforge.registries.DeferredItem;
import net.neoforged.neoforge.registries.DeferredRegister;
import ru.vanilaworld.moremekanism.Moremekanism;
import ru.vanilaworld.moremekanism.items.EnergyShield;
import ru.vanilaworld.moremekanism.items.EnergyShieldAdvanced;
import ru.vanilaworld.moremekanism.items.EnergyShieldElite;
import ru.vanilaworld.moremekanism.items.EnergyShieldUltimate;

public class Items {
    public static final DeferredRegister.Items ITEMS = DeferredRegister.createItems(Moremekanism.MODID);
    public static final ItemDeferredRegister ITEMS_MM = new ItemDeferredRegister(Moremekanism.MODID);

    // Предметы
    public static final DeferredItem<Item> EXAMPLE_ITEM = ITEMS.registerSimpleItem("example_item",
            new Item.Properties().food(new FoodProperties.Builder().alwaysEdible().nutrition(1).saturationModifier(2f).build())
    );

    public static final DeferredItem<BlockItem> NUCLEAR_BOMB_ITEM = ITEMS.registerSimpleBlockItem("nuclear_bomb", Blocks.NUCLEAR_BOMB);

    public static final ItemRegistryObject<EnergyShield> ENERGY_SHIELD = ITEMS_MM.register("energy_shield", () -> new EnergyShield(new Item.Properties().rarity(Rarity.UNCOMMON)))
            .addAttachedContainerCapabilities(ContainerType.ENERGY, () -> EnergyContainersBuilder.builder()
                    .addBasic(ConstantPredicates.alwaysFalse(), ConstantPredicates.alwaysTrue(), () -> 25000L, () -> 25000000L)
                    .build(), MekanismConfig.gear
            );

    public static final ItemRegistryObject<EnergyShieldAdvanced> ENERGY_SHIELD_ADVANCED = ITEMS_MM.register("energy_shield_advanced", () -> new EnergyShieldAdvanced(new Item.Properties()))
            .addAttachedContainerCapabilities(ContainerType.ENERGY, () -> EnergyContainersBuilder.builder()
                    .addBasic(ConstantPredicates.alwaysFalse(), ConstantPredicates.alwaysTrue(), () -> 50000L, () -> 25000000L)
                    .build(), MekanismConfig.gear
            );
    public static final ItemRegistryObject<EnergyShieldElite> ENERGY_SHIELD_ELITE = ITEMS_MM.register("energy_shield_elite", () -> new EnergyShieldElite(new Item.Properties()))
            .addAttachedContainerCapabilities(ContainerType.ENERGY, () -> EnergyContainersBuilder.builder()
                    .addBasic(ConstantPredicates.alwaysFalse(), ConstantPredicates.alwaysTrue(), () -> 50000L, () -> 75000000L)
                    .build(), MekanismConfig.gear
            );
    public static final ItemRegistryObject<EnergyShieldUltimate> ENERGY_SHIELD_ULTIMATE = ITEMS_MM.register("energy_shield_ultimate", () -> new EnergyShieldUltimate(new Item.Properties()))
            .addAttachedContainerCapabilities(ContainerType.ENERGY, () -> EnergyContainersBuilder.builder()
                    .addBasic(ConstantPredicates.alwaysFalse(), ConstantPredicates.alwaysTrue(), () -> 100000L, () -> 250000000L)
                    .build(), MekanismConfig.gear
            );
}