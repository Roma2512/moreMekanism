package ru.vanilaworld.moremekanism.items;

import mekanism.api.energy.IEnergyContainer;
import mekanism.common.item.ItemEnergized;
import mekanism.common.util.StorageUtils;
import net.minecraft.client.renderer.item.ItemProperties;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.item.FallingBlockEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.level.Level;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.fml.event.lifecycle.FMLClientSetupEvent;
import net.neoforged.neoforge.event.entity.living.LivingIncomingDamageEvent;
import ru.vanilaworld.moremekanism.Moremekanism;
import ru.vanilaworld.moremekanism.registration.Items;

public class EnergyShield extends ItemEnergized {

    private static final String ACTIVE_TAG = "active";
    private static Integer fireTick = 0;

    public EnergyShield(Properties properties) {
        super(properties);
    }

    @Override
    public Component getName(ItemStack stack) {
        return Component.translatable("item.moremekanism.energy_shield").withColor(0x5efcb6);
    }

    @Override
    public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
        ItemStack stack = player.getItemInHand(hand);

        if (!level.isClientSide) {
            CustomData customData = stack.get(DataComponents.CUSTOM_DATA);
            CompoundTag tag;

            if (customData != null) {
                tag = customData.copyTag();
            } else {
                tag = new CompoundTag();
            }

            boolean isActive = tag.getBoolean(ACTIVE_TAG);
            tag.putBoolean(ACTIVE_TAG, !isActive);
            stack.set(DataComponents.CUSTOM_DATA, CustomData.of(tag));
            if (!isActive){ fireTick = player.getRemainingFireTicks(); }
        }

        return InteractionResultHolder.sidedSuccess(stack, level.isClientSide);
    }

    @Override
    public void inventoryTick(ItemStack stack, Level level, net.minecraft.world.entity.Entity entity, int slotId, boolean isSelected) {
        super.inventoryTick(stack, level, entity, slotId, isSelected);

        // Только на сервере
        if (level.isClientSide) return;

        // Только если предмет у игрока
        if (entity instanceof Player player) {

            // Получаем состояние щита
            CustomData customData = stack.get(DataComponents.CUSTOM_DATA);
            if (customData != null) {
                CompoundTag tag = customData.copyTag();
                boolean isActive = tag.getBoolean(ACTIVE_TAG);

                if (isActive) {
                    if (fireTick > 0) fireTick--;
                    IEnergyContainer energyContainer = StorageUtils.getEnergyContainer(stack, 0);
                    energyContainer.setEnergy(energyContainer.getEnergy() - 150000);
                    player.setRemainingFireTicks(fireTick);
                    if (energyContainer.getEnergy() <= 0) {
                        tag.putBoolean(ACTIVE_TAG, false);
                        stack.set(DataComponents.CUSTOM_DATA, CustomData.of(tag));
                    }
                }
            }
        }
    }

    @EventBusSubscriber(modid = Moremekanism.MODID)
    public static class DamageHandler {

        @SubscribeEvent
        public static void onLivingIncomingDamage(LivingIncomingDamageEvent event) {
            if (!(event.getEntity() instanceof Player player)) return;

            ItemStack shieldStack = null;
            for (ItemStack stack : player.getInventory().items) {
                if (stack.getItem() instanceof EnergyShield) {
                    shieldStack = stack;
                    break;
                }
            }

            if (shieldStack == null) return;

            CustomData customData = shieldStack.get(DataComponents.CUSTOM_DATA);
            if (customData == null) return;
            CompoundTag tag = customData.copyTag();
            if (!tag.getBoolean("active")) return;
            if (event.getSource().getEntity() == null) return;
            if (!(event.getSource().getEntity() instanceof FallingBlockEntity)) return;

            if (event.getOriginalAmount() < 10){
                event.setAmount((10-event.getOriginalAmount())/8);
            } else {
                event.setCanceled(true);;
            }
        }
        @SubscribeEvent
        public static void onEntityHurt(LivingIncomingDamageEvent event) {
            if (event.getEntity() instanceof Player player) {
                ItemStack shieldStack = null;
                for (ItemStack stack : player.getInventory().items) {
                    if (stack.getItem() instanceof EnergyShield) {
                        shieldStack = stack;
                        break;
                    }
                }
                if (shieldStack == null) return;
                CustomData customData = shieldStack.get(DataComponents.CUSTOM_DATA);
                if (customData == null) return;
                CompoundTag tag = customData.copyTag();
                if (!tag.getBoolean("active")) return;
                if (fireTick <= 0){
                    player.setRemainingFireTicks(0);
                    event.setCanceled(true);
                }
            }
        }
    }

    @EventBusSubscriber(modid = Moremekanism.MODID, value = Dist.CLIENT)
    public static class ClientSetup {

        @SubscribeEvent
        public static void onClientSetup(FMLClientSetupEvent event) {
            event.enqueueWork(() -> {
                ItemProperties.register(Items.ENERGY_SHIELD.get(),
                        ResourceLocation.fromNamespaceAndPath(Moremekanism.MODID, "active"),
                        (stack, level, entity, seed) -> {
                            CustomData customData = stack.get(DataComponents.CUSTOM_DATA);
                            if (customData != null) {
                                CompoundTag tag = customData.copyTag();
                                return tag.getBoolean(ACTIVE_TAG) ? 1.0F : 0.0F;
                            }
                            return 0.0F;
                        });
            });
        }
    }
}