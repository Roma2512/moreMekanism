package ru.vanilaworld.moremekanism.client;

import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import ru.vanilaworld.moremekanism.Moremekanism;
import ru.vanilaworld.moremekanism.jetpack.AntigravityJetpackClientState;
import ru.vanilaworld.moremekanism.jetpack.AntigravityJetpackNetwork;

import java.util.Iterator;
import java.util.Map;

@EventBusSubscriber(modid = Moremekanism.MODID, value = Dist.CLIENT)
public final class AntigravityJetpackClientEffects {

    private AntigravityJetpackClientEffects() {
    }

    @SubscribeEvent
    public static void onClientLogout(ClientPlayerNetworkEvent.LoggingOut event) {
        AntigravityJetpackClientState.clear();
    }

    @SubscribeEvent
    public static void onClientTick(ClientTickEvent.Post event) {
        Minecraft mc = Minecraft.getInstance();
        ClientLevel level = mc.level;
        if (level == null || mc.isPaused()) {
            return;
        }

        if (mc.player != null && AntigravityJetpackNetwork.hasPoweredJetpack(mc.player)) {
            boolean hovering = mc.player.getAbilities().flying;
            boolean boosting = mc.player.isFallFlying() && mc.options.keyUp.isDown() && !mc.player.getAbilities().mayfly;
            AntigravityJetpackClientState.syncLocalFallback(mc.player.getId(), hovering, boosting);
        }

        for (Player player : level.players()) {
            if (player.isAlive() && !player.isSpectator() && player.isFallFlying()
                    && AntigravityJetpackNetwork.hasPoweredJetpack(player)) {
                if (AntigravityJetpackClientState.getPlayerState(player.getId()) == null) {
                    AntigravityJetpackClientState.syncLocalFallback(player.getId(), false, false);
                }
            }
        }

        AntigravityJetpackClientState.tickWorldEffects();

        Iterator<Map.Entry<Integer, AntigravityJetpackClientState.PlayerJetpackState>> it =
                AntigravityJetpackClientState.allPlayerStates().entrySet().iterator();

        while (it.hasNext()) {
            Map.Entry<Integer, AntigravityJetpackClientState.PlayerJetpackState> entry = it.next();
            int playerId = entry.getKey();
            AntigravityJetpackClientState.PlayerJetpackState state = entry.getValue();

            Entity entity = level.getEntity(playerId);
            if (!(entity instanceof Player player) || !player.isAlive()) {
                it.remove();
                continue;
            }

            boolean powered = AntigravityJetpackNetwork.hasPoweredJetpack(player);
            boolean isFallFlying = powered && player.isFallFlying();
            if (!powered) {
                state.hovering = false;
                state.boosting = false;
            }

            state.tick(isFallFlying);

            if (state.pendingModeSound != AntigravityJetpackClientState.MODE_EVENT_NONE) {
                boolean creative = (state.pendingModeSound == AntigravityJetpackClientState.MODE_EVENT_CREATIVE);
                state.pendingModeSound = AntigravityJetpackClientState.MODE_EVENT_NONE;
                float pitch = creative ? 1.25f : 1.50f;
                level.playLocalSound(player.getX(), player.getY() + 1.0, player.getZ(),
                        SoundEvents.BEACON_POWER_SELECT, SoundSource.PLAYERS, 0.42f, pitch, false);
            }

            if (state.pendingBoostIgniteSound) {
                state.pendingBoostIgniteSound = false;
                if (isFallFlying) {
                    level.playLocalSound(
                            player.getX(), player.getY() + 0.5, player.getZ(),
                            SoundEvents.BREEZE_SHOOT, SoundSource.PLAYERS,
                            0.45f, 1.35f, false
                    );
                }
            }

            // Record ONLY the two hand positions + current speed for the 2 white wind ribbons
            if (powered && !player.isSpectator() && isFallFlying) {
                boolean isLocalFirstPerson = (player == mc.player && mc.options.getCameraType().isFirstPerson());
                AntigravityJetpackRenderer.HandPair hands =
                        AntigravityJetpackRenderer.computeElytraHands(player, player.position(), 1.0f, isLocalFirstPerson);
                float speed = (float) player.getDeltaMovement().length();
                state.recordWingTrail(
                        hands.leftHand().x, hands.leftHand().y, hands.leftHand().z,
                        hands.rightHand().x, hands.rightHand().y, hands.rightHand().z,
                        speed
                );
            }

            if (state.canBeEvicted()) {
                it.remove();
            }
        }
    }
}
