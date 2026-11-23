package ru.vanilaworld.moremekanism.glove;

import net.minecraft.core.BlockPos;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.item.FallingBlockEntity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;

/**
 * Unified mass estimation and lift-resistance physics for EnergyGlove (entities, blocks, and Sable SubLevels).
 * Uses Sable's block-mass scale (normal block ~ 1.0, heavy ~ 2.0, super_heavy ~ 4.0, bedrock ~ 1000.0).
 */
public final class EnergyGloveMass {

    /** Maximum mass the EnergyGlove can lift. Anything heavier cannot be lifted at all. */
    public static final double MAX_LIFT_MASS = 200.0;

    /** Mass threshold below which lifting feels effortless and snappy. */
    public static final double STRAIN_START_MASS = 10.0;

    private EnergyGloveMass() {
    }

    public static double estimateEntityMass(Entity entity) {
        if (entity instanceof ItemEntity || entity instanceof Projectile) {
            return 0.25;
        }
        if (entity instanceof FallingBlockEntity falling) {
            return estimateBlockMass(falling.level(), falling.blockPosition(), falling.getBlockState());
        }

        double w = Math.max(0.2, entity.getBbWidth());
        double h = Math.max(0.2, entity.getBbHeight());
        double volume = w * w * h;

        if (entity instanceof LivingEntity living) {
            double maxHealth = Math.max(1.0, living.getMaxHealth());
            double mass = volume * 2.4 + maxHealth * 0.35;
            // Very high-HP bosses (Warden, Wither, Ender Dragon) feel genuinely colossal
            if (maxHealth >= 200.0) {
                mass += (maxHealth - 200.0) * 0.55;
            }
            return Math.max(0.4, mass);
        }

        return Math.max(0.5, volume * 3.5);
    }

    public static double estimateBlockMass(Level level, BlockPos pos, BlockState state) {
        float destroySpeed = state.getDestroySpeed(level, pos);
        if (destroySpeed < 0.0f) {
            // Unbreakable blocks (bedrock, end portal frame, etc.) are unliftable
            return 1000.0;
        }
        float resistance = Math.max(0.0f, state.getExplosionResistance(level, pos, null));
        double mass = 0.8 + destroySpeed * 0.65 + Math.min(resistance, 1200.0f) * 0.035;
        return Math.max(0.5, Math.min(95.0, mass));
    }

    public static boolean isTooHeavy(double mass) {
        return mass > MAX_LIFT_MASS;
    }

    /**
     * Normalized strain ratio in [0, 1]: 0 for light objects (<= STRAIN_START_MASS), 1 at MAX_LIFT_MASS.
     */
    public static float computeLoadRatio(double mass) {
        if (mass <= STRAIN_START_MASS) {
            return 0.0f;
        }
        double norm = (mass - STRAIN_START_MASS) / (MAX_LIFT_MASS - STRAIN_START_MASS);
        return (float) Mth.clamp(norm, 0.0, 1.0);
    }

    /**
     * Smooth mobility multiplier in [~0.04, 1.0]: 1.0 for light objects, drops steeply near MAX_LIFT_MASS.
     */
    public static double computeMobilityFactor(double mass) {
        float load = computeLoadRatio(mass);
        return Math.pow(1.0 - load * 0.88, 1.65);
    }

    /**
     * Throw velocity multiplier in [0.08, 1.0]: heavier objects launch significantly slower & shorter.
     */
    public static double computeThrowMultiplier(double mass) {
        return 0.08 + 0.92 * computeMobilityFactor(mass);
    }

    /**
     * AoE shockwave push resistance: heavier objects move far less, objects at/above MAX_LIFT_MASS do not budge.
     */
    public static double computePushMultiplier(double mass) {
        if (mass >= MAX_LIFT_MASS) {
            return 0.0;
        }
        double load = computeLoadRatio(mass);
        double base = 1.0 / (1.0 + Math.max(0.0, mass) / 22.0);
        return base * Math.pow(1.0 - load, 1.4);
    }

    /**
     * Per-tick energy drain scales up with strain (10k FE/t light -> up to 70k FE/t at max lift mass).
     */
    public static long computeHoldEnergyCost(double mass) {
        float load = computeLoadRatio(mass);
        return Math.round(10000.0 * (1.0 + load * 6.0));
    }

    /**
     * Throw energy cost scales up with mass (250k FE light -> up to 875k FE at max lift mass).
     */
    public static long computeThrowEnergyCost(double mass) {
        float load = computeLoadRatio(mass);
        return Math.round(250000.0 * (1.0 + load * 2.5));
    }
}
