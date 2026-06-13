package ru.vanilaworld.moremekanism.blocks;

import mekanism.api.radiation.IRadiationManager;
import net.minecraft.core.BlockPos;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.Explosion;
import net.minecraft.world.phys.BlockHitResult;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.concurrent.CompletableFuture;

public class NuclearBomb extends Block {

    private static final int EXPLOSION_RADIUS = 150;
    private static final float EXPLOSION_STRENGTH = 30.0F;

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
        // Отдельные списки для жидкостей и обычных блоков
        List<BlockPos> fragileBlocks = new ArrayList<>();
        List<BlockPos> grassBlocks = new ArrayList<>();      // блоки травы для удаления
        List<BlockPos> dirtToConvert = new ArrayList<>();    // дёрн для превращения в землю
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
                        float explosionPowerAtDistance = (float) (EXPLOSION_STRENGTH * (0.1 - distance / radius));

                        // Получаем сопротивление блока взрыву
                        float blastResistance = block.getExplosionResistance();

                        // Проверяем, является ли блок водой, лавой или листвой
                        boolean isWater = block == Blocks.WATER || block == Blocks.WATER_CAULDRON;
                        boolean isLava = block == Blocks.LAVA || block == Blocks.LAVA_CAULDRON;
                        boolean isLeaves = block == Blocks.OAK_LEAVES || block == Blocks.BIRCH_LEAVES ||
                                block == Blocks.SPRUCE_LEAVES || block == Blocks.JUNGLE_LEAVES ||
                                block == Blocks.ACACIA_LEAVES || block == Blocks.DARK_OAK_LEAVES ||
                                block == Blocks.MANGROVE_LEAVES || block == Blocks.CHERRY_LEAVES ||
                                block == Blocks.AZALEA_LEAVES || block == Blocks.FLOWERING_AZALEA_LEAVES;
                        boolean isSnow = block == Blocks.SNOW || block == Blocks.SNOW_BLOCK ||
                                block == Blocks.ICE || block == Blocks.BLUE_ICE ||
                                block == Blocks.FROSTED_ICE || block == Blocks.PACKED_ICE;

                        // Проверка на траву (все виды)
                        boolean isGrass = block == Blocks.TALL_GRASS ||
                                block == Blocks.FERN || block == Blocks.LARGE_FERN ||
                                block == Blocks.SEAGRASS || block == Blocks.TALL_SEAGRASS ||
                                block == Blocks.GRASS_BLOCK;  // дёрн (grass block)

                        // Проверка на дёрн (травяной блок)
                        boolean isGrassBlock = block == Blocks.GRASS_BLOCK;

                        if (isWater || isLava || isLeaves || isSnow) {
                            fragileBlocks.add(targetPos);
                        } else if (isGrass) {
                            // Если это трава - просто удаляем
                            grassBlocks.add(targetPos);
                        } else if (isGrassBlock) {
                            // Если это дёрн - превращаем в землю
                            dirtToConvert.add(targetPos);
                        } else if (!state.isAir() && state.getDestroySpeed(level, targetPos) >= 0) {
                            if (explosionPowerAtDistance > blastResistance) {
                                blocksToDestroy.add(new BlockDistance(targetPos, distance, explosionPowerAtDistance));
                            }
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

        // Асинхронно удаляем траву
        CompletableFuture<Void> grassFuture = CompletableFuture.runAsync(() -> {
            for (BlockPos grassPos : grassBlocks) {
                final BlockPos finalPos = grassPos;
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

        // Асинхронно превращаем дёрн в землю
        CompletableFuture<Void> dirtFuture = CompletableFuture.runAsync(() -> {
            for (BlockPos dirtPos : dirtToConvert) {
                final BlockPos finalPos = dirtPos;
                net.minecraft.server.MinecraftServer server = level.getServer();
                if (server != null) {
                    server.execute(() -> {
                        if (level.isLoaded(finalPos)) {
                            level.setBlock(finalPos, Blocks.DIRT.defaultBlockState(), 3);
                        }
                    });
                }
            }
        });

        // Ждём завершения всех трёх операций, затем начинаем разрушение обычных блоков
        CompletableFuture.allOf(fragileBlocksFuture, grassFuture, dirtFuture).thenRunAsync(() -> {
            int counter = 0;
            for (BlockDistance blockDistance : blocksToDestroy) {
                final BlockPos finalPos = blockDistance.pos();
                counter++;

                net.minecraft.server.MinecraftServer server = level.getServer();
                if (server != null) {
                    server.execute(() -> {
                        if (level.isLoaded(finalPos)) {
                            level.setBlock(finalPos, Blocks.AIR.defaultBlockState(), 3);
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

    private record BlockDistance(BlockPos pos, double distance, float explosionPower) {}
}