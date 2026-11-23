package ru.vanilaworld.moremekanism.armor;

import mekanism.api.energy.IEnergyContainer;
import mekanism.common.config.MekanismConfig;
import mekanism.common.item.gear.ItemSpecialArmor;
import mekanism.common.util.StorageUtils;
import net.minecraft.client.Minecraft;
import net.minecraft.core.Holder;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.*;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RegisterGuiLayersEvent;
import net.neoforged.neoforge.client.event.RegisterKeyMappingsEvent;
import net.neoforged.neoforge.client.gui.VanillaGuiLayers;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import org.jetbrains.annotations.NotNull;
import ru.vanilaworld.moremekanism.Keybinds;
import ru.vanilaworld.moremekanism.jetpack.AntigravityJetpackNetwork;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

public class AntigravityJetpack extends ItemSpecialArmor {

    // Хранение состояния игроков
    private static final Map<UUID, Boolean> W_KEY_STATE = new ConcurrentHashMap<>();
    private static final Map<UUID, Boolean> JETPACK_EQUIPPED = new ConcurrentHashMap<>();

    public AntigravityJetpack(Holder<ArmorMaterial> material, Type type, Properties properties) {
        super(material, type, properties);
    }

    @Override
    public void appendHoverText(@NotNull ItemStack stack, @NotNull Item.TooltipContext context, @NotNull List<Component> tooltip, @NotNull TooltipFlag flag) {
        StorageUtils.addStoredEnergy(stack, tooltip, true);
    }

    @Override
    public boolean isBarVisible(@NotNull ItemStack stack) {
        return true;
    }

    @Override
    public int getBarWidth(@NotNull ItemStack stack) {
        return StorageUtils.getEnergyBarWidth(stack);
    }

    @Override
    public int getBarColor(@NotNull ItemStack stack) {
        return MekanismConfig.client.energyColor.get();
    }

    private static boolean isWPressed(Player player) {
        return W_KEY_STATE.getOrDefault(player.getUUID(), false);
    }

    public static boolean isWPressedServer(Player player) {
        return isWPressed(player);
    }

    private static boolean hasJetpack(Player player) {
        ItemStack chestplate = player.getInventory().getArmor(EquipmentSlot.CHEST.getIndex());
        return chestplate.getItem() instanceof AntigravityJetpack;
    }

    private static IEnergyContainer getJetpackEnergy(Player player) {
        ItemStack chestplate = player.getInventory().getArmor(EquipmentSlot.CHEST.getIndex());
        if (chestplate.getItem() instanceof AntigravityJetpack) {
            return StorageUtils.getEnergyContainer(chestplate, 0);
        }
        return null;
    }

    @Override
    public boolean canElytraFly(ItemStack stack, LivingEntity entity) {
        IEnergyContainer energy = StorageUtils.getEnergyContainer(stack, 0);
        return energy != null && energy.getEnergy() > 0;
    }

    @Override
    public boolean elytraFlightTick(ItemStack stack, LivingEntity entity, int flightTicks) {
        IEnergyContainer energy = StorageUtils.getEnergyContainer(stack, 0);

        if (energy != null && energy.getEnergy() > 0) {
            energy.setEnergy(energy.getEnergy() - 10000);

            if (entity instanceof Player player) {
                if (!player.getAbilities().mayfly) {
                    handleElytraFlight(player);
                    return true;
                }
            }
        }
        return false;
    }

    private static void handleElytraFlight(Player player) {
        if (!hasJetpack(player)) return;

        boolean wPressed = isWPressed(player);
        if (wPressed) {
            Vec3 lookAngle = player.getLookAngle();
            Vec3 curVel = player.getDeltaMovement();
            double speedBoost = (5 - (Math.abs(curVel.x) + Math.abs(curVel.y) + Math.abs(curVel.z))) * 0.01;

            Vec3 newVelocity = curVel.add(
                    lookAngle.x * speedBoost,
                    lookAngle.y * speedBoost,
                    lookAngle.z * speedBoost
            );

            player.setDeltaMovement(newVelocity);
            player.hurtMarked = true;
        }
    }

    @Override
    public boolean isDamageable(ItemStack stack) {
        return false;
    }

    // ==================== ПАКЕТ ДЛЯ КЛАВИШИ W ====================
    public static class WKeyPacket implements CustomPacketPayload {
        public static final ResourceLocation ID = ResourceLocation.fromNamespaceAndPath("moremekanism", "w_key");
        public static final Type<WKeyPacket> TYPE = new Type<>(ID);

        private final boolean pressed;

        public WKeyPacket(boolean pressed) {
            this.pressed = pressed;
        }

        public static final StreamCodec<FriendlyByteBuf, WKeyPacket> STREAM_CODEC = new StreamCodec<>() {
            @Override
            public WKeyPacket decode(FriendlyByteBuf buf) {
                return new WKeyPacket(buf.readBoolean());
            }

            @Override
            public void encode(FriendlyByteBuf buf, WKeyPacket packet) {
                buf.writeBoolean(packet.pressed);
            }
        };

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    // ==================== ПАКЕТ ДЛЯ ПЕРЕКЛЮЧЕНИЯ РЕЖИМА ====================
    public static class ModeSwitchPacket implements CustomPacketPayload {
        public static final ResourceLocation ID = ResourceLocation.fromNamespaceAndPath("moremekanism", "mode_switch");
        public static final Type<ModeSwitchPacket> TYPE = new Type<>(ID);

        public static final StreamCodec<FriendlyByteBuf, ModeSwitchPacket> STREAM_CODEC = new StreamCodec<>() {
            @Override
            public ModeSwitchPacket decode(FriendlyByteBuf buf) {
                return new ModeSwitchPacket();
            }

            @Override
            public void encode(FriendlyByteBuf buf, ModeSwitchPacket packet) {
            }
        };

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    // ==================== РЕГИСТРАЦИЯ ПАКЕТОВ ====================
    @EventBusSubscriber(modid = "moremekanism")
    public static class NetworkRegistration {
        @SubscribeEvent
        public static void register(RegisterPayloadHandlersEvent event) {
            final var registrar = event.registrar("moremekanism");

            registrar.playToServer(WKeyPacket.TYPE, WKeyPacket.STREAM_CODEC, (packet, context) ->
                    context.enqueueWork(() -> {
                        Player player = context.player();
                        if (player != null && hasJetpack(player)) {
                            if (packet.pressed) {
                                W_KEY_STATE.put(player.getUUID(), true);
                            } else {
                                W_KEY_STATE.remove(player.getUUID());
                            }
                        }
                    })
            );

            registrar.playToServer(ModeSwitchPacket.TYPE, ModeSwitchPacket.STREAM_CODEC, (packet, context) ->
                    context.enqueueWork(() -> {
                        Player player = context.player();
                        if (player != null && hasJetpack(player)) {
                            player.getAbilities().mayfly = !player.getAbilities().mayfly;
                            player.onUpdateAbilities();
                            AntigravityJetpackNetwork.notifyModeSwitch(player, player.getAbilities().mayfly);
                        }
                    })
            );
        }
    }

    // ==================== HUD ОТОБРАЖЕНИЕ РЕЖИМА ====================
    @EventBusSubscriber(modid = "moremekanism", value = Dist.CLIENT)
    public static class HudDisplay {
        @SubscribeEvent
        public static void onGuiRender(RegisterGuiLayersEvent event) {
            event.registerBelow(VanillaGuiLayers.HOTBAR,
                    ResourceLocation.fromNamespaceAndPath("moremekanism", "jetpack_mode"),
                    (guiGraphics, deltaTracker) -> {
                        Minecraft mc = Minecraft.getInstance();
                        if (mc.player == null) return;

                        Player player = mc.player;
                        if (!hasJetpack(player)) return;

                        int screenWidth = mc.getWindow().getGuiScaledWidth();
                        int screenHeight = mc.getWindow().getGuiScaledHeight();

                        int hotbarWidth = 182;
                        int hotbarX = (screenWidth - hotbarWidth) / 2;
                        int textX = hotbarX + hotbarWidth + 8;
                        int textY = screenHeight - 25;

                        Component modeText;
                        if (player.getAbilities().mayfly) {
                            modeText = Component.translatable("jetpack.mode.moremekanism.creative");
                        } else {
                            modeText = Component.translatable("jetpack.mode.moremekanism.elytra");
                        }

                        Component displayText = Component.translatable("jetpack.mode.moremekanism.display", modeText);

                        int textWidth = mc.font.width(displayText);
                        guiGraphics.fill(textX - 4, textY - 2, textX + textWidth + 4, textY + mc.font.lineHeight + 2, 0x80000000);

                        int color = player.getAbilities().mayfly ? 0x55FF55 : 0xFFFF55;
                        guiGraphics.drawString(mc.font, displayText, textX, textY, color, true);
                    }
            );
        }
    }

    // ==================== КЛИЕНТСКИЙ ОБРАБОТЧИК ====================
    @EventBusSubscriber(modid = "moremekanism", value = Dist.CLIENT)
    public static class ClientHandler {
        private static boolean lastWState = false;
        private static boolean lastSwitchState = false;

        @SubscribeEvent
        public static void onClientTick(PlayerTickEvent.Pre event) {
            if (!event.getEntity().level().isClientSide()) return;

            Player player = event.getEntity();
            if (!hasJetpack(player)) return;

            // W клавиша для ускорения
            boolean wPressed = Minecraft.getInstance().options.keyUp.isDown();
            if (wPressed != lastWState) {
                lastWState = wPressed;
                PacketDistributor.sendToServer(new WKeyPacket(wPressed));
            }

            // Проверка нажатия клавиши переключения режима
            boolean switchPressed = Keybinds.SWITCH_MODE_KEY.isDown();
            if (switchPressed && !lastSwitchState) {
                PacketDistributor.sendToServer(new ModeSwitchPacket());
            }
            lastSwitchState = switchPressed;
        }
    }

    // ==================== ОСНОВНОЙ ОБРАБОТЧИК СОБЫТИЙ ====================
    @EventBusSubscriber(modid = "moremekanism")
    public static class EventHandler {

        @SubscribeEvent
        public static void onPlayerTick(PlayerTickEvent.Post event) {
            Player player = event.getEntity();
            if (player == null) return;

            UUID playerId = player.getUUID();
            boolean hasJetpack = hasJetpack(player);

            // ========== 1. ОБРАБОТКА СНЯТИЯ БРОНИ ==========
            if (!hasJetpack && player.getAbilities().mayfly) {
                if (JETPACK_EQUIPPED.getOrDefault(playerId, false)) {
                    // Выключаем режим полета
                    player.getAbilities().mayfly = false;
                    player.getAbilities().flying = false;
                    player.onUpdateAbilities();

                    // Очищаем состояния
                    W_KEY_STATE.remove(playerId);
                    JETPACK_EQUIPPED.remove(playerId);
                }
                return;
            }

            // Отмечаем, что джетпак надет
            if (hasJetpack) {
                JETPACK_EQUIPPED.put(playerId, true);
            }

            // ========== 2. ПРОВЕРКА ЭНЕРГИИ ==========
            if (hasJetpack && player.getAbilities().mayfly) {
                IEnergyContainer energy = getJetpackEnergy(player);

                // Если энергии нет - выключаем полет
                if (energy == null || energy.getEnergy() <= 0) {
                    player.getAbilities().mayfly = false;
                    player.getAbilities().flying = false;
                    player.onUpdateAbilities();
                }
            }

            // ========== 3. РАСХОД ЭНЕРГИИ В РЕЖИМЕ ПОЛЕТА ==========
            if (hasJetpack && player.getAbilities().mayfly && player.getAbilities().flying) {
                IEnergyContainer energy = getJetpackEnergy(player);
                if (energy != null && energy.getEnergy() > 0) {
                    energy.setEnergy(energy.getEnergy() - 10000);
                }
            }
        }

        @SubscribeEvent
        public static void onPlayerLoggedOut(PlayerEvent.PlayerLoggedOutEvent event) {
            Player player = event.getEntity();
            if (player != null) {
                UUID playerId = player.getUUID();
                W_KEY_STATE.remove(playerId);
                JETPACK_EQUIPPED.remove(playerId);
            }
        }
    }
}