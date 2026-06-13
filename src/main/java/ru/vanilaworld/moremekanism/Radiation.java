package ru.vanilaworld.moremekanism;

import mekanism.api.radiation.IRadiationManager;
import mekanism.api.radiation.IRadiationSource;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.chunk.LevelChunk;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent;
import net.neoforged.neoforge.event.entity.living.MobSpawnEvent;
import net.neoforged.neoforge.event.level.ChunkEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.server.ServerLifecycleHooks;

import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.concurrent.ConcurrentHashMap;

@EventBusSubscriber(modid = Moremekanism.MODID)
public class Radiation {
    private static final Map<ServerLevel, Map<ChunkPos, LevelChunk>> loadedChunks = new ConcurrentHashMap<>();
    private static final Map<String, String> replaceBlocks = new ConcurrentHashMap<>();

    static {
        replaceBlocks.put("spore:infested_laboratory_block", "spore:lab_block");
        replaceBlocks.put("spore:infested_laboratory_block1", "spore:lab_block1");
        replaceBlocks.put("spore:infested_laboratory_block2", "spore:lab_block2");
        replaceBlocks.put("spore:infested_laboratory_block3", "spore:lab_block3");
        replaceBlocks.put("spore:frozen_remains", "minecraft:air");
        replaceBlocks.put("spore:wall_remains", "minecraft:air");
        replaceBlocks.put("spore:remains", "minecraft:air");
        replaceBlocks.put("spore:infested_deepslate", "minecraft:deepslate");
        replaceBlocks.put("spore:infested_dirt", "minecraft:dirt");
        replaceBlocks.put("spore:infested_end_stone", "minecraft:end_stone");
        replaceBlocks.put("spore:infested_gravel", "minecraft:gravel");
        replaceBlocks.put("spore:infested_netherrack", "minecraft:netherrack");
        replaceBlocks.put("spore:infested_sand", "minecraft:sand");
        replaceBlocks.put("spore:infested_stone", "minecraft:stone");
        replaceBlocks.put("spore:infested_soul_sand", "minecraft:soul_sand");
        replaceBlocks.put("spore:infested_red_sand", "minecraft:red_sand");
        replaceBlocks.put("spore:infested_clay", "minecraft:red_clay");
        replaceBlocks.put("spore:infested_cobblestone", "minecraft:cobblestone");
        replaceBlocks.put("spore:infested_cobbled_deepslate", "minecraft:cobbled_deepslate");
        replaceBlocks.put("spore:infested_stone_bricks", "minecraft:stone_bricks");
        replaceBlocks.put("spore:infested_bricks", "minecraft:bricks");
        replaceBlocks.put("minecraft:mycelium", "minecraft:dirt");
        replaceBlocks.put("spore:blomfung", "minecraft:air");
        replaceBlocks.put("spore:bloomfung2", "minecraft:air");
        replaceBlocks.put("spore:exploding_lump", "minecraft:air");
        replaceBlocks.put("spore:bile_lump", "minecraft:air");
        replaceBlocks.put("spore:fang_lump", "minecraft:air");
        replaceBlocks.put("spore:biomass_lump", "minecraft:air");
        replaceBlocks.put("spore:growths_big", "minecraft:air");
        replaceBlocks.put("spore:growth_mycelium", "minecraft:air");
        replaceBlocks.put("spore:fungal_stem", "minecraft:air");
        replaceBlocks.put("spore:biomass_bulb", "minecraft:air");
        replaceBlocks.put("spore:fungal_stem_sapling", "minecraft:air");
        replaceBlocks.put("spore:fungal_clamp", "minecraft:air");
        replaceBlocks.put("spore:fungal_roots", "minecraft:air");
        replaceBlocks.put("spore:growths_small", "minecraft:air");
        replaceBlocks.put("spore:biomass_block", "minecraft:air");
        replaceBlocks.put("spore:rooted_biomass", "minecraft:air");
        replaceBlocks.put("spore:rooted_mycelium", "minecraft:air");
        replaceBlocks.put("spore:wall_growths", "minecraft:air");
    }

    @SubscribeEvent
    public static void onChunkLoad(ChunkEvent.Load event) {
        if (event.getLevel() instanceof ServerLevel serverLevel && event.getChunk() instanceof LevelChunk chunk) {
            loadedChunks.computeIfAbsent(serverLevel, k -> new ConcurrentHashMap<>()).put(chunk.getPos(), chunk);
        }
    }

    @SubscribeEvent
    public static void onChunkUnload(ChunkEvent.Unload event) {
        if (event.getLevel() instanceof ServerLevel serverLevel && event.getChunk() instanceof LevelChunk chunk) {
            Map<ChunkPos, LevelChunk> dimensionChunks = loadedChunks.get(serverLevel);
            if (dimensionChunks != null) {
                dimensionChunks.remove(chunk.getPos());
            }
        }
    }

    @SubscribeEvent
    public static void onServerTick(ServerTickEvent.Post event) {
        getAllRadiationSources();
    }

    private static void getAllRadiationSources() {
        var server = ServerLifecycleHooks.getCurrentServer();
        if (server == null) return;

        for (Map.Entry<ServerLevel, Map<ChunkPos, LevelChunk>> dimensionEntry : loadedChunks.entrySet()) {
            ServerLevel level = dimensionEntry.getKey();
            Map<ChunkPos, LevelChunk> chunks = dimensionEntry.getValue();

            for (ChunkPos chunkPos : chunks.keySet()) {
                List<IRadiationSource> sources = IRadiationManager.INSTANCE.getRadiationSources(level, chunkPos.x, chunkPos.z);

                if (!sources.isEmpty()) {
                    for (IRadiationSource source : sources) {
                        BlockPos sourcePos = source.getPosition();
                        double magnitude = source.getMagnitude();
                        //System.out.println(Math.round(magnitude*0.01));
                        for (int i = 0; i < Math.round(magnitude*0.03); i++){
                            clearRandomBlock(sourcePos, level);
                        }
                    }
                }
            }
        }
    }
    private static void clearRandomBlock(BlockPos sourcePos, ServerLevel level){
        Random random = new Random();

        int randomX = sourcePos.getX() + (random.nextInt(61) - 30);
        int randomZ = sourcePos.getZ() + (random.nextInt(61) - 30);
        int randomY = sourcePos.getY() + (random.nextInt(61) - 30);
        randomY = Math.max(-64, Math.min(320, randomY));

        BlockPos randomPos = new BlockPos(randomX, randomY, randomZ);

        // Получаем блок на этих координатах
        var blockState = level.getBlockState(randomPos);
        var block = blockState.getBlock();
        String blockId = net.minecraft.core.registries.BuiltInRegistries.BLOCK.getKey(block).toString();
        String newBlockId = replaceBlocks.get(blockId);

        if (newBlockId != null) {
            Block newBlock = BuiltInRegistries.BLOCK.get(net.minecraft.resources.ResourceLocation.parse(newBlockId));
            level.setBlock(randomPos, newBlock.defaultBlockState(), 3);
        }
    }

    @SubscribeEvent
    public static void onEntityJoinWorld(EntityJoinLevelEvent event) {
        if (event.getEntity() instanceof net.minecraft.world.entity.player.Player player) return;

        if (0.1 < IRadiationManager.INSTANCE.getRadiationLevel(event.getLevel(), event.getEntity().blockPosition()))
            event.setCanceled(true);
    }
}