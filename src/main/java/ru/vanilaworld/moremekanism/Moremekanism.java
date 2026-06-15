package ru.vanilaworld.moremekanism;

import com.mojang.logging.LogUtils;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.config.ModConfig;
import net.neoforged.fml.event.lifecycle.FMLCommonSetupEvent;
import net.neoforged.neoforge.common.NeoForge;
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
}