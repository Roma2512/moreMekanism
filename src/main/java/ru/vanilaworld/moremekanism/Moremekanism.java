package ru.vanilaworld.moremekanism;

import com.mojang.logging.LogUtils;
import net.minecraft.client.Minecraft;
import net.minecraft.world.item.CreativeModeTabs;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.config.ModConfig;
import net.neoforged.fml.event.lifecycle.FMLClientSetupEvent;
import net.neoforged.fml.event.lifecycle.FMLCommonSetupEvent;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.BuildCreativeModeTabContentsEvent;
import net.neoforged.neoforge.event.server.ServerStartingEvent;
import ru.vanilaworld.moremekanism.registration.Blocks;
import ru.vanilaworld.moremekanism.registration.Items;
import ru.vanilaworld.moremekanism.registration.CreativeTab;
import org.slf4j.Logger;

@Mod(Moremekanism.MODID)
public class Moremekanism {
    public static final String MODID = "moremekanism";
    private static final Logger LOGGER = LogUtils.getLogger();

    public Moremekanism(IEventBus modEventBus, ModContainer modContainer) {
        modEventBus.addListener(this::commonSetup);

        // Регистрируем все DeferredRegister
        Blocks.BLOCKS.register(modEventBus);
        Items.ITEMS.register(modEventBus);
        CreativeTab.CREATIVE_MODE_TABS.register(modEventBus);

        NeoForge.EVENT_BUS.register(this);
        modEventBus.addListener(this::addCreative);

        modContainer.registerConfig(ModConfig.Type.COMMON, Config.SPEC);
    }

    private void commonSetup(final FMLCommonSetupEvent event) {
        LOGGER.info(Config.magicNumberIntroduction + Config.magicNumber);
    }

    private void addCreative(BuildCreativeModeTabContentsEvent event) {
        // Можно добавлять в ванильные вкладки
        if (event.getTabKey() == CreativeModeTabs.BUILDING_BLOCKS) {
            event.accept(Blocks.EXAMPLE_BLOCK.get());
        }
        if (event.getTabKey() == CreativeModeTabs.INGREDIENTS) {
            event.accept(Items.SIMPLE_ITEM.get());
        }
    }

    @SubscribeEvent
    public void onServerStarting(ServerStartingEvent event) {
        LOGGER.info("HELLO from server starting");
    }
}