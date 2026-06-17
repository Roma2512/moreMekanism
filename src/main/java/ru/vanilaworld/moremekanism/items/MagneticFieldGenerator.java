package ru.vanilaworld.moremekanism.items;

import mekanism.api.energy.IEnergyContainer;
import mekanism.api.radiation.IRadiationManager;
import mekanism.api.radiation.capability.IRadiationEntity;
import mekanism.common.capabilities.Capabilities;
import mekanism.common.capabilities.radiation.item.RadiationShieldingHandler;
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

public class MagneticFieldGenerator extends ItemEnergized {

    private static final String ACTIVE_TAG = "active";
    private double radiation;

    public MagneticFieldGenerator(Properties properties) {
        super(properties);
    }

    @Override
    public Component getName(ItemStack stack) {
        return Component.translatable("item.moremekanism.magnetic_field_generator").withColor(0x5efcb6);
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
            CustomData customData = stack.get(DataComponents.CUSTOM_DATA);
            if (customData != null) {
                CompoundTag tag = customData.copyTag();
                boolean isActive = tag.getBoolean(ACTIVE_TAG);

                if (isActive) {
                    IEnergyContainer energyContainer = StorageUtils.getEnergyContainer(stack, 0);
                    energyContainer.setEnergy(energyContainer.getEnergy() - 1000);
                    IRadiationEntity rad = entity.getCapability(Capabilities.RADIATION_ENTITY);
                    if (rad != null) {rad.set(radiation);rad.update();}
                    if (energyContainer.getEnergy() <= 0) {
                        tag.putBoolean(ACTIVE_TAG, false);
                        stack.set(DataComponents.CUSTOM_DATA, CustomData.of(tag));
                    }
                } else {
                    IRadiationEntity rad = player.getCapability(Capabilities.RADIATION_ENTITY);
                    if (rad != null)
                        radiation = rad.getRadiation();
                }
            }
        }
    }

    @EventBusSubscriber(modid = Moremekanism.MODID, value = Dist.CLIENT)
    public static class ClientSetup {

        @SubscribeEvent
        public static void onClientSetup(FMLClientSetupEvent event) {
            event.enqueueWork(() -> {
                ItemProperties.register(Items.MAGNETIC_FIELD_GENERATOR.get(),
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