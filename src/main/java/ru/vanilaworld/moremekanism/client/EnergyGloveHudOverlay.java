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
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RegisterGuiLayersEvent;
import net.neoforged.neoforge.client.gui.VanillaGuiLayers;
import org.joml.Matrix4f;
import ru.vanilaworld.moremekanism.Moremekanism;
import ru.vanilaworld.moremekanism.glove.EnergyGloveClientState;
import ru.vanilaworld.moremekanism.glove.EnergyGloveMass;
import ru.vanilaworld.moremekanism.glove.SableGloveCompat;
import ru.vanilaworld.moremekanism.items.EnergyGlove;

import java.util.Locale;

@EventBusSubscriber(modid = Moremekanism.MODID, value = Dist.CLIENT)
public final class EnergyGloveHudOverlay {

    private static final ResourceLocation LAYER_ID =
            ResourceLocation.fromNamespaceAndPath(Moremekanism.MODID, "energy_glove_hud");

    private EnergyGloveHudOverlay() {
    }

    @SubscribeEvent
    public static void onRegisterGuiLayers(RegisterGuiLayersEvent event) {
        event.registerAbove(VanillaGuiLayers.CROSSHAIR, LAYER_ID, EnergyGloveHudOverlay::render);
    }

    private static void render(GuiGraphics guiGraphics, DeltaTracker deltaTracker) {
        Minecraft mc = Minecraft.getInstance();
        Player player = mc.player;
        if (player == null || mc.level == null || mc.options.hideGui || player.isSpectator()) {
            return;
        }

        EnergyGloveClientState.PlayerGloveState state = EnergyGloveClientState.getPlayerState(player.getId());
        if (state == null) {
            return;
        }

        float partialTick = deltaTracker.getGameTimeDeltaPartialTick(false);
        float lock = state.getLockProgress(partialTick);
        float recoil = state.getHudRecoilFlash(partialTick);
        float scrollPulse = state.getScrollPulse(partialTick);

        boolean holding = state.isHoldingAnything() && lock > 0.01f;
        boolean hasRecoil = recoil > 0.01f && mc.options.getCameraType().isFirstPerson();
        if (!holding && !hasRecoil) {
            return;
        }

        float time = (mc.level.getGameTime() + partialTick) / 20.0f;
        float w = mc.getWindow().getGuiScaledWidth();
        float h = mc.getWindow().getGuiScaledHeight();

        float strain = holding ? Mth.clamp(state.loadRatio, 0.0f, 1.0f) : 0.0f;
        float colorStrain = (hasRecoil && state.hudRecoilWasOverload) ? 1.0f : strain;
        float mix = 0.5f + 0.5f * Mth.sin(time * 2.6f);
        float baseR = Mth.lerp(mix * 0.55f, EnergyGloveRenderer.PRI_R, EnergyGloveRenderer.SEC_R);
        float baseG = Mth.lerp(mix * 0.55f, EnergyGloveRenderer.PRI_G, EnergyGloveRenderer.SEC_G);
        float baseB = Mth.lerp(mix * 0.55f, EnergyGloveRenderer.PRI_B, EnergyGloveRenderer.SEC_B);
        float r = Mth.lerp(colorStrain * 0.92f, baseR, EnergyGloveRenderer.STRAIN_R);
        float g = Mth.lerp(colorStrain * 0.92f, baseG, EnergyGloveRenderer.STRAIN_G);
        float b = Mth.lerp(colorStrain * 0.92f, baseB, EnergyGloveRenderer.STRAIN_B);

        guiGraphics.flush();
        Matrix4f mat = guiGraphics.pose().last().pose();

        RenderSystem.disableDepthTest();
        RenderSystem.depthMask(false);
        RenderSystem.enableBlend();
        RenderSystem.blendFunc(GlStateManager.SourceFactor.SRC_ALPHA, GlStateManager.DestFactor.ONE);
        RenderSystem.setShader(GameRenderer::getPositionColorShader);

        BufferBuilder buf = Tesselator.getInstance().begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_COLOR);

        // 1. Crisp 2px pixel-grid telekinesis lock-on brackets around crosshair while holding
        if (holding && mc.options.getCameraType().isFirstPerson()) {
            float jitterX = strain > 0.65f ? Math.round(Mth.sin(time * 48.0f) * strain) : 0.0f;
            float jitterY = strain > 0.65f ? Math.round(Mth.cos(time * 55.0f) * strain) : 0.0f;
            float cx = (float) Math.floor(w * 0.5f) + jitterX;
            float cy = (float) Math.floor(h * 0.5f) + jitterY;
            float radius = (float) Math.round(12.0f + (1.0f - lock) * 8.0f + scrollPulse * 3.0f);
            float arm = 6.0f;
            float thick = 2.0f;
            float alpha = Mth.clamp((0.72f + scrollPulse * 0.26f) * lock, 0.0f, 0.96f);

            float br = Mth.lerp(scrollPulse * 0.55f, r, 1.0f);
            float bg = Mth.lerp(scrollPulse * 0.55f, g, 1.0f);
            float bb = Mth.lerp(scrollPulse * 0.55f, b, 1.0f);

            addQuad(buf, mat, cx - radius, cy - radius, cx - radius + arm, cy - radius + thick, br, bg, bb, alpha);
            addQuad(buf, mat, cx - radius, cy - radius, cx - radius + thick, cy - radius + arm, br, bg, bb, alpha);
            addQuad(buf, mat, cx + radius - arm, cy - radius, cx + radius, cy - radius + thick, br, bg, bb, alpha);
            addQuad(buf, mat, cx + radius - thick, cy - radius, cx + radius, cy - radius + arm, br, bg, bb, alpha);
            addQuad(buf, mat, cx - radius, cy + radius - thick, cx - radius + arm, cy + radius, br, bg, bb, alpha);
            addQuad(buf, mat, cx - radius, cy + radius - arm, cx - radius + thick, cy + radius, br, bg, bb, alpha);
            addQuad(buf, mat, cx + radius - arm, cy + radius - thick, cx + radius, cy + radius, br, bg, bb, alpha);
            addQuad(buf, mat, cx + radius - thick, cy + radius - arm, cx + radius, cy + radius, br, bg, bb, alpha);
        }

        // 2. Stepped pixel-art edge bands on Throw / Push blast
        if (hasRecoil) {
            float white = Mth.clamp(recoil * 0.5f, 0.0f, 0.6f);
            float rr = Mth.lerp(white, r, 1.0f);
            float rg = Mth.lerp(white, g, 1.0f);
            float rb = Mth.lerp(white, b, 1.0f);

            float mult = state.hudRecoilWasPush ? 1.15f : 0.85f;
            float edgeAlpha = Mth.clamp(recoil * 0.38f * mult, 0.0f, 0.58f);
            int steps = 4;
            for (int s = 0; s < steps; s++) {
                float sm = (float) (steps - s) / (float) steps;
                sm = sm * sm;
                float d0 = s * 4.0f;
                float d1 = d0 + 4.0f;
                addQuad(buf, mat, 0, d0, w, d1, rr, rg, rb, edgeAlpha * sm);
                addQuad(buf, mat, 0, h - d1, w, h - d0, rr, rg, rb, edgeAlpha * sm);
                addQuad(buf, mat, d0, 0, d1, h, rr, rg, rb, edgeAlpha * sm);
                addQuad(buf, mat, w - d1, 0, w - d0, h, rr, rg, rb, edgeAlpha * sm);
            }
        }

        MeshData mesh = buf.build();
        if (mesh != null) {
            BufferUploader.drawWithShader(mesh);
        }

        // Chunky pixel-art hex corner flash on AoE Push / Throw blast
        if (hasRecoil) {
            float hexAlpha = Mth.clamp(recoil * (state.hudRecoilWasPush ? 0.48f : 0.32f), 0.0f, 0.56f);
            if (hexAlpha > 0.01f) {
                RenderSystem.setShader(GameRenderer::getPositionTexColorShader);
                RenderSystem.setShaderTexture(0, EnergyShieldRenderTypes.HEX_TEXTURE);
                BufferBuilder hexBuf = Tesselator.getInstance().begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_TEX_COLOR);
                float cornerSize = Math.min(w, h) * 0.26f;
                float uOff = time * 0.04f;
                float vOff = -time * 0.03f;
                float uvSpan = 1.0f;

                addCornerHex(hexBuf, mat, 0, 0, cornerSize, cornerSize, uOff, vOff, uvSpan, r, g, b, hexAlpha, true, true);
                addCornerHex(hexBuf, mat, w - cornerSize, 0, w, cornerSize, uOff, vOff, uvSpan, r, g, b, hexAlpha, false, true);
                addCornerHex(hexBuf, mat, 0, h - cornerSize, cornerSize, h, uOff, vOff, uvSpan, r, g, b, hexAlpha, true, false);
                addCornerHex(hexBuf, mat, w - cornerSize, h - cornerSize, w, h, uOff, vOff, uvSpan, r, g, b, hexAlpha, false, false);

                MeshData hexMesh = hexBuf.build();
                if (hexMesh != null) {
                    BufferUploader.drawWithShader(hexMesh);
                }
            }
        }

        RenderSystem.defaultBlendFunc();
        RenderSystem.disableBlend();
        RenderSystem.depthMask(true);
        RenderSystem.enableDepthTest();

        // Compact distance, power output & mass-load readout right below crosshair lock brackets while holding
        if (holding && mc.options.getCameraType().isFirstPerson()) {
            double dist = resolveHeldDistance(mc, player, state, partialTick);
            if (dist > 0.0) {
                int powerPct = (int) Math.round(EnergyGloveMass.computeNormalizedPower(dist) * 100.0);
                String label = strain > 0.08f
                        ? String.format(Locale.ROOT, "%.1fm · ⚡%d%% · !%d%%", dist, powerPct, Math.round(strain * 100.0f))
                        : String.format(Locale.ROOT, "%.1fm · ⚡%d%%", dist, powerPct);
                int textW = mc.font.width(label);
                int tx = (int) (w * 0.5f - textW * 0.5f);
                int ty = (int) (h * 0.5f + 16.0f);
                int alphaByte = (int) (Mth.clamp(lock * 220.0f, 20.0f, 235.0f));
                int tr = (int) Mth.lerp(strain, 0xF4, 0xFF);
                int tg = (int) Mth.lerp(strain, 0xB8, 0x62);
                int tb = (int) Mth.lerp(strain, 0xFF, 0x47);
                int argb = (alphaByte << 24) | (tr << 16) | (tg << 8) | tb;
                guiGraphics.drawString(mc.font, label, tx, ty, argb, true);
            }
        }
    }

    private static double resolveHeldDistance(Minecraft mc, Player player,
                                              EnergyGloveClientState.PlayerGloveState state, float partialTick) {
        if (mc.level != null) {
            Vec3 eyePos = player.getEyePosition(partialTick);
            if (state.grabbedEntityId > 0) {
                Entity target = mc.level.getEntity(state.grabbedEntityId);
                if (target != null && target.isAlive()) {
                    Vec3 center = new Vec3(
                            Mth.lerp(partialTick, target.xo, target.getX()),
                            Mth.lerp(partialTick, target.yo, target.getY()) + target.getBbHeight() * 0.5,
                            Mth.lerp(partialTick, target.zo, target.getZ())
                    );
                    return eyePos.distanceTo(center);
                }
            } else if (state.grabbedSubLevelId != null) {
                Vec3 center = SableGloveCompat.getSubLevelWorldCenter(mc.level, state.grabbedSubLevelId, partialTick);
                if (center != null) {
                    return eyePos.distanceTo(center);
                }
            }
        }
        return readHeldDistance(player);
    }

    private static double readHeldDistance(Player player) {
        ItemStack stack = player.getMainHandItem();
        if (!(stack.getItem() instanceof EnergyGlove)) {
            stack = player.getOffhandItem();
            if (!(stack.getItem() instanceof EnergyGlove)) {
                return -1.0;
            }
        }
        CustomData data = stack.get(DataComponents.CUSTOM_DATA);
        if (data == null || data.isEmpty()) {
            return -1.0;
        }
        CompoundTag tag = data.copyTag();
        return tag.contains("entityDistance") ? tag.getDouble("entityDistance") : -1.0;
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
