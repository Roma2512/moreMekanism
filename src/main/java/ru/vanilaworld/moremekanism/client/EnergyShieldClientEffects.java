package ru.vanilaworld.moremekanism.client;

import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.particles.DustParticleOptions;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import org.joml.Vector3f;
import ru.vanilaworld.moremekanism.Moremekanism;
import ru.vanilaworld.moremekanism.shield.EnergyShieldClientState;
import ru.vanilaworld.moremekanism.shield.EnergyShieldTier;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Map;

@EventBusSubscriber(modid = Moremekanism.MODID, value = Dist.CLIENT)
public final class EnergyShieldClientEffects {

    private EnergyShieldClientEffects() {
    }

    @SubscribeEvent
    public static void onClientLogout(ClientPlayerNetworkEvent.LoggingOut event) {
        EnergyShieldClientState.clear();
    }

    @SubscribeEvent
    public static void onClientTick(ClientTickEvent.Post event) {
        Minecraft mc = Minecraft.getInstance();
        ClientLevel level = mc.level;
        if (level == null || mc.isPaused()) {
            return;
        }

        // Keep local player state immediately synchronized with inventory
        if (mc.player != null) {
            EnergyShieldClientState.syncLocalFallback(
                    mc.player.getId(),
                    EnergyShieldTier.findActiveShield(mc.player)
            );
        }

        Iterator<Map.Entry<Integer, EnergyShieldClientState.PlayerShieldState>> it =
                EnergyShieldClientState.allStates().entrySet().iterator();

        while (it.hasNext()) {
            Map.Entry<Integer, EnergyShieldClientState.PlayerShieldState> entry = it.next();
            int entityId = entry.getKey();
            EnergyShieldClientState.PlayerShieldState state = entry.getValue();

            Entity entity = level.getEntity(entityId);
            if (!(entity instanceof Player player) || !player.isAlive()) {
                it.remove();
                continue;
            }

            state.tick();

            // One-shot activation FX
            if (state.pendingActivateFx) {
                state.pendingActivateFx = false;
                EnergyShieldTier tier = state.activeTier != null ? state.activeTier : state.renderTier;
                if (tier != null) {
                    spawnActivationBurst(level, player, tier);
                }
            }

            // One-shot deactivation FX
            if (state.pendingDeactivateFx) {
                state.pendingDeactivateFx = false;
                EnergyShieldTier tier = state.renderTier != null ? state.renderTier : EnergyShieldTier.BASIC;
                spawnDeactivationBurst(level, player, tier);
            }

            // One-shot impact deflection FX
            List<EnergyShieldClientState.PendingImpactFx> impactsToPlay = null;
            synchronized (state.pendingImpacts) {
                if (!state.pendingImpacts.isEmpty()) {
                    impactsToPlay = new ArrayList<>(state.pendingImpacts);
                    state.pendingImpacts.clear();
                }
            }
            if (impactsToPlay != null) {
                for (EnergyShieldClientState.PendingImpactFx fx : impactsToPlay) {
                    spawnImpactBurst(level, player, fx);
                }
            }

            // Ambient orbiting energy motes only for always-on shield (Basic)
            if (state.activeTier != null
                    && state.activeTier.getDisplayMode() == EnergyShieldTier.DisplayMode.ALWAYS_ON
                    && state.deployProgress > 0.7f
                    && !player.isSpectator()) {
                boolean isLocalFirstPerson = (player == mc.player && mc.options.getCameraType().isFirstPerson());
                spawnAmbientParticles(level, player, state.activeTier, state.energyRatio, isLocalFirstPerson);
            }

            if (state.canBeEvicted()) {
                it.remove();
            }
        }
    }

    private static void spawnAmbientParticles(ClientLevel level, Player player, EnergyShieldTier tier,
                                              float energyRatio, boolean isLocalFirstPerson) {
        RandomSource rng = level.random;
        // Keep particles sparse, tasteful, and never cluttering the camera
        int interval = switch (tier) {
            case BASIC -> 5;
            case ADVANCED -> 4;
            case ELITE -> 3;
            case ULTIMATE -> 2;
        };
        if ((level.getGameTime() + player.getId()) % interval != 0) {
            return;
        }

        double angle = rng.nextDouble() * Math.PI * 2.0;
        double radius = 0.88 + rng.nextDouble() * 0.14;
        double yMin = 0.12;
        double yMax = isLocalFirstPerson ? 1.05 : 1.95;
        double py = player.getY() + yMin + rng.nextDouble() * (yMax - yMin);
        double px = player.getX() + Math.cos(angle) * radius;
        double pz = player.getZ() + Math.sin(angle) * radius;

        // Tangential orbital drift + gentle upward float
        double vx = -Math.sin(angle) * 0.035;
        double vz = Math.cos(angle) * 0.035;
        double vy = 0.025 + rng.nextDouble() * 0.025;

        Vector3f color = pickTierParticleColor(tier, rng, energyRatio < 0.15f);
        float size = 0.55f + rng.nextFloat() * 0.35f;
        level.addParticle(new DustParticleOptions(color, size), px, py, pz, vx, vy, vz);

        if ((tier == EnergyShieldTier.ELITE || tier == EnergyShieldTier.ULTIMATE) && rng.nextInt(5) == 0) {
            level.addParticle(ParticleTypes.ELECTRIC_SPARK, px, py, pz, vx * 1.4, vy + 0.02, vz * 1.4);
        }
    }

    private static void spawnActivationBurst(ClientLevel level, Player player, EnergyShieldTier tier) {
        RandomSource rng = level.random;
        double cx = player.getX();
        double cy = player.getY() + player.getBbHeight() * 0.52;
        double cz = player.getZ();

        int count = 20 + tier.getRingCount() * 6;
        for (int i = 0; i < count; i++) {
            double a = (2.0 * Math.PI * i) / count + rng.nextDouble() * 0.15;
            double cos = Math.cos(a);
            double sin = Math.sin(a);
            double r = 0.55;
            Vector3f color = pickTierParticleColor(tier, rng, false);
            level.addParticle(
                    new DustParticleOptions(color, 0.9f),
                    cx + cos * r,
                    cy + (rng.nextDouble() - 0.5) * 0.6,
                    cz + sin * r,
                    cos * 0.14,
                    (rng.nextDouble() - 0.35) * 0.12,
                    sin * 0.14
            );
            if (i % 3 == 0) {
                level.addParticle(
                        ParticleTypes.ELECTRIC_SPARK,
                        cx + cos * 0.75,
                        cy + (rng.nextDouble() - 0.5) * 0.5,
                        cz + sin * 0.75,
                        cos * 0.18,
                        0.06,
                        sin * 0.18
                );
            }
        }

        level.playLocalSound(cx, cy, cz, SoundEvents.BEACON_ACTIVATE, SoundSource.PLAYERS, 0.45f, tier.getSoundPitch(), false);
        level.playLocalSound(cx, cy, cz, SoundEvents.AMETHYST_BLOCK_CHIME, SoundSource.PLAYERS, 0.65f, tier.getSoundPitch() * 1.15f, false);
    }

    private static void spawnDeactivationBurst(ClientLevel level, Player player, EnergyShieldTier tier) {
        RandomSource rng = level.random;
        double cx = player.getX();
        double cy = player.getY() + player.getBbHeight() * 0.52;
        double cz = player.getZ();

        for (int i = 0; i < 16; i++) {
            double a = (2.0 * Math.PI * i) / 16.0;
            double cos = Math.cos(a);
            double sin = Math.sin(a);
            Vector3f color = pickTierParticleColor(tier, rng, false);
            level.addParticle(
                    new DustParticleOptions(color, 0.75f),
                    cx + cos * 0.92,
                    cy + (rng.nextDouble() - 0.5) * 0.8,
                    cz + sin * 0.92,
                    -cos * 0.08,
                    -0.06,
                    -sin * 0.08
            );
        }

        level.playLocalSound(cx, cy, cz, SoundEvents.BEACON_DEACTIVATE, SoundSource.PLAYERS, 0.42f, tier.getSoundPitch() * 0.88f, false);
    }

    private static void spawnImpactBurst(ClientLevel level, Player player, EnergyShieldClientState.PendingImpactFx fx) {
        RandomSource rng = level.random;
        EnergyShieldTier tier = fx.tier();
        double cx = player.getX();
        double cy = player.getY() + player.getBbHeight() * 0.55;
        double cz = player.getZ();

        double hitX = cx + fx.dirX() * 0.92;
        double hitY = cy + fx.dirY() * 1.05;
        double hitZ = cz + fx.dirZ() * 0.92;

        // Build tangent basis around hit normal for radial shockwave sparks
        double tx, ty, tz;
        if (Math.abs(fx.dirY()) < 0.9) {
            tx = -fx.dirZ();
            ty = 0.0;
            tz = fx.dirX();
        } else {
            tx = 1.0;
            ty = 0.0;
            tz = 0.0;
        }
        double tLen = Math.sqrt(tx * tx + ty * ty + tz * tz);
        tx /= tLen;
        ty /= tLen;
        tz /= tLen;

        double bx = fx.dirY() * tz - fx.dirZ() * ty;
        double by = fx.dirZ() * tx - fx.dirX() * tz;
        double bz = fx.dirX() * ty - fx.dirY() * tx;

        int sparkCount = Math.min(26, (int) (12 + fx.intensity() * 9));
        for (int i = 0; i < sparkCount; i++) {
            double a = (2.0 * Math.PI * i) / sparkCount + rng.nextDouble() * 0.25;
            double cos = Math.cos(a);
            double sin = Math.sin(a);
            double spread = 0.14 + rng.nextDouble() * 0.16;
            double outward = 0.08 + rng.nextDouble() * 0.12;

            double vx = fx.dirX() * outward + (tx * cos + bx * sin) * spread;
            double vy = fx.dirY() * outward + (ty * cos + by * sin) * spread;
            double vz = fx.dirZ() * outward + (tz * cos + bz * sin) * spread;

            Vector3f color = (i % 3 == 0)
                    ? new Vector3f(1.0f, 1.0f, 1.0f)
                    : pickTierParticleColor(tier, rng, false);
            level.addParticle(new DustParticleOptions(color, 0.95f), hitX, hitY, hitZ, vx, vy, vz);

            if (i % 2 == 0) {
                level.addParticle(ParticleTypes.ELECTRIC_SPARK, hitX, hitY, hitZ, vx * 1.4, vy * 1.4, vz * 1.4);
            }
        }

        // Bright central deflection flash
        level.addParticle(ParticleTypes.END_ROD, hitX, hitY, hitZ, fx.dirX() * 0.05, fx.dirY() * 0.05, fx.dirZ() * 0.05);

        float pitch = Mth.clamp(tier.getSoundPitch() + (rng.nextFloat() - 0.5f) * 0.12f, 0.7f, 1.9f);
        level.playLocalSound(hitX, hitY, hitZ, SoundEvents.SHIELD_BLOCK, SoundSource.PLAYERS, 0.55f, pitch * 1.15f, false);
        level.playLocalSound(hitX, hitY, hitZ, SoundEvents.AMETHYST_BLOCK_RESONATE, SoundSource.PLAYERS, 0.75f, pitch, false);
    }

    private static Vector3f pickTierParticleColor(EnergyShieldTier tier, RandomSource rng, boolean lowEnergy) {
        if (lowEnergy && rng.nextInt(3) == 0) {
            return new Vector3f(1.0f, 0.28f, 0.18f);
        }
        float mix = rng.nextFloat();
        float r = Mth.lerp(mix, tier.getPrimaryR(), tier.getSecondaryR());
        float g = Mth.lerp(mix, tier.getPrimaryG(), tier.getSecondaryG());
        float b = Mth.lerp(mix, tier.getPrimaryB(), tier.getSecondaryB());
        return new Vector3f(r, g, b);
    }
}
