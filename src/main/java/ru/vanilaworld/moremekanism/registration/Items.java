package ru.vanilaworld.moremekanism.registration;

import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.food.FoodProperties;
import net.neoforged.neoforge.registries.DeferredItem;
import net.neoforged.neoforge.registries.DeferredRegister;
import ru.vanilaworld.moremekanism.Moremekanism;

public class Items {
    public static final DeferredRegister.Items ITEMS = DeferredRegister.createItems(Moremekanism.MODID);

    // Предметы
    public static final DeferredItem<Item> EXAMPLE_ITEM = ITEMS.registerSimpleItem("example_item",
            new Item.Properties().food(new FoodProperties.Builder().alwaysEdible().nutrition(1).saturationModifier(2f).build())
    );

    // Блок-предметы для блоков
    public static final DeferredItem<BlockItem> EXAMPLE_BLOCK_ITEM = ITEMS.registerSimpleBlockItem("example_block", Blocks.EXAMPLE_BLOCK);
    public static final DeferredItem<BlockItem> NUCLEAR_BOMB_ITEM = ITEMS.registerSimpleBlockItem("nuclear_bomb", Blocks.NUCLEAR_BOMB);

    // Простой предмет
    public static final DeferredItem<Item> SIMPLE_ITEM = ITEMS.registerSimpleItem("simple_item",
            new Item.Properties()
    );
}