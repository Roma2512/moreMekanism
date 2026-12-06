package ru.vanilaworld.moremekanism.glove;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import net.neoforged.fml.ModList;
import org.jetbrains.annotations.Nullable;

import java.util.UUID;

/**
 * Optional soft-dependency bridge for Sable SubLevel compatibility with EnergyGlove.
 * Safe to call even when Sable is not installed.
 */
public final class SableGloveCompat {

    private static volatile Boolean sableLoaded;

    public record SubLevelHit(UUID subLevelId, Vec3 hitWorldPos, Vec3 centerWorldPos, double distance, double mass) {}

    private SableGloveCompat() {
    }

    public static boolean isSableLoaded() {
        Boolean cached = sableLoaded;
        if (cached == null) {
            cached = ModList.get().isLoaded("sable");
            sableLoaded = cached;
        }
        return cached;
    }

    @Nullable
    public static SubLevelHit raycastSubLevel(Player player, double maxRange) {
        if (!isSableLoaded()) {
            return null;
        }
        return SableGloveCompatImpl.raycastSubLevel(player, maxRange);
    }

    public static boolean isBlockInSubLevel(Level level, BlockPos pos) {
        if (!isSableLoaded()) {
            return false;
        }
        return SableGloveCompatImpl.isBlockInSubLevel(level, pos);
    }

    @Nullable
    public static Vec3 getSubLevelWorldCenter(Level level, @Nullable UUID subLevelId, float partialTick) {
        if (!isSableLoaded() || subLevelId == null) {
            return null;
        }
        return SableGloveCompatImpl.getSubLevelWorldCenter(level, subLevelId, partialTick);
    }

    public static double getSubLevelMass(ServerLevel level, @Nullable UUID subLevelId) {
        if (!isSableLoaded() || subLevelId == null) {
            return -1.0;
        }
        return SableGloveCompatImpl.getSubLevelMass(level, subLevelId);
    }

    public static boolean tickHoldSubLevel(ServerLevel level, UUID subLevelId, Vec3 targetWorldPos,
                                           double maxRange, Vec3 playerEyePos) {
        if (!isSableLoaded()) {
            return false;
        }
        return SableGloveCompatImpl.tickHoldSubLevel(level, subLevelId, targetWorldPos, maxRange, playerEyePos);
    }

    @Nullable
    public static Vec3 throwSubLevel(ServerLevel level, UUID subLevelId, Vec3 lookVec, Vec3 playerEyePos) {
        if (!isSableLoaded()) {
            return null;
        }
        return SableGloveCompatImpl.throwSubLevel(level, subLevelId, lookVec, playerEyePos);
    }

    public static void pushNearbySubLevels(ServerLevel level, Player player, double radius, double pushStrength) {
        if (!isSableLoaded()) {
            return;
        }
        SableGloveCompatImpl.pushNearbySubLevels(level, player, radius, pushStrength);
    }
}
