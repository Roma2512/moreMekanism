package ru.vanilaworld.moremekanism.registration;

import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.material.MapColor;
import net.neoforged.neoforge.registries.DeferredBlock;
import net.neoforged.neoforge.registries.DeferredRegister;
import ru.vanilaworld.moremekanism.Moremekanism;
import ru.vanilaworld.moremekanism.blocks.NuclearBomb;

public class Blocks {
    public static final DeferredRegister.Blocks BLOCKS = DeferredRegister.createBlocks(Moremekanism.MODID);

    public static final DeferredBlock<Block> NUCLEAR_BOMB = BLOCKS.registerBlock("nuclear_bomb",
            NuclearBomb::new,
            BlockBehaviour.Properties.of()  // Исправлено: BlockBehaviour.Properties вместо Item.Properties
                    .mapColor(MapColor.COLOR_RED)
                    .strength(5.0f, 1200.0f)
                    .requiresCorrectToolForDrops()
    );
}