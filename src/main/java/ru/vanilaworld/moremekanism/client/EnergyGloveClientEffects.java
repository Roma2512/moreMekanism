package ru.vanilaworld.moremekanism.client;

import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.Input;
import net.minecraft.core.particles.DustParticleOptions;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.MovementInputUpdateEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;
import org.joml.Vector3f;
import ru.vanilaworld.moremekanism.Moremekanism;
import ru.vanilaworld.moremekanism.glove.EnergyGloveClientState;
import ru.vanilaworld.moremekanism.glove.EnergyGloveNetwork;
import ru.vanilaworld.moremekanism.items.EnergyGlove;

import java.util.Iterator;
import java.util.List;
import java.util.Map;

@EventBusSubscriber(modid = Moremekanism.MODID, value = Dist.CLIENT)
public final class EnergyGloveClientEffects {

    private static long lastScrollSoundTick = -100L;

    private EnergyGloveClientEffects() {
    }

    @SubscribeEvent
    public static void onClientLogout(ClientPlayerNetworkEvent.LoggingOut event) {
        EnergyGloveClientState.clear();
        lastScrollSoundTick = -100L;
    }

    @SubscribeEvent
    public static void onMovementInputUpdate(MovementInputUpdateEvent event) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || event.getEntity() != mc.player) {
            return;
        }
        if (!EnergyGloveClientState.isLocallyHeld()) {
            return;
        }
        Input input = event.getInput();
        input.forwardImpulse = 0.0f;
        input.leftImpulse = 0.0f;
        input.up = false;
        input.down = false;
        input.left = false;
        input.right = false;
        input.jumping = false;
        input.shiftKeyDown = false;
    }

    @SubscribeEvent
    public static void onLocalPlayerPreTick(PlayerTickEvent.Pre event) {
        Player player = event.getEntity();
        if (!player.level().isClientSide()) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || player != mc.player) {
            return;
        }

        EnergyGloveClientState.LocalHeldState held = EnergyGloveClientState.getLocalHeldState();
        if (held.active) {
            held.ticksSincePacket++;
            if (held.ticksSincePacket > 10 || !player.isAlive() || player.isSpectator()) {
                held.active = false;
                if (held.appliedNoGravity) {
                    player.setNoGravity(false);
                    held.appliedNoGravity = false;
                }
                return;
            }

            Vec3 targetPos = new Vec3(held.targetX, held.targetY, held.targetZ);
            Vec3 delta = targetPos.subtract(player.position());
            if (delta.lengthSqr() < 0.0004) {
                player.setDeltaMovement(player.getDeltaMovement().scale(0.35));
            } else {
                double gain = player.getAbilities().flying ? 0.62 : 0.45;
                Vec3 desired = delta.scale(gain);
                double maxSpeed = Math.max(0.15, held.maxSpeed);
                if (desired.lengthSqr() > maxSpeed * maxSpeed) {
                    desired = desired.normalize().scale(maxSpeed);
                }
                float smooth = Mth.clamp(held.smoothing, 0.15f, 0.85f);
                Vec3 nextVel = player.getDeltaMovement().lerp(desired, smooth);
                player.setDeltaMovement(nextVel);
            }

            player.setNoGravity(true);
            held.appliedNoGravity = true;
            player.resetFallDistance();
        } else if (held.appliedNoGravity) {
            player.setNoGravity(false);
            held.appliedNoGravity = false;
        }
    }

    @SubscribeEvent
    public static void onClientTick(ClientTickEvent.Post event) {
        Minecraft mc = Minecraft.getInstance();
        ClientLevel level = mc.level;
        if (level == null || mc.isPaused()) {
            return;
        }

        // Keep local player fallback in sync with held glove NBT
        if (mc.player != null) {
            ItemStack main = mc.player.getMainHandItem();
            ItemStack off = mc.player.getOffhandItem();
            int localGrabId = -1;
            java.util.UUID localSubLevelId = null;
            boolean isMain = true;
            if (main.getItem() instanceof EnergyGlove) {
                localGrabId = EnergyGloveNetwork.readGrabbedEntityId(main);
                localSubLevelId = EnergyGloveNetwork.readGrabbedSubLevelId(main);
                isMain = true;
            } else if (off.getItem() instanceof EnergyGlove) {
                localGrabId = EnergyGloveNetwork.readGrabbedEntityId(off);
                localSubLevelId = EnergyGloveNetwork.readGrabbedSubLevelId(off);
                isMain = false;
            }
            EnergyGloveClientState.syncLocalFallback(mc.player.getId(), localGrabId, localSubLevelId, isMain);
        }

        EnergyGloveClientState.tickWorldBursts();

        // Process one-shot burst FX (particles + spatial sounds)
        List<EnergyGloveClientState.PendingGloveFx> pending = EnergyGloveClientState.drainPendingFx();
        for (EnergyGloveClientState.PendingGloveFx fx : pending) {
            switch (fx.burstType()) {
                case EnergyGloveClientState.BURST_GRAB -> spawnGrabFx(level, fx);
                case EnergyGloveClientState.BURST_RELEASE -> spawnReleaseFx(level, fx);
                case EnergyGloveClientState.BURST_THROW -> spawnThrowFx(level, fx);
                case EnergyGloveClientState.BURST_PUSH -> spawnPushFx(level, fx);
                case EnergyGloveClientState.BURST_OVERLOAD -> spawnOverloadFx(level, fx);
                default -> {
                }
            }
        }

        // Tick player glove states & spawn ambient telekinesis particles around held objects
        Iterator<Map.Entry<Integer, EnergyGloveClientState.PlayerGloveState>> it =
                EnergyGloveClientState.allPlayerStates().entrySet().iterator();
        while (it.hasNext()) {
            Map.Entry<Integer, EnergyGloveClientState.PlayerGloveState> entry = it.next();
            int playerId = entry.getKey();
            EnergyGloveClientState.PlayerGloveState state = entry.getValue();

            Entity entity = level.getEntity(playerId);
            if (!(entity instanceof Player player) || !player.isAlive()) {
                it.remove();
                continue;
            }

            state.tick();

            if (state.pendingScrollSound) {
                state.pendingScrollSound = false;
                long now = level.getGameTime();
                if (now - lastScrollSoundTick >= 2) {
                    lastScrollSoundTick = now;
                    float pitch = state.scrollDir > 0.0f ? 1.55f : 1.15f;
                    level.playLocalSound(
                            player.getX(), player.getEyeY(), player.getZ(),
                            SoundEvents.AMETHYST_BLOCK_STEP, SoundSource.PLAYERS,
                            0.32f, pitch, false
                    );
                }
            }

            if (state.canBeEvicted()) {
                it.remove();
            }
        }
    }

    private static void spawnGrabFx(ClientLevel level, EnergyGloveClientState.PendingGloveFx fx) {
        level.playLocalSound(fx.x(), fx.y(), fx.z(), SoundEvents.CONDUIT_ACTIVATE, SoundSource.PLAYERS, 0.55f, 1.45f, false);
        level.playLocalSound(fx.x(), fx.y(), fx.z(), SoundEvents.AMETHYST_BLOCK_CHIME, SoundSource.PLAYERS, 0.75f, 1.35f, false);
    }

    private static void spawnReleaseFx(ClientLevel level, EnergyGloveClientState.PendingGloveFx fx) {
        level.playLocalSound(fx.x(), fx.y(), fx.z(), SoundEvents.CONDUIT_DEACTIVATE, SoundSource.PLAYERS, 0.45f, 1.35f, false);
    }

    private static void spawnThrowFx(ClientLevel level, EnergyGloveClientState.PendingGloveFx fx) {
        RandomSource rng = level.random;
        double dirX = fx.dirX();
        double dirY = fx.dirY();
        double dirZ = fx.dirZ();

        // Build perpendicular tangent basis for directional cone spray
        double tx = Math.abs(dirY) < 0.9 ? -dirZ : 1.0;
        double ty = 0.0;
        double tz = Math.abs(dirY) < 0.9 ? dirX : 0.0;
        double tLen = Math.sqrt(tx * tx + ty * ty + tz * tz);
        tx /= tLen;
        ty /= tLen;
        tz /= tLen;
        double bx = dirY * tz - dirZ * ty;
        double by = dirZ * tx - dirX * tz;
        double bz = dirX * ty - dirY * tx;

        for (int i = 0; i < 26; i++) {
            double a = (2.0 * Math.PI * i) / 26.0 + rng.nextDouble() * 0.2;
            double cos = Math.cos(a);
            double sin = Math.sin(a);
            double radial = 0.10 + rng.nextDouble() * 0.22;
            double forward = 0.35 + rng.nextDouble() * 0.45;

            double vx = dirX * forward + (tx * cos + bx * sin) * radial;
            double vy = dirY * forward + (ty * cos + by * sin) * radial;
            double vz = dirZ * forward + (tz * cos + bz * sin) * radial;

            Vector3f color = (i % 3 == 0) ? new Vector3f(1.0f, 1.0f, 1.0f) : pickGloveColor(rng);
            level.addParticle(new DustParticleOptions(color, 1.0f), fx.x(), fx.y(), fx.z(), vx, vy, vz);

            if (i % 2 == 0) {
                level.addParticle(ParticleTypes.ELECTRIC_SPARK, fx.x(), fx.y(), fx.z(), vx * 1.25, vy * 1.25, vz * 1.25);
            }
        }

        // Bright kinetic launch core streak
        for (int s = 0; s < 5; s++) {
            double step = s * 0.45;
            level.addParticle(
                    ParticleTypes.END_ROD,
                    fx.x() + dirX * step, fx.y() + dirY * step, fx.z() + dirZ * step,
                    dirX * 0.35, dirY * 0.35, dirZ * 0.35
            );
        }

        level.playLocalSound(fx.x(), fx.y(), fx.z(), SoundEvents.BREEZE_SHOOT, SoundSource.PLAYERS, 0.85f, 1.25f, false);
        level.playLocalSound(fx.x(), fx.y(), fx.z(), SoundEvents.CONDUIT_ATTACK_TARGET, SoundSource.PLAYERS, 0.70f, 1.45f, false);
        level.playLocalSound(fx.x(), fx.y(), fx.z(), SoundEvents.AMETHYST_BLOCK_RESONATE, SoundSource.PLAYERS, 0.75f, 1.35f, false);
    }

    private static void spawnPushFx(ClientLevel level, EnergyGloveClientState.PendingGloveFx fx) {
        RandomSource rng = level.random;

        // Dense 360-degree kinetic shockwave ring + spherical burst
        for (int i = 0; i < 40; i++) {
            double a = (2.0 * Math.PI * i) / 40.0 + rng.nextDouble() * 0.12;
            double elev = (rng.nextDouble() - 0.35) * 0.9;
            double cosE = Math.cos(elev);
            double dx = Math.cos(a) * cosE;
            double dy = Math.sin(elev);
            double dz = Math.sin(a) * cosE;
            double speed = 0.42 + rng.nextDouble() * 0.35;

            Vector3f color = (i % 4 == 0) ? new Vector3f(1.0f, 1.0f, 1.0f) : pickGloveColor(rng);
            level.addParticle(
                    new DustParticleOptions(color, 1.15f),
                    fx.x() + dx * 0.5, fx.y() + dy * 0.4, fx.z() + dz * 0.5,
                    dx * speed, dy * speed * 0.6 + 0.08, dz * speed
            );

            if (i % 2 == 0) {
                level.addParticle(
                        ParticleTypes.ELECTRIC_SPARK,
                        fx.x() + dx * 0.7, fx.y() + dy * 0.4, fx.z() + dz * 0.7,
                        dx * speed * 1.3, dy * speed * 0.6 + 0.1, dz * speed * 1.3
                );
            }
        }

        // Floor shockwave sparks
        for (int i = 0; i < 24; i++) {
            double a = (2.0 * Math.PI * i) / 24.0;
            double cos = Math.cos(a);
            double sin = Math.sin(a);
            level.addParticle(
                    ParticleTypes.END_ROD,
                    fx.x() + cos * 0.8, fx.y() - 0.75, fx.z() + sin * 0.8,
                    cos * 0.55, 0.04, sin * 0.55
            );
        }

        level.playLocalSound(fx.x(), fx.y(), fx.z(), SoundEvents.BREEZE_WIND_CHARGE_BURST.value(), SoundSource.PLAYERS, 0.95f, 0.95f, false);
        level.playLocalSound(fx.x(), fx.y(), fx.z(), SoundEvents.BEACON_POWER_SELECT, SoundSource.PLAYERS, 0.75f, 1.35f, false);
    }

    private static void spawnOverloadFx(ClientLevel level, EnergyGloveClientState.PendingGloveFx fx) {
        RandomSource rng = level.random;
        Vector3f hotRed = new Vector3f(EnergyGloveRenderer.STRAIN_R, EnergyGloveRenderer.STRAIN_G, EnergyGloveRenderer.STRAIN_B);
        for (int i = 0; i < 18; i++) {
            double a = (2.0 * Math.PI * i) / 18.0 + rng.nextDouble() * 0.25;
            double elev = (rng.nextDouble() - 0.5) * 1.4;
            double cosE = Math.cos(elev);
            double dx = Math.cos(a) * cosE;
            double dy = Math.sin(elev);
            double dz = Math.sin(a) * cosE;
            double speed = 0.14 + rng.nextDouble() * 0.22;

            level.addParticle(
                    new DustParticleOptions(hotRed, 1.15f),
                    fx.x() + dx * 0.25, fx.y() + dy * 0.25, fx.z() + dz * 0.25,
                    dx * speed, dy * speed + 0.05, dz * speed
            );
            if (i % 2 == 0) {
                level.addParticle(
                        ParticleTypes.ELECTRIC_SPARK,
                        fx.x() + dx * 0.2, fx.y() + dy * 0.2, fx.z() + dz * 0.2,
                        dx * speed * 1.4, dy * speed * 1.2 + 0.08, dz * speed * 1.4
                );
            }
            if (i % 3 == 0) {
                level.addParticle(
                        ParticleTypes.SMOKE,
                        fx.x(), fx.y(), fx.z(),
                        dx * 0.08, 0.06 + rng.nextDouble() * 0.06, dz * 0.08
                );
            }
        }

        level.playLocalSound(fx.x(), fx.y(), fx.z(), SoundEvents.BEACON_DEACTIVATE, SoundSource.PLAYERS, 0.70f, 0.65f, false);
        level.playLocalSound(fx.x(), fx.y(), fx.z(), SoundEvents.ANVIL_LAND, SoundSource.PLAYERS, 0.32f, 0.68f, false);
    }

    private static Vector3f pickGloveColor(RandomSource rng) {
        float mix = rng.nextFloat();
        return new Vector3f(
                Mth.lerp(mix, EnergyGloveRenderer.PRI_R, EnergyGloveRenderer.SEC_R),
                Mth.lerp(mix, EnergyGloveRenderer.PRI_G, EnergyGloveRenderer.SEC_G),
                Mth.lerp(mix, EnergyGloveRenderer.PRI_B, EnergyGloveRenderer.SEC_B)
        );
    }
}
