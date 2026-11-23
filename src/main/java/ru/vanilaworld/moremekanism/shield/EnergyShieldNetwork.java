package ru.vanilaworld.moremekanism.shield;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import org.jetbrains.annotations.NotNull;
import ru.vanilaworld.moremekanism.Moremekanism;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

public final class EnergyShieldNetwork {

    private static final Map<UUID, SyncedState> SERVER_CACHE = new ConcurrentHashMap<>();

    private record SyncedState(byte tierId, float energyRatio, int lastSyncTick) {}

    private EnergyShieldNetwork() {
    }

    public static void syncPlayerShield(Player player, boolean playTransitionFx) {
        if (player.level().isClientSide()) {
            return;
        }
        EnergyShieldTier.ActiveShieldInfo info = EnergyShieldTier.findActiveShield(player);
        byte tierId = info != null ? info.tier().getId() : 0;
        float energyRatio = info != null ? info.energyRatio() : 0.0f;

        SERVER_CACHE.put(player.getUUID(), new SyncedState(tierId, energyRatio, player.tickCount));
        PacketDistributor.sendToPlayersTrackingEntityAndSelf(
                player,
                new ShieldStateSyncPacket(player.getId(), tierId, energyRatio, playTransitionFx)
        );
    }

    public static void notifyImpact(Player player, DamageSource source, float originalAmount, EnergyShieldTier tier) {
        if (player.level().isClientSide()) {
            return;
        }

        Vec3 playerCenter = player.position().add(0.0, player.getBbHeight() * 0.55, 0.0);
        Vec3 sourcePos = source.getSourcePosition();
        if (sourcePos == null) {
            Entity direct = source.getDirectEntity();
            if (direct != null) {
                sourcePos = direct.position().add(0.0, direct.getBbHeight() * 0.5, 0.0);
            } else {
                Entity attacker = source.getEntity();
                if (attacker != null) {
                    sourcePos = attacker.position().add(0.0, attacker.getBbHeight() * 0.5, 0.0);
                }
            }
        }

        Vec3 dir;
        if (sourcePos != null) {
            Vec3 delta = sourcePos.subtract(playerCenter);
            dir = delta.lengthSqr() > 1.0e-4 ? delta.normalize() : player.getLookAngle();
        } else {
            dir = player.getLookAngle();
        }

        float intensity = (float) Math.max(0.65, Math.min(1.8, 0.6 + Math.sqrt(Math.max(0.0f, originalAmount)) * 0.22));
        PacketDistributor.sendToPlayersTrackingEntityAndSelf(
                player,
                new ShieldImpactPacket(
                        player.getId(),
                        tier.getId(),
                        (float) dir.x,
                        (float) dir.y,
                        (float) dir.z,
                        intensity
                )
        );
    }

    public record ShieldStateSyncPacket(int entityId, byte tierId, float energyRatio, boolean playTransitionFx)
            implements CustomPacketPayload {

        public static final ResourceLocation ID =
                ResourceLocation.fromNamespaceAndPath(Moremekanism.MODID, "shield_state_sync");
        public static final Type<ShieldStateSyncPacket> TYPE = new Type<>(ID);

        public static final StreamCodec<FriendlyByteBuf, ShieldStateSyncPacket> STREAM_CODEC = new StreamCodec<>() {
            @Override
            public @NotNull ShieldStateSyncPacket decode(@NotNull FriendlyByteBuf buf) {
                int entityId = buf.readVarInt();
                byte tierId = buf.readByte();
                float energyRatio = buf.readFloat();
                boolean playTransitionFx = buf.readBoolean();
                return new ShieldStateSyncPacket(entityId, tierId, energyRatio, playTransitionFx);
            }

            @Override
            public void encode(@NotNull FriendlyByteBuf buf, @NotNull ShieldStateSyncPacket packet) {
                buf.writeVarInt(packet.entityId);
                buf.writeByte(packet.tierId);
                buf.writeFloat(packet.energyRatio);
                buf.writeBoolean(packet.playTransitionFx);
            }
        };

        @Override
        public @NotNull Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    public record ShieldImpactPacket(int entityId, byte tierId, float dirX, float dirY, float dirZ, float intensity)
            implements CustomPacketPayload {

        public static final ResourceLocation ID =
                ResourceLocation.fromNamespaceAndPath(Moremekanism.MODID, "shield_impact");
        public static final Type<ShieldImpactPacket> TYPE = new Type<>(ID);

        public static final StreamCodec<FriendlyByteBuf, ShieldImpactPacket> STREAM_CODEC = new StreamCodec<>() {
            @Override
            public @NotNull ShieldImpactPacket decode(@NotNull FriendlyByteBuf buf) {
                int entityId = buf.readVarInt();
                byte tierId = buf.readByte();
                float dirX = buf.readFloat();
                float dirY = buf.readFloat();
                float dirZ = buf.readFloat();
                float intensity = buf.readFloat();
                return new ShieldImpactPacket(entityId, tierId, dirX, dirY, dirZ, intensity);
            }

            @Override
            public void encode(@NotNull FriendlyByteBuf buf, @NotNull ShieldImpactPacket packet) {
                buf.writeVarInt(packet.entityId);
                buf.writeByte(packet.tierId);
                buf.writeFloat(packet.dirX);
                buf.writeFloat(packet.dirY);
                buf.writeFloat(packet.dirZ);
                buf.writeFloat(packet.intensity);
            }
        };

        @Override
        public @NotNull Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    @EventBusSubscriber(modid = Moremekanism.MODID)
    public static class Registration {
        @SubscribeEvent
        public static void registerPayloads(RegisterPayloadHandlersEvent event) {
            final var registrar = event.registrar("1");

            registrar.playToClient(
                    ShieldStateSyncPacket.TYPE,
                    ShieldStateSyncPacket.STREAM_CODEC,
                    (packet, context) -> context.enqueueWork(() ->
                            EnergyShieldClientState.onStateSync(
                                    packet.entityId(),
                                    EnergyShieldTier.byId(packet.tierId()),
                                    packet.energyRatio(),
                                    packet.playTransitionFx()
                            )
                    )
            );

            registrar.playToClient(
                    ShieldImpactPacket.TYPE,
                    ShieldImpactPacket.STREAM_CODEC,
                    (packet, context) -> context.enqueueWork(() -> {
                        EnergyShieldTier tier = EnergyShieldTier.byId(packet.tierId());
                        if (tier != null) {
                            EnergyShieldClientState.onImpact(
                                    packet.entityId(),
                                    tier,
                                    packet.dirX(),
                                    packet.dirY(),
                                    packet.dirZ(),
                                    packet.intensity()
                            );
                        }
                    })
            );
        }
    }

    @EventBusSubscriber(modid = Moremekanism.MODID)
    public static class ServerTracker {

        @SubscribeEvent
        public static void onPlayerTick(PlayerTickEvent.Post event) {
            Player player = event.getEntity();
            if (player.level().isClientSide()) {
                return;
            }

            EnergyShieldTier.ActiveShieldInfo info = EnergyShieldTier.findActiveShield(player);
            byte tierId = info != null ? info.tier().getId() : 0;
            float energyRatio = info != null ? info.energyRatio() : 0.0f;

            SyncedState prev = SERVER_CACHE.get(player.getUUID());
            if (prev == null) {
                SERVER_CACHE.put(player.getUUID(), new SyncedState(tierId, energyRatio, player.tickCount));
                if (tierId != 0) {
                    PacketDistributor.sendToPlayersTrackingEntityAndSelf(
                            player,
                            new ShieldStateSyncPacket(player.getId(), tierId, energyRatio, false)
                    );
                }
                return;
            }

            boolean tierChanged = prev.tierId != tierId;
            boolean energyChangedSignificantly = tierId != 0
                    && (Math.abs(prev.energyRatio - energyRatio) >= 0.025f
                    || (player.tickCount - prev.lastSyncTick) >= 20);

            if (tierChanged || energyChangedSignificantly) {
                SERVER_CACHE.put(player.getUUID(), new SyncedState(tierId, energyRatio, player.tickCount));
                PacketDistributor.sendToPlayersTrackingEntityAndSelf(
                        player,
                        new ShieldStateSyncPacket(player.getId(), tierId, energyRatio, tierChanged)
                );
            }
        }

        @SubscribeEvent
        public static void onStartTracking(PlayerEvent.StartTracking event) {
            if (!(event.getEntity() instanceof ServerPlayer tracker)) {
                return;
            }
            if (!(event.getTarget() instanceof Player target)) {
                return;
            }
            EnergyShieldTier.ActiveShieldInfo info = EnergyShieldTier.findActiveShield(target);
            byte tierId = info != null ? info.tier().getId() : 0;
            float energyRatio = info != null ? info.energyRatio() : 0.0f;
            if (tierId != 0) {
                PacketDistributor.sendToPlayer(
                        tracker,
                        new ShieldStateSyncPacket(target.getId(), tierId, energyRatio, false)
                );
            }
        }

        @SubscribeEvent
        public static void onPlayerLoggedIn(PlayerEvent.PlayerLoggedInEvent event) {
            syncPlayerShield(event.getEntity(), false);
        }

        @SubscribeEvent
        public static void onPlayerChangedDimension(PlayerEvent.PlayerChangedDimensionEvent event) {
            syncPlayerShield(event.getEntity(), false);
        }

        @SubscribeEvent
        public static void onPlayerRespawn(PlayerEvent.PlayerRespawnEvent event) {
            syncPlayerShield(event.getEntity(), false);
        }

        @SubscribeEvent
        public static void onPlayerLoggedOut(PlayerEvent.PlayerLoggedOutEvent event) {
            SERVER_CACHE.remove(event.getEntity().getUUID());
        }
    }
}
