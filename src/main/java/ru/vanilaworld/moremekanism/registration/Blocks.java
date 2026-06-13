package ru.vanilaworld.moremekanism.registration;

import net.minecraft.world.item.Item;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.material.MapColor;
import net.neoforged.neoforge.registries.DeferredBlock;
import net.neoforged.neoforge.registries.DeferredRegister;
import ru.vanilaworld.moremekanism.Moremekanism;
import ru.vanilaworld.moremekanism.blocks.NuclearBomb;

public class Blocks {
    public static final DeferredRegister.Blocks BLOCKS = DeferredRegister.createBlocks(Moremekanism.MODID);

    // Регистрация блоков
    public static final DeferredBlock<Block> EXAMPLE_BLOCK = BLOCKS.registerSimpleBlock("example_block",
            BlockBehaviour.Properties.of().mapColor(MapColor.STONE).strength(2.0f)
    );

    public static final DeferredBlock<Block> NUCLEAR_BOMB = BLOCKS.registerBlock("nuclear_bomb",
            NuclearBomb::new,
            BlockBehaviour.Properties.of()  // Исправлено: BlockBehaviour.Properties вместо Item.Properties
                    .mapColor(MapColor.COLOR_RED)
                    .strength(5.0f, 1200.0f)
                    .requiresCorrectToolForDrops()
    );
}