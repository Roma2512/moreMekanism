package ru.vanilaworld.moremekanism;

import com.mojang.logging.LogUtils;
import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.config.ModConfig;
import net.neoforged.fml.event.lifecycle.FMLCommonSetupEvent;
import net.neoforged.neoforge.client.event.InputEvent;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.server.ServerStartingEvent;
import ru.vanilaworld.moremekanism.items.EnergyGlove;
import ru.vanilaworld.moremekanism.registration.Blocks;
import ru.vanilaworld.moremekanism.registration.CreativeTab;
import ru.vanilaworld.moremekanism.registration.Items;
import org.slf4j.Logger;

@Mod(Moremekanism.MODID)
public class Moremekanism {
    public static final String MODID = "moremekanism";
    private static final Logger LOGGER = LogUtils.getLogger();

    public Moremekanism(IEventBus modEventBus, ModContainer modContainer) {
        modEventBus.addListener(this::commonSetup);

        Blocks.BLOCKS.register(modEventBus);
        Items.ITEMS.register(modEventBus);
        Items.ITEMS_MM.register(modEventBus);
        CreativeTab.CREATIVE_MODE_TABS.register(modEventBus);

        NeoForge.EVENT_BUS.register(this);

        modContainer.registerConfig(ModConfig.Type.COMMON, Config.SPEC);
    }

    private void commonSetup(final FMLCommonSetupEvent event) {
        LOGGER.info(Config.magicNumberIntroduction + Config.magicNumber);
    }

    @SubscribeEvent
    public void onServerStarting(ServerStartingEvent event) {
        LOGGER.info("HELLO from server starting");
    }

    @EventBusSubscriber(modid = MODID, value = Dist.CLIENT)
    public static class ClientEvents {

        @SubscribeEvent
        public static void onMouseScroll(InputEvent.MouseScrollingEvent event) {
            Minecraft mc = Minecraft.getInstance();
            Player player = mc.player;

            if (player == null) return;

            ItemStack mainHand = player.getMainHandItem();
            ItemStack offHand = player.getOffhandItem();

            // Проверяем наличие перчатки в любой руке
            EnergyGlove glove = null;
            if (mainHand.getItem() instanceof EnergyGlove g) {
                glove = g;
            } else if (offHand.getItem() instanceof EnergyGlove g) {
                glove = g;
            }

            if (glove != null) {
                // Отменяем смену слота
                event.setCanceled(true);

                // Меняем дистанцию
                double delta = event.getScrollDeltaY();
                glove.changeDistance(player, delta);
            }
        }
    }
}