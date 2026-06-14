package ru.vanilaworld.moremekanism.events;

import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.player.Player;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import ru.vanilaworld.moremekanism.Moremekanism;
import ru.vanilaworld.moremekanism.items.EnergyGlove;

@EventBusSubscriber(modid = Moremekanism.MODID, value = Dist.CLIENT)
public class ModEvents {

    @SubscribeEvent
    public static void onMouseScroll(MouseScrollEvent event) {
        Player player = Minecraft.getInstance().player;
        if (player != null) {
            double delta = event.getYOffset();

            // Проверяем предмет в руке
            if (player.getMainHandItem().getItem() instanceof EnergyGlove glove) {
                glove.changeDistance(player, delta);
            } else if (player.getOffhandItem().getItem() instanceof EnergyGlove glove) {
                glove.changeDistance(player, delta);
            }
        }
    }
}