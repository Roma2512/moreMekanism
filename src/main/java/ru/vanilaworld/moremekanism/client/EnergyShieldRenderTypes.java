package ru.vanilaworld.moremekanism.client;

import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.VertexFormat;
import net.minecraft.Util;
import net.minecraft.client.renderer.RenderStateShard;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.resources.ResourceLocation;
import ru.vanilaworld.moremekanism.Moremekanism;

import java.util.function.Function;

public final class EnergyShieldRenderTypes extends RenderType {

    public static final ResourceLocation HEX_TEXTURE =
            ResourceLocation.fromNamespaceAndPath(Moremekanism.MODID, "textures/effect/energy_shield_hex.png");
    public static final ResourceLocation BAND_TEXTURE =
            ResourceLocation.fromNamespaceAndPath(Moremekanism.MODID, "textures/effect/energy_pixel_band.png");
    public static final ResourceLocation WIND_TEXTURE =
            ResourceLocation.fromNamespaceAndPath(Moremekanism.MODID, "textures/effect/wind_pixel_ribbon.png");
    public static final ResourceLocation NUKE_FIREBALL_TEXTURE =
            ResourceLocation.fromNamespaceAndPath(Moremekanism.MODID, "textures/effect/nuke_fireball_pixel.png");
    public static final ResourceLocation NUKE_CLOUD_TEXTURE =
            ResourceLocation.fromNamespaceAndPath(Moremekanism.MODID, "textures/effect/nuke_cloud_pixel.png");
    public static final ResourceLocation NUKE_SHOCKWAVE_TEXTURE =
            ResourceLocation.fromNamespaceAndPath(Moremekanism.MODID, "textures/effect/nuke_shockwave_pixel.png");

    private EnergyShieldRenderTypes(String name, VertexFormat format, VertexFormat.Mode mode,
                                    int bufferSize, boolean affectsCrumbling, boolean sortOnUpload,
                                    Runnable setupState, Runnable clearState) {
        super(name, format, mode, bufferSize, affectsCrumbling, sortOnUpload, setupState, clearState);
    }

    public static final RenderType SHIELD_SHELL_TRANSLUCENT = RenderType.create(
            Moremekanism.MODID + ":shield_shell_translucent",
            DefaultVertexFormat.POSITION_COLOR,
            VertexFormat.Mode.QUADS,
            1536,
            false,
            true,
            CompositeState.builder()
                    .setShaderState(POSITION_COLOR_SHADER)
                    .setTransparencyState(TRANSLUCENT_TRANSPARENCY)
                    .setCullState(CULL)
                    .setWriteMaskState(COLOR_WRITE)
                    .createCompositeState(false)
    );

    public static final RenderType SHIELD_GLOW_ADDITIVE = RenderType.create(
            Moremekanism.MODID + ":shield_glow_additive",
            DefaultVertexFormat.POSITION_COLOR,
            VertexFormat.Mode.QUADS,
            1536,
            false,
            false,
            CompositeState.builder()
                    .setShaderState(POSITION_COLOR_SHADER)
                    .setTransparencyState(LIGHTNING_TRANSPARENCY)
                    .setCullState(NO_CULL)
                    .setWriteMaskState(COLOR_WRITE)
                    .createCompositeState(false)
    );

    private static final Function<ResourceLocation, RenderType> PIXEL_ADDITIVE_CACHE = Util.memoize(texture ->
            RenderType.create(
                    Moremekanism.MODID + ":pixel_additive_" + texture.getPath(),
                    DefaultVertexFormat.NEW_ENTITY,
                    VertexFormat.Mode.QUADS,
                    1536,
                    false,
                    false,
                    CompositeState.builder()
                            .setShaderState(RENDERTYPE_EYES_SHADER)
                            .setTextureState(new RenderStateShard.TextureStateShard(texture, false, false))
                            .setTransparencyState(LIGHTNING_TRANSPARENCY)
                            .setCullState(NO_CULL)
                            .setWriteMaskState(COLOR_WRITE)
                            .createCompositeState(false)
            )
    );

    private static final Function<ResourceLocation, RenderType> PIXEL_TRANSLUCENT_CULL_CACHE = Util.memoize(texture ->
            RenderType.create(
                    Moremekanism.MODID + ":pixel_translucent_cull_" + texture.getPath(),
                    DefaultVertexFormat.NEW_ENTITY,
                    VertexFormat.Mode.QUADS,
                    1536,
                    false,
                    true,
                    CompositeState.builder()
                            .setShaderState(RENDERTYPE_EYES_SHADER)
                            .setTextureState(new RenderStateShard.TextureStateShard(texture, false, false))
                            .setTransparencyState(TRANSLUCENT_TRANSPARENCY)
                            .setCullState(CULL)
                            .setWriteMaskState(COLOR_WRITE)
                            .createCompositeState(false)
            )
    );

    private static final Function<ResourceLocation, RenderType> PIXEL_TRANSLUCENT_NOCULL_CACHE = Util.memoize(texture ->
            RenderType.create(
                    Moremekanism.MODID + ":pixel_translucent_nocull_" + texture.getPath(),
                    DefaultVertexFormat.NEW_ENTITY,
                    VertexFormat.Mode.QUADS,
                    1536,
                    false,
                    true,
                    CompositeState.builder()
                            .setShaderState(RENDERTYPE_EYES_SHADER)
                            .setTextureState(new RenderStateShard.TextureStateShard(texture, false, false))
                            .setTransparencyState(TRANSLUCENT_TRANSPARENCY)
                            .setCullState(NO_CULL)
                            .setWriteMaskState(COLOR_WRITE)
                            .createCompositeState(false)
            )
    );

    public static RenderType shieldHexAdditive() {
        return PIXEL_ADDITIVE_CACHE.apply(HEX_TEXTURE);
    }

    public static RenderType shieldHexTranslucent() {
        return PIXEL_TRANSLUCENT_CULL_CACHE.apply(HEX_TEXTURE);
    }

    public static RenderType shieldBandAdditive() {
        return PIXEL_ADDITIVE_CACHE.apply(BAND_TEXTURE);
    }

    public static RenderType windRibbonPixelTranslucent() {
        return PIXEL_TRANSLUCENT_NOCULL_CACHE.apply(WIND_TEXTURE);
    }

    public static RenderType nukeFireballAdditive() {
        return PIXEL_ADDITIVE_CACHE.apply(NUKE_FIREBALL_TEXTURE);
    }

    public static RenderType nukeCloudTranslucent() {
        return PIXEL_TRANSLUCENT_NOCULL_CACHE.apply(NUKE_CLOUD_TEXTURE);
    }

    public static RenderType nukeShockwaveTranslucent() {
        return PIXEL_TRANSLUCENT_NOCULL_CACHE.apply(NUKE_SHOCKWAVE_TEXTURE);
    }

    public static RenderType nukeShockwaveAdditive() {
        return PIXEL_ADDITIVE_CACHE.apply(NUKE_SHOCKWAVE_TEXTURE);
    }
}
