package ru.vanilaworld.moremekanism.blocks;

import mekanism.api.radiation.IRadiationManager;
import net.minecraft.core.BlockPos;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.concurrent.CompletableFuture;

public class NuclearBomb extends Block {

    private static final int EXPLOSION_RADIUS = 150;
    private static final float EXPLOSION_STRENGTH = 5.0F;

    public NuclearBomb(Properties properties) {
        super(properties);
    }

    @Override
    protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos,
                                               Player player, BlockHitResult hitResult) {
        if (!level.isClientSide) {
            explode(level, pos);
        }
        return InteractionResult.SUCCESS;
    }

    public void explode(Level level, BlockPos pos) {
        if (level.isClientSide) return;

        // Взрыв
        level.explode(null, pos.getX(), pos.getY(), pos.getZ(),
                EXPLOSION_STRENGTH, Level.ExplosionInteraction.TNT);

        // Радиация в центре
        IRadiationManager.INSTANCE.radiate(level, pos, 9999.0);

        // Удаляем блок бомбы
        level.removeBlock(pos, false);

        // Разрушаем блоки от центра к краю
        destroyBlocksFromCenter(level, pos, EXPLOSION_RADIUS);
    }

    private void destroyBlocksFromCenter(Level level, BlockPos center, int radius) {
        List<BlockPos> fragileBlocks = new ArrayList<>();
        List<BlockDistance> blocksToDestroy = new ArrayList<>();

        for (int x = -radius; x <= radius; x++) {
            for (int y = -radius; y <= radius; y++) {
                for (int z = -radius; z <= radius; z++) {
                    double distance = Math.sqrt(x * x + y * y + z * z);
                    if (distance <= radius) {
                        BlockPos targetPos = center.offset(x, y, z);
                        BlockState state = level.getBlockState(targetPos);
                        Block block = state.getBlock();

                        // Сила взрыва на текущем расстоянии (уменьшается с расстоянием)
                        float explosionPowerAtDistance = (float) (EXPLOSION_STRENGTH * (0.2  - distance / radius));

                        // Получаем сопротивление блока взрыву
                        float blastResistance = block.getExplosionResistance()/10;

                        // Проверяем, является ли блок водой, лавой или листвой
                        boolean isLeaves = state.is(BlockTags.LEAVES);
                        boolean isSnow = block == Blocks.SNOW || block == Blocks.SNOW_BLOCK ||
                                block == Blocks.ICE || block == Blocks.BLUE_ICE ||
                                block == Blocks.FROSTED_ICE || block == Blocks.PACKED_ICE;

                        // Проверка на траву (все виды)
                        boolean isGrass = block == Blocks.SHORT_GRASS || block == Blocks.TALL_GRASS ||
                                block == Blocks.FERN || block == Blocks.LARGE_FERN ||
                                block == Blocks.SEAGRASS || block == Blocks.TALL_SEAGRASS;

                        if (block == Blocks.GRASS_BLOCK || block == Blocks.MYCELIUM)
                            blocksToDestroy.add(new BlockDistance(targetPos, distance, explosionPowerAtDistance, true));

                        if (isLeaves || isSnow || isGrass) {
                            fragileBlocks.add(targetPos);
                        } else if (!state.isAir() && state.getDestroySpeed(level, targetPos) >= 0) {
                            if (explosionPowerAtDistance > blastResistance)
                                blocksToDestroy.add(new BlockDistance(targetPos, distance, explosionPowerAtDistance, false));
                        }
                    }
                }
            }
        }

        // Сортируем обычные блоки по расстоянию (от меньшего к большему)
        blocksToDestroy.sort(Comparator.comparingDouble(BlockDistance::distance));

        // Асинхронно удаляем все хрупкие блоки
        CompletableFuture<Void> fragileBlocksFuture = CompletableFuture.runAsync(() -> {
            for (BlockPos fragilePos : fragileBlocks) {
                final BlockPos finalPos = fragilePos;
                net.minecraft.server.MinecraftServer server = level.getServer();
                if (server != null) {
                    server.execute(() -> {
                        if (level.isLoaded(finalPos)) {
                            level.setBlock(finalPos, Blocks.AIR.defaultBlockState(), 3);
                        }
                    });
                }
            }
        });

        // Ждём завершения всех трёх операций, затем начинаем разрушение обычных блоков
        CompletableFuture.allOf(fragileBlocksFuture).thenRunAsync(() -> {
            int counter = 0;
            for (BlockDistance blockDistance : blocksToDestroy) {
                final BlockPos finalPos = blockDistance.pos();
                counter++;

                net.minecraft.server.MinecraftServer server = level.getServer();
                if (server != null) {
                    server.execute(() -> {
                        if (level.isLoaded(finalPos)) {
                            if (blockDistance.dirt) {
                                level.setBlock(finalPos, Blocks.DIRT.defaultBlockState(), 3);
                            } else {
                                level.setBlock(finalPos, Blocks.AIR.defaultBlockState(), 3);
                            }
                        }
                    });

                    try {
                        if (counter >= blockDistance.distance()) {
                            Thread.sleep(1);
                            counter = 0;
                        }
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                        break;
                    }
                }
            }
        });
    }


    private record BlockDistance(BlockPos pos, double distance, float explosionPower, boolean dirt) {}
}