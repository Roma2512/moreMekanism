package ru.vanilaworld.moremekanism.glove;

import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import ru.vanilaworld.moremekanism.Moremekanism;
import ru.vanilaworld.moremekanism.items.EnergyGlove;

import java.lang.reflect.Field;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

public final class EnergyGloveNetwork {

    public static final String GRABBED_SUBLEVEL_TAG = "grabbedSubLevel";

    private static final Map<UUID, SyncedGrab> SERVER_CACHE = new ConcurrentHashMap<>();
    private static final Map<UUID, UUID> HOLDER_TO_TARGET_PLAYER = new ConcurrentHashMap<>();

    private static volatile boolean antiFlyFieldsResolved = false;
    @Nullable
    private static Field aboveGroundTickCountField;
    @Nullable
    private static Field clientIsFloatingField;

    public record SyncedGrab(int entityId, @Nullable UUID subLevelId, boolean mainHand, float loadRatio) {
        public boolean isHoldingAnything() {
            return entityId > 0 || subLevelId != null;
        }
    }

    private EnergyGloveNetwork() {
    }

    public static void syncGrabState(Player player, int grabbedEntityId, @Nullable UUID grabbedSubLevelId, boolean mainHand, float loadRatio) {
        if (player.level().isClientSide()) {
            return;
        }
        float clampedLoad = (grabbedEntityId > 0 || grabbedSubLevelId != null)
                ? Math.max(0.0f, Math.min(1.0f, loadRatio))
                : 0.0f;
        SERVER_CACHE.put(player.getUUID(), new SyncedGrab(grabbedEntityId, grabbedSubLevelId, mainHand, clampedLoad));
        PacketDistributor.sendToPlayersTrackingEntityAndSelf(
                player,
                new GloveGrabSyncPacket(player.getId(), grabbedEntityId, grabbedSubLevelId, mainHand, clampedLoad)
        );
    }

    public static void syncGrabState(Player player, int grabbedEntityId, @Nullable UUID grabbedSubLevelId, boolean mainHand) {
        syncGrabState(player, grabbedEntityId, grabbedSubLevelId, mainHand, 0.0f);
    }

    public static void syncGrabState(Player player, int grabbedEntityId, boolean mainHand) {
        syncGrabState(player, grabbedEntityId, null, mainHand, 0.0f);
    }

    public static void notifyGrab(Player player, Entity target) {
        notifyGrabAt(player, target.position().add(0.0, target.getBbHeight() * 0.5, 0.0));
    }

    public static void notifyGrabAt(Player player, Vec3 worldPos) {
        if (player.level().isClientSide()) {
            return;
        }
        Vec3 dir = player.getLookAngle();
        PacketDistributor.sendToPlayersTrackingEntityAndSelf(
                player,
                new GloveBurstPacket(
                        player.getId(),
                        EnergyGloveClientState.BURST_GRAB,
                        worldPos.x, worldPos.y, worldPos.z,
                        (float) dir.x, (float) dir.y, (float) dir.z,
                        player.getX(), player.getEyeY(), player.getZ()
                )
        );
    }

    public static void notifyRelease(Player player, @Nullable Entity target) {
        Vec3 pos = target != null
                ? target.position().add(0.0, target.getBbHeight() * 0.5, 0.0)
                : player.getEyePosition().add(player.getLookAngle().scale(2.0));
        notifyReleaseAt(player, pos);
    }

    public static void notifyReleaseAt(Player player, @Nullable Vec3 worldPos) {
        if (player.level().isClientSide()) {
            return;
        }
        Vec3 pos = worldPos != null ? worldPos : player.getEyePosition().add(player.getLookAngle().scale(2.0));
        Vec3 dir = player.getLookAngle();
        PacketDistributor.sendToPlayersTrackingEntityAndSelf(
                player,
                new GloveBurstPacket(
                        player.getId(),
                        EnergyGloveClientState.BURST_RELEASE,
                        pos.x, pos.y, pos.z,
                        (float) dir.x, (float) dir.y, (float) dir.z,
                        player.getX(), player.getEyeY(), player.getZ()
                )
        );
    }

    public static void notifyThrow(Player player, Entity target, Vec3 lookVec) {
        notifyThrowAt(player, target.position().add(0.0, target.getBbHeight() * 0.5, 0.0), lookVec);
    }

    public static void notifyThrowAt(Player player, Vec3 targetPos, Vec3 lookVec) {
        if (player.level().isClientSide()) {
            return;
        }
        Vec3 handPos = player.getEyePosition().add(lookVec.scale(0.65)).add(0.0, -0.2, 0.0);
        PacketDistributor.sendToPlayersTrackingEntityAndSelf(
                player,
                new GloveBurstPacket(
                        player.getId(),
                        EnergyGloveClientState.BURST_THROW,
                        targetPos.x, targetPos.y, targetPos.z,
                        (float) lookVec.x, (float) lookVec.y, (float) lookVec.z,
                        handPos.x, handPos.y, handPos.z
                )
        );
    }

    public static void notifyPush(Player player) {
        if (player.level().isClientSide()) {
            return;
        }
        Vec3 center = player.position().add(0.0, player.getBbHeight() * 0.52, 0.0);
        Vec3 dir = player.getLookAngle();
        PacketDistributor.sendToPlayersTrackingEntityAndSelf(
                player,
                new GloveBurstPacket(
                        player.getId(),
                        EnergyGloveClientState.BURST_PUSH,
                        center.x, center.y, center.z,
                        (float) dir.x, (float) dir.y, (float) dir.z,
                        player.getX(), player.getY(), player.getZ()
                )
        );
    }

    public static void notifyOverload(Player player, Vec3 targetPos, double mass) {
        notifyOverload(player, targetPos, mass, EnergyGloveMass.MAX_LIFT_MASS);
    }

    public static void notifyOverload(Player player, Vec3 targetPos, double mass, double effectiveMaxMass) {
        if (player.level().isClientSide()) {
            return;
        }
        player.displayClientMessage(
                Component.translatable(
                        "glove.moremekanism.too_heavy",
                        Math.round(mass),
                        Math.round(effectiveMaxMass)
                ).withColor(0xFF5A4A),
                true
        );
        Vec3 dir = player.getLookAngle();
        PacketDistributor.sendToPlayersTrackingEntityAndSelf(
                player,
                new GloveBurstPacket(
                        player.getId(),
                        EnergyGloveClientState.BURST_OVERLOAD,
                        targetPos.x, targetPos.y, targetPos.z,
                        (float) dir.x, (float) dir.y, (float) dir.z,
                        player.getX(), player.getEyeY(), player.getZ()
                )
        );
    }

    public static void sendPlayerHoldUpdate(Player holder, ServerPlayer target,
                                            double targetX, double targetY, double targetZ,
                                            double maxSpeed, float smoothing) {
        if (holder.level().isClientSide()) {
            return;
        }
        HOLDER_TO_TARGET_PLAYER.put(holder.getUUID(), target.getUUID());
        resetAntiFlyCounters(target);
        if (target.connection != null) {
            PacketDistributor.sendToPlayer(
                    target,
                    new GlovePlayerHoldPacket(true, targetX, targetY, targetZ, maxSpeed, smoothing)
            );
        }
    }

    public static void releaseHeldPlayer(Player holder, @Nullable ServerPlayer explicitTarget) {
        if (holder.level().isClientSide()) {
            return;
        }
        UUID trackedTargetId = HOLDER_TO_TARGET_PLAYER.remove(holder.getUUID());
        ServerPlayer target = explicitTarget;
        if (target == null && trackedTargetId != null && holder.level() instanceof ServerLevel serverLevel) {
            MinecraftServer server = serverLevel.getServer();
            target = server.getPlayerList().getPlayer(trackedTargetId);
        }
        if (target != null && !HOLDER_TO_TARGET_PLAYER.containsValue(target.getUUID())) {
            target.setNoGravity(false);
            resetAntiFlyCounters(target);
            if (target.connection != null) {
                PacketDistributor.sendToPlayer(
                        target,
                        new GlovePlayerHoldPacket(false, 0.0, 0.0, 0.0, 0.0, 0.0f)
                );
            }
        }
    }

    public static void resetAntiFlyCounters(ServerPlayer target) {
        ServerGamePacketListenerImpl conn = target.connection;
        if (conn == null) {
            return;
        }
        if (!antiFlyFieldsResolved) {
            antiFlyFieldsResolved = true;
            try {
                Field f1 = ServerGamePacketListenerImpl.class.getDeclaredField("aboveGroundTickCount");
                f1.setAccessible(true);
                aboveGroundTickCountField = f1;
            } catch (Throwable ignored) {
            }
            try {
                Field f2 = ServerGamePacketListenerImpl.class.getDeclaredField("clientIsFloating");
                f2.setAccessible(true);
                clientIsFloatingField = f2;
            } catch (Throwable ignored) {
            }
        }
        try {
            if (aboveGroundTickCountField != null) {
                aboveGroundTickCountField.setInt(conn, 0);
            }
            if (clientIsFloatingField != null) {
                clientIsFloatingField.setBoolean(conn, false);
            }
        } catch (Throwable ignored) {
        }
    }

    public static SyncedGrab resolveActiveGrab(Player player) {
        ItemStack main = player.getMainHandItem();
        if (main.getItem() instanceof EnergyGlove) {
            int id = readGrabbedEntityId(main);
            UUID subId = readGrabbedSubLevelId(main);
            if (id > 0 || subId != null) {
                return new SyncedGrab(id, subId, true, computeHeldLoadRatio(player, id, subId));
            }
        }
        ItemStack off = player.getOffhandItem();
        if (off.getItem() instanceof EnergyGlove) {
            int id = readGrabbedEntityId(off);
            UUID subId = readGrabbedSubLevelId(off);
            if (id > 0 || subId != null) {
                return new SyncedGrab(id, subId, false, computeHeldLoadRatio(player, id, subId));
            }
        }
        return new SyncedGrab(-1, null, true, 0.0f);
    }

    private static float computeHeldLoadRatio(Player player, int entityId, @Nullable UUID subLevelId) {
        if (subLevelId != null && player.level() instanceof ServerLevel serverLevel) {
            double mass = SableGloveCompat.getSubLevelMass(serverLevel, subLevelId);
            if (mass >= 0.0) {
                Vec3 center = SableGloveCompat.getSubLevelWorldCenter(serverLevel, subLevelId, 1.0f);
                double dist = center != null ? player.getEyePosition().distanceTo(center) : 1.0;
                return EnergyGloveMass.computeLoadRatio(mass, dist);
            }
            return 0.0f;
        }
        if (entityId > 0) {
            Entity entity = player.level().getEntity(entityId);
            if (entity != null) {
                Vec3 center = entity.position().add(0.0, entity.getBbHeight() * 0.5, 0.0);
                double dist = player.getEyePosition().distanceTo(center);
                return EnergyGloveMass.computeLoadRatio(EnergyGloveMass.estimateEntityMass(entity), dist);
            }
        }
        return 0.0f;
    }

    public static int readGrabbedEntityId(ItemStack stack) {
        CustomData customData = stack.get(DataComponents.CUSTOM_DATA);
        if (customData == null || customData.isEmpty()) {
            return -1;
        }
        CompoundTag tag = customData.copyTag();
        return tag.contains("grabbedEntity") ? tag.getInt("grabbedEntity") : -1;
    }

    @Nullable
    public static UUID readGrabbedSubLevelId(ItemStack stack) {
        CustomData customData = stack.get(DataComponents.CUSTOM_DATA);
        if (customData == null || customData.isEmpty()) {
            return null;
        }
        CompoundTag tag = customData.copyTag();
        return tag.hasUUID(GRABBED_SUBLEVEL_TAG) ? tag.getUUID(GRABBED_SUBLEVEL_TAG) : null;
    }

    public record GloveGrabSyncPacket(int playerId, int grabbedEntityId, @Nullable UUID grabbedSubLevelId, boolean mainHand, float loadRatio)
            implements CustomPacketPayload {
        public static final ResourceLocation ID =
                ResourceLocation.fromNamespaceAndPath(Moremekanism.MODID, "glove_grab_sync");
        public static final Type<GloveGrabSyncPacket> TYPE = new Type<>(ID);

        public static final StreamCodec<FriendlyByteBuf, GloveGrabSyncPacket> STREAM_CODEC = new StreamCodec<>() {
            @Override
            public @NotNull GloveGrabSyncPacket decode(@NotNull FriendlyByteBuf buf) {
                int playerId = buf.readVarInt();
                int entityId = buf.readVarInt();
                UUID subId = buf.readBoolean() ? buf.readUUID() : null;
                boolean mainHand = buf.readBoolean();
                float loadRatio = buf.readFloat();
                return new GloveGrabSyncPacket(playerId, entityId, subId, mainHand, loadRatio);
            }

            @Override
            public void encode(@NotNull FriendlyByteBuf buf, @NotNull GloveGrabSyncPacket packet) {
                buf.writeVarInt(packet.playerId);
                buf.writeVarInt(packet.grabbedEntityId);
                if (packet.grabbedSubLevelId != null) {
                    buf.writeBoolean(true);
                    buf.writeUUID(packet.grabbedSubLevelId);
                } else {
                    buf.writeBoolean(false);
                }
                buf.writeBoolean(packet.mainHand);
                buf.writeFloat(packet.loadRatio);
            }
        };

        @Override
        public @NotNull Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    public record GloveBurstPacket(int playerId, byte burstType,
                                   double x, double y, double z,
                                   float dirX, float dirY, float dirZ,
                                   double auxX, double auxY, double auxZ) implements CustomPacketPayload {
        public static final ResourceLocation ID =
                ResourceLocation.fromNamespaceAndPath(Moremekanism.MODID, "glove_burst");
        public static final Type<GloveBurstPacket> TYPE = new Type<>(ID);

        public static final StreamCodec<FriendlyByteBuf, GloveBurstPacket> STREAM_CODEC = new StreamCodec<>() {
            @Override
            public @NotNull GloveBurstPacket decode(@NotNull FriendlyByteBuf buf) {
                return new GloveBurstPacket(
                        buf.readVarInt(),
                        buf.readByte(),
                        buf.readDouble(), buf.readDouble(), buf.readDouble(),
                        buf.readFloat(), buf.readFloat(), buf.readFloat(),
                        buf.readDouble(), buf.readDouble(), buf.readDouble()
                );
            }

            @Override
            public void encode(@NotNull FriendlyByteBuf buf, @NotNull GloveBurstPacket packet) {
                buf.writeVarInt(packet.playerId);
                buf.writeByte(packet.burstType);
                buf.writeDouble(packet.x);
                buf.writeDouble(packet.y);
                buf.writeDouble(packet.z);
                buf.writeFloat(packet.dirX);
                buf.writeFloat(packet.dirY);
                buf.writeFloat(packet.dirZ);
                buf.writeDouble(packet.auxX);
                buf.writeDouble(packet.auxY);
                buf.writeDouble(packet.auxZ);
            }
        };

        @Override
        public @NotNull Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    public record GlovePlayerHoldPacket(boolean held, double targetX, double targetY, double targetZ,
                                        double maxSpeed, float smoothing) implements CustomPacketPayload {
        public static final ResourceLocation ID =
                ResourceLocation.fromNamespaceAndPath(Moremekanism.MODID, "glove_player_hold");
        public static final Type<GlovePlayerHoldPacket> TYPE = new Type<>(ID);

        public static final StreamCodec<FriendlyByteBuf, GlovePlayerHoldPacket> STREAM_CODEC = new StreamCodec<>() {
            @Override
            public @NotNull GlovePlayerHoldPacket decode(@NotNull FriendlyByteBuf buf) {
                boolean held = buf.readBoolean();
                if (!held) {
                    return new GlovePlayerHoldPacket(false, 0.0, 0.0, 0.0, 0.0, 0.0f);
                }
                return new GlovePlayerHoldPacket(
                        true,
                        buf.readDouble(), buf.readDouble(), buf.readDouble(),
                        buf.readDouble(), buf.readFloat()
                );
            }

            @Override
            public void encode(@NotNull FriendlyByteBuf buf, @NotNull GlovePlayerHoldPacket packet) {
                buf.writeBoolean(packet.held);
                if (packet.held) {
                    buf.writeDouble(packet.targetX);
                    buf.writeDouble(packet.targetY);
                    buf.writeDouble(packet.targetZ);
                    buf.writeDouble(packet.maxSpeed);
                    buf.writeFloat(packet.smoothing);
                }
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
                    GloveGrabSyncPacket.TYPE,
                    GloveGrabSyncPacket.STREAM_CODEC,
                    (packet, context) -> context.enqueueWork(() ->
                            EnergyGloveClientState.onGrabSync(
                                    packet.playerId(),
                                    packet.grabbedEntityId(),
                                    packet.grabbedSubLevelId(),
                                    packet.mainHand(),
                                    packet.loadRatio()
                            )
                    )
            );

            registrar.playToClient(
                    GloveBurstPacket.TYPE,
                    GloveBurstPacket.STREAM_CODEC,
                    (packet, context) -> context.enqueueWork(() ->
                            EnergyGloveClientState.onBurst(
                                    packet.playerId(),
                                    packet.burstType(),
                                    packet.x(), packet.y(), packet.z(),
                                    packet.dirX(), packet.dirY(), packet.dirZ(),
                                    packet.auxX(), packet.auxY(), packet.auxZ()
                            )
                    )
            );

            registrar.playToClient(
                    GlovePlayerHoldPacket.TYPE,
                    GlovePlayerHoldPacket.STREAM_CODEC,
                    (packet, context) -> context.enqueueWork(() ->
                            EnergyGloveClientState.onLocalPlayerHoldSync(
                                    packet.held(),
                                    packet.targetX(), packet.targetY(), packet.targetZ(),
                                    packet.maxSpeed(), packet.smoothing()
                            )
                    )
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

            SyncedGrab current = resolveActiveGrab(player);

            // If this player was holding another player and switched hotbar slot / dropped glove / released, free target
            UUID heldTargetUuid = HOLDER_TO_TARGET_PLAYER.get(player.getUUID());
            if (heldTargetUuid != null) {
                Entity currentTarget = current.entityId > 0 ? player.level().getEntity(current.entityId) : null;
                if (!(currentTarget instanceof ServerPlayer sp) || !sp.getUUID().equals(heldTargetUuid) || !player.isAlive()) {
                    releaseHeldPlayer(player, null);
                }
            }

            SyncedGrab prev = SERVER_CACHE.get(player.getUUID());
            if (prev == null
                    || prev.entityId != current.entityId
                    || !Objects.equals(prev.subLevelId, current.subLevelId)
                    || prev.mainHand != current.mainHand
                    || Math.abs(prev.loadRatio - current.loadRatio) >= 0.03f) {
                SERVER_CACHE.put(player.getUUID(), current);
                PacketDistributor.sendToPlayersTrackingEntityAndSelf(
                        player,
                        new GloveGrabSyncPacket(player.getId(), current.entityId, current.subLevelId, current.mainHand, current.loadRatio)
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
            SyncedGrab current = resolveActiveGrab(target);
            if (current.isHoldingAnything()) {
                PacketDistributor.sendToPlayer(
                        tracker,
                        new GloveGrabSyncPacket(target.getId(), current.entityId, current.subLevelId, current.mainHand, current.loadRatio)
                );
            }
        }

        @SubscribeEvent
        public static void onPlayerLoggedOut(PlayerEvent.PlayerLoggedOutEvent event) {
            Player player = event.getEntity();
            SERVER_CACHE.remove(player.getUUID());
            releaseHeldPlayer(player, null);
            HOLDER_TO_TARGET_PLAYER.values().removeIf(uuid -> uuid.equals(player.getUUID()));
        }
    }
}
