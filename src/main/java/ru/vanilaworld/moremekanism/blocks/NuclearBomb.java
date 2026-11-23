package ru.vanilaworld.moremekanism.blocks;

import mekanism.api.radiation.IRadiationManager;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import ru.vanilaworld.moremekanism.nuke.NuclearBombNetwork;
import ru.vanilaworld.moremekanism.nuke.NuclearExplosionManager;

public class NuclearBomb extends Block {

    private static final int EXPLOSION_RADIUS = 150;
    private static final float EXPLOSION_STRENGTH = 5.0F;
    public static final BooleanProperty POWERED = BlockStateProperties.POWERED;

    public NuclearBomb(Properties properties) {
        super(properties);
        this.registerDefaultState(this.defaultBlockState().setValue(POWERED, false));
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(POWERED);
    }

    @Override
    protected void neighborChanged(BlockState state, Level level, BlockPos pos,
                                   Block neighborBlock, BlockPos neighborPos,
                                   boolean movedByPiston) {
        if (!level.isClientSide) {
            boolean powered = level.hasNeighborSignal(pos);
            boolean wasPowered = state.getValue(POWERED);

            if (powered && !wasPowered) {
                level.setBlock(pos, state.setValue(POWERED, true), 3);
                explode(level, pos);
            } else if (!powered && wasPowered) {
                level.setBlock(pos, state.setValue(POWERED, false), 3);
            }
        }
    }

    public void explode(Level level, BlockPos pos) {
        if (!(level instanceof ServerLevel serverLevel)) {
            return;
        }

        // Удаляем блок бомбы сразу, чтобы исключить повторную детонацию
        serverLevel.removeBlock(pos, false);

        // Мощный выброс радиации Mekanism в эпицентре
        IRadiationManager.INSTANCE.radiate(serverLevel, pos, 9999.0);

        // Запускаем клиентские 3D-эффекты, вспышку, тряску камеры и звук
        NuclearBombNetwork.notifyBlast(serverLevel, pos, EXPLOSION_RADIUS);

        // Запускаем оптимизированный волновой взрыв с тиковым бюджетом
        NuclearExplosionManager.startExplosion(serverLevel, pos, EXPLOSION_RADIUS, EXPLOSION_STRENGTH);
    }
}
