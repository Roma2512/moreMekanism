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
 * Unified mass estimation, distance-based power attenuation, and lift-resistance physics
 * for EnergyGlove (entities, blocks, and Sable SubLevels).
 * Uses Sable's block-mass scale (normal block ~ 1.0, heavy ~ 2.0, super_heavy ~ 4.0, bedrock ~ 1000.0).
 */
public final class EnergyGloveMass {

    /** Nominal maximum mass the EnergyGlove can lift at medium range (~20m). */
    public static final double MAX_LIFT_MASS = 200.0;

    /** Nominal mass threshold below which lifting feels effortless and snappy. */
    public static final double STRAIN_START_MASS = 10.0;

    /** Distance (blocks) within which the glove delivers peak close-range power. */
    public static final double CLOSE_POWER_RANGE = 2.5;

    /** Peak power multiplier up close (1.85x nominal -> up to 370 lift mass & stronger throws/pushes). */
    public static final double CLOSE_POWER_MULTIPLIER = 1.85;

    /** Distance beyond CLOSE_POWER_RANGE where excess power drops by half. */
    public static final double HALF_POWER_DISTANCE = 18.0;

    /** Falloff exponent controlling how rapidly power attenuates with distance. */
    public static final double POWER_FALLOFF_EXPONENT = 1.35;

    /** Minimum power floor at extreme range so light targets remain manipulable. */
    public static final double MIN_POWER_MULTIPLIER = 0.12;

    /** Small hysteresis margin while already holding an object to avoid 1-tick inertia snap-offs. */
    public static final double HOLD_OVERLOAD_HYSTERESIS = 1.05;

    /** Reference distance where computeDistancePower(d) ≈ 1.0. */
    private static final double NOMINAL_DISTANCE = 20.0;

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

    /**
     * Distance-based power multiplier: peaks at {@link #CLOSE_POWER_MULTIPLIER} up close
     * (&lt;= {@link #CLOSE_POWER_RANGE} blocks), equals ~1.0 around 20 blocks, and decays smoothly
     * toward {@link #MIN_POWER_MULTIPLIER} at long range.
     */
    public static double computeDistancePower(double distance) {
        double excess = Math.max(0.0, distance - CLOSE_POWER_RANGE);
        if (excess <= 0.0) {
            return CLOSE_POWER_MULTIPLIER;
        }
        double decay = Math.pow(excess / HALF_POWER_DISTANCE, POWER_FALLOFF_EXPONENT);
        return MIN_POWER_MULTIPLIER + (CLOSE_POWER_MULTIPLIER - MIN_POWER_MULTIPLIER) / (1.0 + decay);
    }

    /**
     * Distance power normalized into [0, 1] relative to peak close-range output (1.0 up close).
     */
    public static double computeNormalizedPower(double distance) {
        return Mth.clamp(computeDistancePower(distance) / CLOSE_POWER_MULTIPLIER, 0.0, 1.0);
    }

    /**
     * Effective maximum lift mass at the given distance from the player.
     */
    public static double getEffectiveMaxLiftMass(double distance) {
        return MAX_LIFT_MASS * computeDistancePower(distance);
    }

    public static boolean isTooHeavy(double mass) {
        return mass > MAX_LIFT_MASS;
    }

    public static boolean isTooHeavy(double mass, double distance) {
        return mass > getEffectiveMaxLiftMass(distance);
    }

    public static boolean isTooHeavyToHold(double mass, double distance) {
        return mass > getEffectiveMaxLiftMass(distance) * HOLD_OVERLOAD_HYSTERESIS;
    }

    /**
     * Normalized strain ratio in [0, 1]: 0 for light objects, 1 at effective max lift mass for the distance.
     */
    public static float computeLoadRatio(double mass) {
        return computeLoadRatio(mass, NOMINAL_DISTANCE);
    }

    public static float computeLoadRatio(double mass, double distance) {
        double power = computeDistancePower(distance);
        double effectiveMax = MAX_LIFT_MASS * power;
        double effectiveStart = STRAIN_START_MASS * power;
        if (mass <= effectiveStart) {
            return 0.0f;
        }
        double norm = (mass - effectiveStart) / Math.max(1.0, effectiveMax - effectiveStart);
        return (float) Mth.clamp(norm, 0.0, 1.0);
    }

    /**
     * Smooth mass mobility multiplier in [~0.04, 1.0]: 1.0 for light objects, drops steeply near limit.
     */
    public static double computeMobilityFactor(double mass) {
        return computeMobilityFactor(mass, NOMINAL_DISTANCE);
    }

    public static double computeMobilityFactor(double mass, double distance) {
        float load = computeLoadRatio(mass, distance);
        return Math.pow(1.0 - load * 0.88, 1.65);
    }

    /**
     * Direct hold-speed multiplier driven by distance power (~1.49x up close, 1.0x at ~20m, ~0.40x at 125m).
     */
    public static double computeHoldSpeedMultiplier(double distance) {
        return Math.pow(computeDistancePower(distance), 0.65);
    }

    /**
     * Hold responsiveness factor in [0.35, 1.0]: crisp grip up close, softer/laggier at long range.
     */
    public static double computeHoldControlFactor(double distance) {
        return Mth.clamp(Math.pow(computeNormalizedPower(distance), 0.45), 0.35, 1.0);
    }

    /**
     * Throw velocity multiplier: boosted up close (>1.0 for light targets), weakens sharply with distance and mass.
     */
    public static double computeThrowMultiplier(double mass) {
        return computeThrowMultiplier(mass, NOMINAL_DISTANCE);
    }

    public static double computeThrowMultiplier(double mass, double distance) {
        double massFactor = 0.08 + 0.92 * computeMobilityFactor(mass, distance);
        double distScale = Math.pow(computeDistancePower(distance), 0.80);
        return massFactor * distScale;
    }

    /**
     * AoE shockwave push resistance: heavier objects move far less; close range can shove heavier targets.
     */
    public static double computePushMultiplier(double mass) {
        return computePushMultiplier(mass, NOMINAL_DISTANCE);
    }

    public static double computePushMultiplier(double mass, double distance) {
        double effectiveMax = getEffectiveMaxLiftMass(distance);
        if (mass >= effectiveMax) {
            return 0.0;
        }
        double load = computeLoadRatio(mass, distance);
        double base = 1.0 / (1.0 + Math.max(0.0, mass) / 22.0);
        return base * Math.pow(1.0 - load, 1.4);
    }

    /**
     * Radial falloff for the AoE shockwave push: very strong point-blank (~2.75x), decays steeply to 0 outside radius.
     */
    public static double computePushFalloff(double distance, double radius) {
        if (radius <= 0.0 || distance > radius) {
            return 0.0;
        }
        double proximity = 1.0 - Mth.clamp(distance / radius, 0.0, 1.0);
        return 0.20 + 2.55 * Math.pow(proximity, 1.65);
    }

    /**
     * Per-tick energy drain scales up with strain (10k FE/t light -> up to 70k FE/t at max lift mass).
     */
    public static long computeHoldEnergyCost(double mass) {
        return computeHoldEnergyCost(mass, NOMINAL_DISTANCE);
    }

    public static long computeHoldEnergyCost(double mass, double distance) {
        float load = computeLoadRatio(mass, distance);
        return Math.round(10000.0 * (1.0 + load * 6.0));
    }

    /**
     * Throw energy cost scales up with strain (250k FE light -> up to 875k FE at max lift mass).
     */
    public static long computeThrowEnergyCost(double mass) {
        return computeThrowEnergyCost(mass, NOMINAL_DISTANCE);
    }

    public static long computeThrowEnergyCost(double mass, double distance) {
        float load = computeLoadRatio(mass, distance);
        return Math.round(250000.0 * (1.0 + load * 2.5));
    }
}
