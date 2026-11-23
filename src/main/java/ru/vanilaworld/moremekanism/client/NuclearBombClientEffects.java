package ru.vanilaworld.moremekanism.client;

import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.player.Player;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import ru.vanilaworld.moremekanism.Moremekanism;
import ru.vanilaworld.moremekanism.nuke.NuclearBombClientState;

import java.util.List;

/**
 * Spatial sound layers (initial detonation + delayed shockwave boom + low fire rumble)
 * and lightweight atmospheric particles (epicenter embers & falling radioactive ash)
 * for {@link ru.vanilaworld.moremekanism.blocks.NuclearBomb}.
 */
@EventBusSubscriber(modid = Moremekanism.MODID, value = Dist.CLIENT)
public final class NuclearBombClientEffects {

    private NuclearBombClientEffects() {
    }

    @SubscribeEvent
    public static void onClientLogout(ClientPlayerNetworkEvent.LoggingOut event) {
        NuclearBombClientState.clear();
    }

    @SubscribeEvent
    public static void onClientTick(ClientTickEvent.Post event) {
        Minecraft mc = Minecraft.getInstance();
        ClientLevel level = mc.level;
        Player player = mc.player;
        if (level == null || player == null || mc.isPaused()) {
            return;
        }

        NuclearBombClientState.tickBlasts();
        List<NuclearBombClientState.NuclearBlast> blasts = NuclearBombClientState.snapshotBlasts();
        if (blasts.isEmpty()) {
            return;
        }

        RandomSource rng = level.random;
        double px = player.getX();
        double py = player.getY();
        double pz = player.getZ();

        for (NuclearBombClientState.NuclearBlast blast : blasts) {
            double dx = blast.x - px;
            double dy = blast.y - py;
            double dz = blast.z - pz;
            double dist = Math.sqrt(dx * dx + dy * dy + dz * dz);
            if (dist > 380.0) {
                continue;
            }

            float volScale = Mth.clamp((float) (1.0 - dist / 380.0), 0.15f, 1.0f);

            // 1. Immediate detonation crack + deep low-pitched blast
            if (!blast.initialSoundPlayed) {
                blast.initialSoundPlayed = true;
                level.playLocalSound(px, py, pz, SoundEvents.GENERIC_EXPLODE.value(), SoundSource.BLOCKS, 1.35f * volScale, 0.42f, false);
                level.playLocalSound(px, py, pz, SoundEvents.WARDEN_SONIC_BOOM, SoundSource.BLOCKS, 1.10f * volScale, 0.55f, false);
                level.playLocalSound(px, py, pz, SoundEvents.LIGHTNING_BOLT_THUNDER, SoundSource.WEATHER, 1.40f * volScale, 0.50f, false);
            }

            // 2. Delayed shockwave arrival boom right when the physical wavefront hits the player
            float waveR = blast.getShockwaveRadius(0.0f);
            if (!blast.shockwaveSoundPlayed && dist > 18.0 && waveR >= dist) {
                blast.shockwaveSoundPlayed = true;
                float impactVol = Mth.clamp((float) (1.0 - dist / 260.0), 0.20f, 1.0f);
                level.playLocalSound(px, py, pz, SoundEvents.LIGHTNING_BOLT_IMPACT, SoundSource.BLOCKS, 1.25f * impactVol, 0.45f, false);
                level.playLocalSound(px, py, pz, SoundEvents.BREEZE_WIND_CHARGE_BURST.value(), SoundSource.BLOCKS, 1.10f * impactVol, 0.50f, false);
                level.playLocalSound(px, py, pz, SoundEvents.WITHER_SPAWN, SoundSource.BLOCKS, 0.55f * impactVol, 0.52f, false);
            }

            // 3. Low after-rumble as the mushroom cloud climbs
            if (!blast.rumbleSoundPlayed && blast.ageTicks >= 42) {
                blast.rumbleSoundPlayed = true;
                level.playLocalSound(px, py, pz, SoundEvents.LIGHTNING_BOLT_THUNDER, SoundSource.WEATHER, 0.90f * volScale, 0.38f, false);
            }

            // 4. Lightweight epicenter embers & smoke column particles (capped to preserve high FPS)
            if (dist < 170.0 && blast.ageTicks <= 140) {
                int count = blast.ageTicks < 40 ? 6 : 3;
                for (int i = 0; i < count; i++) {
                    double angle = rng.nextDouble() * Math.PI * 2.0;
                    double rad = rng.nextDouble() * 18.0;
                    double ex = blast.x + Math.cos(angle) * rad;
                    double ez = blast.z + Math.sin(angle) * rad;
                    double ey = blast.y + rng.nextDouble() * 14.0;
                    if (blast.ageTicks < 70 && i % 2 == 0) {
                        level.addParticle(ParticleTypes.LAVA, ex, ey, ez,
                                Math.cos(angle) * 0.4, 0.5 + rng.nextDouble() * 0.6, Math.sin(angle) * 0.4);
                    } else {
                        level.addParticle(ParticleTypes.CAMPFIRE_COSY_SMOKE, ex, ey, ez,
                                (rng.nextDouble() - 0.5) * 0.12, 0.25 + rng.nextDouble() * 0.25, (rng.nextDouble() - 0.5) * 0.12);
                    }
                }
            }

            // 5. Drifting radioactive ash around the player during the mushroom phase
            if (dist < 185.0 && blast.ageTicks >= 30 && blast.ageTicks <= 320) {
                int ashCount = dist < 90.0 ? 8 : 4;
                for (int i = 0; i < ashCount; i++) {
                    double ax = px + (rng.nextDouble() - 0.5) * 32.0;
                    double ay = py + 2.0 + rng.nextDouble() * 16.0;
                    double az = pz + (rng.nextDouble() - 0.5) * 32.0;
                    level.addParticle(
                            (i % 3 == 0) ? ParticleTypes.WHITE_ASH : ParticleTypes.ASH,
                            ax, ay, az,
                            (rng.nextDouble() - 0.5) * 0.04,
                            -0.06 - rng.nextDouble() * 0.05,
                            (rng.nextDouble() - 0.5) * 0.04
                    );
                }
            }
        }
    }
}
