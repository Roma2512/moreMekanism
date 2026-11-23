package ru.vanilaworld.moremekanism.jetpack;

import mekanism.api.energy.IEnergyContainer;
import mekanism.common.util.StorageUtils;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import org.jetbrains.annotations.NotNull;
import ru.vanilaworld.moremekanism.Moremekanism;
import ru.vanilaworld.moremekanism.armor.AntigravityJetpack;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

public final class AntigravityJetpackNetwork {

    private static final Map<UUID, SyncedState> SERVER_CACHE = new ConcurrentHashMap<>();

    private record SyncedState(boolean hovering, boolean boosting) {}

    private AntigravityJetpackNetwork() {
    }

    public static boolean hasPoweredJetpack(Player player) {
        ItemStack chest = player.getItemBySlot(EquipmentSlot.CHEST);
        if (!(chest.getItem() instanceof AntigravityJetpack)) {
            return false;
        }
        IEnergyContainer energy = StorageUtils.getEnergyContainer(chest, 0);
        return energy == null || energy.getEnergy() > 0;
    }

    public static void notifyModeSwitch(Player player, boolean creativeMode) {
        if (player.level().isClientSide()) {
            return;
        }
        boolean powered = hasPoweredJetpack(player);
        boolean hovering = powered && player.getAbilities().flying;
        boolean boosting = powered && player.isFallFlying() && AntigravityJetpack.isWPressedServer(player);
        byte modeEvent = creativeMode
                ? AntigravityJetpackClientState.MODE_EVENT_CREATIVE
                : AntigravityJetpackClientState.MODE_EVENT_ELYTRA;

        SERVER_CACHE.put(player.getUUID(), new SyncedState(hovering, boosting));
        PacketDistributor.sendToPlayersTrackingEntityAndSelf(
                player,
                new JetpackStateSyncPacket(
                        player.getId(), hovering, boosting, modeEvent,
                        player.getX(), player.getY(), player.getZ()
                )
        );
    }

    public record JetpackStateSyncPacket(int playerId, boolean hovering, boolean boosting, byte modeEvent,
                                         double x, double y, double z) implements CustomPacketPayload {
        public static final ResourceLocation ID =
                ResourceLocation.fromNamespaceAndPath(Moremekanism.MODID, "jetpack_state_sync");
        public static final Type<JetpackStateSyncPacket> TYPE = new Type<>(ID);

        public static final StreamCodec<FriendlyByteBuf, JetpackStateSyncPacket> STREAM_CODEC = new StreamCodec<>() {
            @Override
            public @NotNull JetpackStateSyncPacket decode(@NotNull FriendlyByteBuf buf) {
                return new JetpackStateSyncPacket(
                        buf.readVarInt(),
                        buf.readBoolean(),
                        buf.readBoolean(),
                        buf.readByte(),
                        buf.readDouble(),
                        buf.readDouble(),
                        buf.readDouble()
                );
            }

            @Override
            public void encode(@NotNull FriendlyByteBuf buf, @NotNull JetpackStateSyncPacket packet) {
                buf.writeVarInt(packet.playerId);
                buf.writeBoolean(packet.hovering);
                buf.writeBoolean(packet.boosting);
                buf.writeByte(packet.modeEvent);
                buf.writeDouble(packet.x);
                buf.writeDouble(packet.y);
                buf.writeDouble(packet.z);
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
                    JetpackStateSyncPacket.TYPE,
                    JetpackStateSyncPacket.STREAM_CODEC,
                    (packet, context) -> context.enqueueWork(() ->
                            AntigravityJetpackClientState.onStateSync(
                                    packet.playerId(),
                                    packet.hovering(),
                                    packet.boosting(),
                                    packet.modeEvent(),
                                    packet.x(), packet.y(), packet.z()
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

            boolean powered = hasPoweredJetpack(player);
            boolean hovering = powered && player.getAbilities().flying;
            boolean boosting = powered && player.isFallFlying() && AntigravityJetpack.isWPressedServer(player);

            SyncedState prev = SERVER_CACHE.get(player.getUUID());
            if (prev == null || prev.hovering != hovering || prev.boosting != boosting) {
                SERVER_CACHE.put(player.getUUID(), new SyncedState(hovering, boosting));
                PacketDistributor.sendToPlayersTrackingEntityAndSelf(
                        player,
                        new JetpackStateSyncPacket(
                                player.getId(), hovering, boosting,
                                AntigravityJetpackClientState.MODE_EVENT_NONE,
                                player.getX(), player.getY(), player.getZ()
                        )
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
            boolean powered = hasPoweredJetpack(target);
            boolean hovering = powered && target.getAbilities().flying;
            boolean boosting = powered && target.isFallFlying() && AntigravityJetpack.isWPressedServer(target);
            if (hovering || boosting) {
                PacketDistributor.sendToPlayer(
                        tracker,
                        new JetpackStateSyncPacket(
                                target.getId(), hovering, boosting,
                                AntigravityJetpackClientState.MODE_EVENT_NONE,
                                target.getX(), target.getY(), target.getZ()
                        )
                );
            }
        }

        @SubscribeEvent
        public static void onPlayerLoggedOut(PlayerEvent.PlayerLoggedOutEvent event) {
            SERVER_CACHE.remove(event.getEntity().getUUID());
        }
    }
}
