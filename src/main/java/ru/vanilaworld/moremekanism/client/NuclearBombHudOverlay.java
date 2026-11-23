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
import net.neoforged.neoforge.client.event.ViewportEvent;
import net.neoforged.neoforge.client.gui.VanillaGuiLayers;
import org.joml.Matrix4f;
import ru.vanilaworld.moremekanism.Moremekanism;
import ru.vanilaworld.moremekanism.nuke.NuclearBombClientState;

import java.util.List;

/**
 * Full-screen nuclear flash, pixel-art shockwave edge vignette, and seismic camera shake
 * synchronized with both the initial detonation and the delayed shockwave arrival.
 */
@EventBusSubscriber(modid = Moremekanism.MODID, value = Dist.CLIENT)
public final class NuclearBombHudOverlay {

    private static final ResourceLocation LAYER_ID =
            ResourceLocation.fromNamespaceAndPath(Moremekanism.MODID, "nuclear_bomb_hud");

    private NuclearBombHudOverlay() {
    }

    @SubscribeEvent
    public static void onRegisterGuiLayers(RegisterGuiLayersEvent event) {
        event.registerAbove(VanillaGuiLayers.CAMERA_OVERLAYS, LAYER_ID, NuclearBombHudOverlay::render);
    }

    @SubscribeEvent
    public static void onComputeCameraAngles(ViewportEvent.ComputeCameraAngles event) {
        List<NuclearBombClientState.NuclearBlast> blasts = NuclearBombClientState.snapshotBlasts();
        if (blasts.isEmpty()) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        Player player = mc.player;
        if (player == null || mc.level == null) {
            return;
        }

        float partialTick = (float) event.getPartialTick();
        float time = (mc.level.getGameTime() + partialTick) / 20.0f;
        double px = player.getX();
        double py = player.getY();
        double pz = player.getZ();

        float maxShake = 0.0f;
        for (NuclearBombClientState.NuclearBlast blast : blasts) {
            double dx = blast.x - px;
            double dy = blast.y - py;
            double dz = blast.z - pz;
            double dist = Math.sqrt(dx * dx + dy * dy + dz * dz);
            if (dist > 280.0) {
                continue;
            }
            float distFactor = Mth.clamp((float) (1.0 - dist / 280.0), 0.0f, 1.0f);
            float sec = blast.getSeconds(partialTick);

            // 1. Initial seismic jolt right at detonation
            if (sec < 1.8f) {
                float init = (1.0f - sec / 1.8f);
                maxShake = Math.max(maxShake, init * init * distFactor * 2.2f);
            }

            // 2. Heavy shockwave impact shake when the wavefront physically reaches the player
            float waveR = blast.getShockwaveRadius(partialTick);
            float deltaFromFront = Math.abs(waveR - (float) dist);
            if (deltaFromFront < 24.0f) {
                float frontPulse = 1.0f - deltaFromFront / 24.0f;
                maxShake = Math.max(maxShake, frontPulse * frontPulse * distFactor * 4.5f);
            }
        }

        if (maxShake > 0.01f) {
            float yawOffset = (Mth.sin(time * 53.0f) * 0.65f + Mth.cos(time * 87.0f) * 0.35f) * maxShake;
            float pitchOffset = (Mth.cos(time * 61.0f) * 0.65f + Mth.sin(time * 95.0f) * 0.35f) * maxShake;
            float rollOffset = (Mth.sin(time * 47.0f) * 0.70f + Mth.cos(time * 79.0f) * 0.30f) * maxShake * 1.15f;
            event.setYaw(event.getYaw() + yawOffset);
            event.setPitch(event.getPitch() + pitchOffset);
            event.setRoll(event.getRoll() + rollOffset);
        }
    }

    private static void render(GuiGraphics guiGraphics, DeltaTracker deltaTracker) {
        List<NuclearBombClientState.NuclearBlast> blasts = NuclearBombClientState.snapshotBlasts();
        if (blasts.isEmpty()) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        Player player = mc.player;
        if (player == null || mc.level == null) {
            return;
        }

        float partialTick = deltaTracker.getGameTimeDeltaPartialTick(false);
        double px = player.getX();
        double py = player.getY();
        double pz = player.getZ();

        float flashAlpha = 0.0f;
        float flashWarmth = 0.0f;
        float waveEdgeAlpha = 0.0f;

        for (NuclearBombClientState.NuclearBlast blast : blasts) {
            double dx = blast.x - px;
            double dy = blast.y - py;
            double dz = blast.z - pz;
            double dist = Math.sqrt(dx * dx + dy * dy + dz * dz);
            if (dist > 280.0) {
                continue;
            }
            float distFactor = Mth.clamp((float) (1.0 - dist / 280.0), 0.0f, 1.0f);
            float sec = blast.getSeconds(partialTick);

            // Blinding white-gold initial flash (0.0s .. 2.4s)
            if (sec < 2.4f) {
                float t = sec / 2.4f;
                float intensity = (float) Math.pow(1.0 - t, 2.0) * (0.25f + 0.75f * distFactor);
                if (intensity > flashAlpha) {
                    flashAlpha = intensity;
                    flashWarmth = Mth.clamp(t * 1.3f, 0.0f, 1.0f);
                }
            }

            // Stepped pixel-art thermal/shockwave edge pulse as wavefront passes player
            float waveR = blast.getShockwaveRadius(partialTick);
            float deltaFromFront = Math.abs(waveR - (float) dist);
            if (deltaFromFront < 20.0f) {
                float pulse = (1.0f - deltaFromFront / 20.0f) * distFactor;
                waveEdgeAlpha = Math.max(waveEdgeAlpha, pulse * 0.62f);
            }
        }

        if (flashAlpha <= 0.01f && waveEdgeAlpha <= 0.01f) {
            return;
        }

        float w = mc.getWindow().getGuiScaledWidth();
        float h = mc.getWindow().getGuiScaledHeight();

        guiGraphics.flush();
        Matrix4f mat = guiGraphics.pose().last().pose();

        RenderSystem.disableDepthTest();
        RenderSystem.depthMask(false);
        RenderSystem.enableBlend();
        RenderSystem.blendFunc(GlStateManager.SourceFactor.SRC_ALPHA, GlStateManager.DestFactor.ONE_MINUS_SRC_ALPHA);
        RenderSystem.setShader(GameRenderer::getPositionColorShader);

        BufferBuilder buf = Tesselator.getInstance().begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_COLOR);

        if (flashAlpha > 0.01f) {
            float fr = 1.0f;
            float fg = Mth.lerp(flashWarmth, 1.0f, 0.82f);
            float fb = Mth.lerp(flashWarmth, 0.96f, 0.45f);
            float fa = Mth.clamp(flashAlpha * 0.88f, 0.0f, 0.90f);
            addQuad(buf, mat, 0, 0, w, h, fr, fg, fb, fa);
        }

        if (waveEdgeAlpha > 0.01f) {
            // Crisp stepped pixel-art thermal/radiation edge bands (4px steps)
            int steps = 5;
            for (int s = 0; s < steps; s++) {
                float sm = (float) (steps - s) / (float) steps;
                sm = sm * sm;
                float d0 = s * 4.0f;
                float d1 = d0 + 4.0f;
                float a = waveEdgeAlpha * sm;
                addQuad(buf, mat, 0, d0, w, d1, 1.0f, 0.62f, 0.20f, a);
                addQuad(buf, mat, 0, h - d1, w, h - d0, 1.0f, 0.62f, 0.20f, a);
                addQuad(buf, mat, d0, 0, d1, h, 1.0f, 0.62f, 0.20f, a);
                addQuad(buf, mat, w - d1, 0, w - d0, h, 1.0f, 0.62f, 0.20f, a);
            }
        }

        MeshData mesh = buf.build();
        if (mesh != null) {
            BufferUploader.drawWithShader(mesh);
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
}
