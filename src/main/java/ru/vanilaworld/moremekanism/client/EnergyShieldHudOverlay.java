package ru.vanilaworld.moremekanism.client;

import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.MeshData;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexFormat;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.player.Player;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RegisterGuiLayersEvent;
import net.neoforged.neoforge.client.gui.VanillaGuiLayers;
import org.joml.Matrix4f;
import ru.vanilaworld.moremekanism.Moremekanism;
import ru.vanilaworld.moremekanism.shield.EnergyShieldClientState;
import ru.vanilaworld.moremekanism.shield.EnergyShieldTier;

@EventBusSubscriber(modid = Moremekanism.MODID, value = Dist.CLIENT)
public final class EnergyShieldHudOverlay {

    private static final ResourceLocation LAYER_ID =
            ResourceLocation.fromNamespaceAndPath(Moremekanism.MODID, "energy_shield_visor");

    private EnergyShieldHudOverlay() {
    }

    @SubscribeEvent
    public static void onRegisterGuiLayers(RegisterGuiLayersEvent event) {
        event.registerAbove(VanillaGuiLayers.CAMERA_OVERLAYS, LAYER_ID, EnergyShieldHudOverlay::render);
    }

    private static void render(GuiGraphics guiGraphics, DeltaTracker deltaTracker) {
        Minecraft mc = Minecraft.getInstance();
        Player player = mc.player;
        if (player == null || mc.level == null || mc.options.hideGui || player.isSpectator()) {
            return;
        }
        if (!mc.options.getCameraType().isFirstPerson()) {
            return;
        }

        EnergyShieldClientState.PlayerShieldState state = EnergyShieldClientState.get(player.getId());
        if (state == null || !state.isHudVisible() || state.renderTier == null) {
            return;
        }

        float partialTick = deltaTracker.getGameTimeDeltaPartialTick(false);
        EnergyShieldTier tier = state.renderTier;
        boolean alwaysOn = tier.getDisplayMode() == EnergyShieldTier.DisplayMode.ALWAYS_ON;
        boolean localized = tier.getDisplayMode() == EnergyShieldTier.DisplayMode.LOCALIZED_ON_HIT;
        float deploy = alwaysOn ? state.getDeployProgress(partialTick) : 0.0f;
        float impactFlash = state.getHudImpactFlash(partialTick);

        float time = (mc.level.getGameTime() + partialTick) / 20.0f;
        float w = mc.getWindow().getGuiScaledWidth();
        float h = mc.getWindow().getGuiScaledHeight();

        // Low-energy warning pulse (<15%)
        float lowEnergy = state.energyRatio < 0.15f
                ? Mth.clamp((0.15f - state.energyRatio) / 0.15f, 0.0f, 1.0f)
                : 0.0f;

        float breath = 0.85f + 0.15f * Mth.sin(time * 2.5f * tier.getScanSpeed());
        float colorMix = tier.hasPrismaticShift()
                ? (0.5f + 0.5f * Mth.sin(time * 1.9f))
                : 0.25f;

        float r = Mth.lerp(colorMix, tier.getPrimaryR(), tier.getSecondaryR());
        float g = Mth.lerp(colorMix, tier.getPrimaryG(), tier.getSecondaryG());
        float b = Mth.lerp(colorMix, tier.getPrimaryB(), tier.getSecondaryB());

        if (lowEnergy > 0.0f) {
            float pulse = 0.5f + 0.5f * Mth.sin(time * 14.0f);
            float warn = lowEnergy * (0.35f + 0.35f * pulse);
            r = Mth.lerp(warn, r, 1.0f);
            g = Mth.lerp(warn, g, 0.20f);
            b = Mth.lerp(warn, b, 0.15f);
        }

        // White-hot tint during shield deflection impact
        float whiteMix = Mth.clamp(impactFlash * 0.50f, 0.0f, 0.60f);
        r = Mth.lerp(whiteMix, r, 1.0f);
        g = Mth.lerp(whiteMix, g, 1.0f);
        b = Mth.lerp(whiteMix, b, 1.0f);

        // Directional bias for impact flash (stronger on the side hit came from!)
        float yawRad = (float) Math.toRadians(player.getViewYRot(partialTick));
        float rightX = -Mth.cos(yawRad);
        float rightZ = -Mth.sin(yawRad);
        float sideDot = Mth.clamp(state.hudImpactDirX * rightX + state.hudImpactDirZ * rightZ, -1.0f, 1.0f);

        float baseEdgeAlpha = alwaysOn
                ? (0.14f * breath + lowEnergy * 0.10f * (0.5f + 0.5f * Mth.sin(time * 14.0f))) * deploy
                : 0.0f;

        float leftBias = Math.max(0.0f, -sideDot);
        float rightBias = Math.max(0.0f, sideDot);

        float topAlpha;
        float bottomAlpha;
        float leftAlpha;
        float rightAlpha;
        if (localized) {
            // Elite & Ultimate: emphasize the specific side where the hit landed!
            float frontFactor = 1.0f - Math.abs(sideDot);
            topAlpha = Mth.clamp(impactFlash * (0.14f + frontFactor * 0.28f), 0.0f, 0.55f);
            bottomAlpha = Mth.clamp(impactFlash * (0.10f + frontFactor * 0.22f), 0.0f, 0.50f);
            leftAlpha = Mth.clamp(impactFlash * (0.08f + leftBias * 0.55f), 0.0f, 0.68f);
            rightAlpha = Mth.clamp(impactFlash * (0.08f + rightBias * 0.55f), 0.0f, 0.68f);
        } else {
            topAlpha = Mth.clamp(baseEdgeAlpha + impactFlash * 0.28f, 0.0f, 0.55f);
            bottomAlpha = Mth.clamp(baseEdgeAlpha + impactFlash * 0.24f, 0.0f, 0.55f);
            leftAlpha = Mth.clamp(baseEdgeAlpha + impactFlash * (0.28f + leftBias * 0.28f), 0.0f, 0.65f);
            rightAlpha = Mth.clamp(baseEdgeAlpha + impactFlash * (0.28f + rightBias * 0.28f), 0.0f, 0.65f);
        }

        guiGraphics.flush();
        Matrix4f mat = guiGraphics.pose().last().pose();

        RenderSystem.disableDepthTest();
        RenderSystem.depthMask(false);
        RenderSystem.enableBlend();
        RenderSystem.blendFunc(GlStateManager.SourceFactor.SRC_ALPHA, GlStateManager.DestFactor.ONE);
        RenderSystem.setShader(GameRenderer::getPositionColorShader);

        BufferBuilder buf = Tesselator.getInstance().begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_COLOR);

        // Stepped Minecraft pixel-art edge bands (chunky 2px / 4px quantized strips instead of smooth gradients!)
        float px = 2.0f;
        int steps = (impactFlash > 0.15f) ? 4 : 3;
        for (int s = 0; s < steps; s++) {
            float mult = (float) (steps - s) / (float) steps;
            mult = mult * mult;
            float d0 = s * px * 2.0f;
            float d1 = d0 + px * 2.0f;
            if (topAlpha > 0.005f) {
                addQuad(buf, mat, 0, d0, w, d1, r, g, b, topAlpha * mult);
            }
            if (bottomAlpha > 0.005f) {
                addQuad(buf, mat, 0, h - d1, w, h - d0, r, g, b, bottomAlpha * mult);
            }
            if (leftAlpha > 0.005f) {
                addQuad(buf, mat, d0, 0, d1, h, r, g, b, leftAlpha * mult);
            }
            if (rightAlpha > 0.005f) {
                addQuad(buf, mat, w - d1, 0, w - d0, h, r, g, b, rightAlpha * mult);
            }
        }

        // Crisp 2px pixel-grid visor corner brackets
        float pad = 10.0f;
        float len = (float) (Math.round((16.0f + impactFlash * 8.0f) / 2.0f) * 2);
        float thick = 2.0f;
        float bracketBase = alwaysOn ? (0.38f * breath * deploy) : 0.0f;
        float leftBracketAlpha = Mth.clamp(bracketBase + impactFlash * (localized ? (0.15f + leftBias * 0.65f) : 0.45f), 0.0f, 0.88f);
        float rightBracketAlpha = Mth.clamp(bracketBase + impactFlash * (localized ? (0.15f + rightBias * 0.65f) : 0.45f), 0.0f, 0.88f);
        addQuad(buf, mat, pad, pad, pad + len, pad + thick, r, g, b, leftBracketAlpha);
        addQuad(buf, mat, pad, pad, pad + thick, pad + len, r, g, b, leftBracketAlpha);
        addQuad(buf, mat, pad, h - pad - thick, pad + len, h - pad, r, g, b, leftBracketAlpha);
        addQuad(buf, mat, pad, h - pad - len, pad + thick, h - pad, r, g, b, leftBracketAlpha);
        addQuad(buf, mat, w - pad - len, pad, w - pad, pad + thick, r, g, b, rightBracketAlpha);
        addQuad(buf, mat, w - pad - thick, pad, w - pad, pad + len, r, g, b, rightBracketAlpha);
        addQuad(buf, mat, w - pad - len, h - pad - thick, w - pad, h - pad, r, g, b, rightBracketAlpha);
        addQuad(buf, mat, w - pad - thick, h - pad - len, w - pad, h - pad, r, g, b, rightBracketAlpha);

        MeshData mesh = buf.build();
        if (mesh != null) {
            BufferUploader.drawWithShader(mesh);
        }

        // Chunky pixel-art hex shimmer in screen corners
        float hexBase = alwaysOn ? (0.14f * breath * deploy) : 0.0f;
        float hexLeft = Mth.clamp(hexBase + impactFlash * (localized ? (0.12f + leftBias * 0.48f) : 0.38f), 0.0f, 0.58f);
        float hexRight = Mth.clamp(hexBase + impactFlash * (localized ? (0.12f + rightBias * 0.48f) : 0.38f), 0.0f, 0.58f);
        if (hexLeft > 0.01f || hexRight > 0.01f) {
            RenderSystem.setShader(GameRenderer::getPositionTexColorShader);
            RenderSystem.setShaderTexture(0, EnergyShieldRenderTypes.HEX_TEXTURE);
            BufferBuilder hexBuf = Tesselator.getInstance().begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_TEX_COLOR);
            float cornerSize = Math.min(w, h) * 0.26f;
            float uOff = time * 0.03f;
            float vOff = -time * 0.02f;
            float uvSpan = 1.0f;

            addCornerHex(hexBuf, mat, 0, 0, cornerSize, cornerSize, uOff, vOff, uvSpan, r, g, b, hexLeft, true, true);
            addCornerHex(hexBuf, mat, w - cornerSize, 0, w, cornerSize, uOff, vOff, uvSpan, r, g, b, hexRight, false, true);
            addCornerHex(hexBuf, mat, 0, h - cornerSize, cornerSize, h, uOff, vOff, uvSpan, r, g, b, hexLeft, true, false);
            addCornerHex(hexBuf, mat, w - cornerSize, h - cornerSize, w, h, uOff, vOff, uvSpan, r, g, b, hexRight, false, false);

            MeshData hexMesh = hexBuf.build();
            if (hexMesh != null) {
                BufferUploader.drawWithShader(hexMesh);
            }
        }

        RenderSystem.defaultBlendFunc();
        RenderSystem.disableBlend();
        RenderSystem.depthMask(true);
        RenderSystem.enableDepthTest();
    }

    private static void addQuad(BufferBuilder buf, Matrix4f mat, float x0, float y0, float x1, float y1,
                                float r, float g, float b, float a) {
        buf.addVertex(mat, x0, y0, 0).setColor(r, g, b, a);
        buf.addVertex(mat, x0, y1, 0).setColor(r, g, b, a);
        buf.addVertex(mat, x1, y1, 0).setColor(r, g, b, a);
        buf.addVertex(mat, x1, y0, 0).setColor(r, g, b, a);
    }

    private static void addCornerHex(BufferBuilder buf, Matrix4f mat,
                                     float x0, float y0, float x1, float y1,
                                     float u0, float v0, float uvSpan,
                                     float r, float g, float b, float alpha,
                                     boolean isLeft, boolean isTop) {
        // Premultiply fade into RGB while keeping vertex alpha = 1.0f so position_tex_color.fsh's
        // alpha < 0.1 discard only clips transparent texture background, never the smooth corner fade!
        float aTL = (isLeft && isTop) ? alpha : 0.0f;
        float aBL = (isLeft && !isTop) ? alpha : 0.0f;
        float aBR = (!isLeft && !isTop) ? alpha : 0.0f;
        float aTR = (!isLeft && isTop) ? alpha : 0.0f;

        buf.addVertex(mat, x0, y0, 0).setUv(u0, v0).setColor(r * aTL, g * aTL, b * aTL, 1.0f);
        buf.addVertex(mat, x0, y1, 0).setUv(u0, v0 + uvSpan).setColor(r * aBL, g * aBL, b * aBL, 1.0f);
        buf.addVertex(mat, x1, y1, 0).setUv(u0 + uvSpan, v0 + uvSpan).setColor(r * aBR, g * aBR, b * aBR, 1.0f);
        buf.addVertex(mat, x1, y0, 0).setUv(u0 + uvSpan, v0).setColor(r * aTR, g * aTR, b * aTR, 1.0f);
    }
}
