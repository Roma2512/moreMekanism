package ru.vanilaworld.moremekanism.armor;

import com.mojang.blaze3d.platform.InputConstants;
import mekanism.api.energy.IEnergyContainer;
import mekanism.api.text.EnumColor;
import mekanism.common.MekanismLang;
import mekanism.common.config.MekanismConfig;
import mekanism.common.item.gear.ItemSpecialArmor;
import mekanism.common.item.interfaces.IHasConditionalAttributes;
import mekanism.common.util.StorageUtils;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.model.HumanoidModel;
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
import net.neoforged.api.distmarker.OnlyIn;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RegisterGuiLayersEvent;
import net.neoforged.neoforge.client.event.RegisterKeyMappingsEvent;
import net.neoforged.neoforge.client.gui.VanillaGuiLayers;
import net.neoforged.neoforge.client.settings.KeyConflictContext;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import org.jetbrains.annotations.NotNull;
import org.lwjgl.glfw.GLFW;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

public class AntigravityJetpack extends ItemSpecialArmor {

    // Хранение состояния игроков
    private static final Map<UUID, Boolean> CREATIVE_MODE = new ConcurrentHashMap<>();
    private static final Map<UUID, Boolean> W_KEY_STATE = new ConcurrentHashMap<>();

    // Клавиша для переключения режима
    public static KeyMapping switchModeKey = new KeyMapping(
            "key.moremekanism.switch_mode",
            KeyConflictContext.IN_GAME,
            InputConstants.Type.KEYSYM,
            GLFW.GLFW_KEY_RIGHT_ALT,
            "key.category.moremekanism"
    );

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

    private static boolean isCreativeMode(Player player) {
        return CREATIVE_MODE.getOrDefault(player.getUUID(), false);
    }

    private static void setCreativeMode(Player player, boolean mode) {
        if (mode) {
            CREATIVE_MODE.put(player.getUUID(), true);
        } else {
            CREATIVE_MODE.remove(player.getUUID());
        }
    }

    private static boolean isWPressed(Player player) {
        return W_KEY_STATE.getOrDefault(player.getUUID(), false);
    }

    private static boolean hasJetpack(Player player) {
        ItemStack chestplate = player.getInventory().getArmor(2);
        return chestplate.getItem() instanceof AntigravityJetpack;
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
                if (!isCreativeMode(player)) {
                    handleElytraFlight(player);
                    return true;
                }
            }
        }
        return false;
    }


    @EventBusSubscriber(modid = "moremekanism")
    public static class PlayerTickHandler {
        @SubscribeEvent
        public static void onPlayerTick(PlayerTickEvent.Post event) {
            if (event.getEntity() instanceof Player player){
                if (isCreativeMode(player) && hasJetpack(player)) {
                    player.getAbilities().mayfly = true;
                    player.onUpdateAbilities();
                    if (player.getAbilities().flying){
                        IEnergyContainer energy = StorageUtils.getEnergyContainer(player.getInventory().armor.get(2), 0);
                        energy.setEnergy(energy.getEnergy() - 10000);
                    }
                } else{
                    if (!player.isCreative() && !player.isSpectator()) {
                        player.getAbilities().mayfly = false;
                        player.getAbilities().flying = false;
                        player.onUpdateAbilities();
                    }
                }
            }
        }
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

        public WKeyPacket(boolean pressed) { this.pressed = pressed; }

        public static final StreamCodec<FriendlyByteBuf, WKeyPacket> STREAM_CODEC = new StreamCodec<>() {
            @Override
            public WKeyPacket decode(FriendlyByteBuf buf) { return new WKeyPacket(buf.readBoolean()); }
            @Override
            public void encode(FriendlyByteBuf buf, WKeyPacket packet) { buf.writeBoolean(packet.pressed); }
        };

        @Override
        public Type<? extends CustomPacketPayload> type() { return TYPE; }
    }

    // ==================== ПАКЕТ ДЛЯ ПЕРЕКЛЮЧЕНИЯ РЕЖИМА ====================
    public static class ModeSwitchPacket implements CustomPacketPayload {
        public static final ResourceLocation ID = ResourceLocation.fromNamespaceAndPath("moremekanism", "mode_switch");
        public static final Type<ModeSwitchPacket> TYPE = new Type<>(ID);

        public static final StreamCodec<FriendlyByteBuf, ModeSwitchPacket> STREAM_CODEC = new StreamCodec<>() {
            @Override
            public ModeSwitchPacket decode(FriendlyByteBuf buf) { return new ModeSwitchPacket(); }
            @Override
            public void encode(FriendlyByteBuf buf, ModeSwitchPacket packet) {}
        };

        @Override
        public Type<? extends CustomPacketPayload> type() { return TYPE; }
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
                            boolean newMode = !isCreativeMode(player);
                            setCreativeMode(player, newMode);
                        }
                    })
            );
        }
    }

    // ==================== РЕГИСТРАЦИЯ КЛАВИШИ (КЛИЕНТ) ====================
    @EventBusSubscriber(modid = "moremekanism", value = Dist.CLIENT)
    public static class KeyBindingRegistration {
        @SubscribeEvent
        public static void registerKeys(RegisterKeyMappingsEvent event) {
            event.register(switchModeKey);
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

                        // Получаем размеры экрана
                        int screenWidth = mc.getWindow().getGuiScaledWidth();
                        int screenHeight = mc.getWindow().getGuiScaledHeight();

                        // Позиция справа от хотбара (хотбар обычно 182px шириной, центр экрана)
                        int hotbarWidth = 182;
                        int hotbarX = (screenWidth - hotbarWidth) / 2;
                        int textX = hotbarX + hotbarWidth + 8; // Справа от хотбара с отступом 8px
                        int textY = screenHeight - 25; // На уровне хотбара

                        // Получаем локализованное название режима
                        Component modeText;
                        if (isCreativeMode(player)) {
                            modeText = Component.translatable("jetpack.mode.moremekanism.creative");
                        } else {
                            modeText = Component.translatable("jetpack.mode.moremekanism.elytra");
                        }

                        // Полный текст с иконкой
                        Component displayText = Component.translatable("jetpack.mode.moremekanism.display", modeText);

                        // Рисуем фон (полупрозрачный чёрный прямоугольник)
                        int textWidth = mc.font.width(displayText);
                        guiGraphics.fill(textX - 4, textY - 2, textX + textWidth + 4, textY + mc.font.lineHeight + 2, 0x80000000);

                        // Рисуем текст с цветом в зависимости от режима
                        int color = isCreativeMode(player) ? 0x55FF55 : 0xFFFF55; // Зелёный или жёлтый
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
            if (Minecraft.getInstance().player != null) {
                boolean switchPressed = switchModeKey.isDown();
                if (switchPressed && !lastSwitchState) {
                    PacketDistributor.sendToServer(new ModeSwitchPacket());
                }
                lastSwitchState = switchPressed;
            }
        }
    }
}