package ru.vanilaworld.moremekanism.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import org.joml.Matrix4f;
import ru.vanilaworld.moremekanism.Moremekanism;
import ru.vanilaworld.moremekanism.nuke.NuclearBombClientState;

import java.util.List;

/**
 * Pixel-art 3D nuclear detonation renderer:
 * fireball, expanding Wilson condensation dome, twin ground shockwaves,
 * billowing mushroom stem, condensation ring, and convecting toroidal mushroom cap.
 */
@EventBusSubscriber(modid = Moremekanism.MODID, value = Dist.CLIENT)
public final class NuclearBombRenderer {

    private static final int SPHERE_LAT = 12;
    private static final int SPHERE_LON = 20;
    private static final int STEM_RADIAL = 16;
    private static final int STEM_VERTICAL = 10;
    private static final int TORUS_MAJOR = 20;
    private static final int TORUS_MINOR = 12;
    private static final int RING_SEGMENTS = 36;
    private static final double MAX_RENDER_DIST_SQ = 420.0 * 420.0;

    private static final float[][] SX = new float[SPHERE_LAT + 1][SPHERE_LON + 1];
    private static final float[][] SY = new float[SPHERE_LAT + 1][SPHERE_LON + 1];
    private static final float[][] SZ = new float[SPHERE_LAT + 1][SPHERE_LON + 1];

    static {
        for (int i = 0; i <= SPHERE_LAT; i++) {
            double phi = Math.PI * i / SPHERE_LAT;
            float sp = (float) Math.sin(phi);
            float cp = (float) Math.cos(phi);
            for (int j = 0; j <= SPHERE_LON; j++) {
                double theta = (2.0 * Math.PI * j) / SPHERE_LON;
                SX[i][j] = sp * (float) Math.cos(theta);
                SY[i][j] = cp;
                SZ[i][j] = sp * (float) Math.sin(theta);
            }
        }
    }

    private NuclearBombRenderer() {
    }

    @SubscribeEvent
    public static void onRenderLevelStage(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_ENTITIES) {
            return;
        }

        List<NuclearBombClientState.NuclearBlast> blasts = NuclearBombClientState.snapshotBlasts();
        if (blasts.isEmpty()) {
            return;
        }

        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) {
            return;
        }

        float partialTick = event.getPartialTick().getGameTimeDeltaPartialTick(false);
        Vec3 camPos = event.getCamera().getPosition();
        PoseStack poseStack = event.getPoseStack();
        MultiBufferSource.BufferSource bufferSource = mc.renderBuffers().bufferSource();

        // Filter visible blasts
        boolean anyVisible = false;
        for (NuclearBombClientState.NuclearBlast blast : blasts) {
            double dx = blast.x - camPos.x;
            double dy = blast.y - camPos.y;
            double dz = blast.z - camPos.z;
            if (dx * dx + dy * dy + dz * dz <= MAX_RENDER_DIST_SQ) {
                anyVisible = true;
                break;
            }
        }
        if (!anyVisible) {
            return;
        }

        // Strictly sequential single-buffer passes (1.21.1 MultiBufferSource.BufferSource rule)

        // Pass 1: Translucent pixel-art mushroom cloud (base surge, stem, toroidal cap & crown)
        VertexConsumer cloudBuf = bufferSource.getBuffer(EnergyShieldRenderTypes.nukeCloudTranslucent());
        for (NuclearBombClientState.NuclearBlast blast : blasts) {
            if (!isInRange(blast, camPos)) continue;
            renderMushroomCloud(poseStack, cloudBuf, blast, camPos, partialTick);
        }
        bufferSource.endBatch(EnergyShieldRenderTypes.nukeCloudTranslucent());

        // Pass 2: Additive pixel-art nuclear fireball & internal cap embers
        VertexConsumer fireBuf = bufferSource.getBuffer(EnergyShieldRenderTypes.nukeFireballAdditive());
        for (NuclearBombClientState.NuclearBlast blast : blasts) {
            if (!isInRange(blast, camPos)) continue;
            renderFireball(poseStack, fireBuf, blast, camPos, partialTick);
        }
        bufferSource.endBatch(EnergyShieldRenderTypes.nukeFireballAdditive());

        // Pass 3: Translucent Wilson condensation dome & stem condensation ring
        VertexConsumer wilsonBuf = bufferSource.getBuffer(EnergyShieldRenderTypes.nukeShockwaveTranslucent());
        for (NuclearBombClientState.NuclearBlast blast : blasts) {
            if (!isInRange(blast, camPos)) continue;
            renderWilsonCondensation(poseStack, wilsonBuf, blast, camPos, partialTick);
        }
        bufferSource.endBatch(EnergyShieldRenderTypes.nukeShockwaveTranslucent());

        // Pass 4: Additive twin expanding ground shockwave rings
        VertexConsumer waveBuf = bufferSource.getBuffer(EnergyShieldRenderTypes.nukeShockwaveAdditive());
        for (NuclearBombClientState.NuclearBlast blast : blasts) {
            if (!isInRange(blast, camPos)) continue;
            renderGroundShockwaves(poseStack, waveBuf, blast, camPos, partialTick);
        }
        bufferSource.endBatch(EnergyShieldRenderTypes.nukeShockwaveAdditive());
    }

    private static boolean isInRange(NuclearBombClientState.NuclearBlast blast, Vec3 camPos) {
        double dx = blast.x - camPos.x;
        double dy = blast.y - camPos.y;
        double dz = blast.z - camPos.z;
        return dx * dx + dy * dy + dz * dz <= MAX_RENDER_DIST_SQ;
    }

    private static void renderMushroomCloud(PoseStack poseStack, VertexConsumer buf,
                                            NuclearBombClientState.NuclearBlast blast,
                                            Vec3 camPos, float partialTick) {
        float sec = blast.getSeconds(partialTick);
        if (sec < 0.35f) {
            return;
        }
        float life = blast.getProgress(partialTick);
        float appear = Mth.clamp((sec - 0.35f) / 1.1f, 0.0f, 1.0f);
        float dissolve = life > 0.72f ? Mth.clamp(1.0f - (life - 0.72f) / 0.28f, 0.0f, 1.0f) : 1.0f;
        float cloudAlpha = appear * dissolve;
        if (cloudAlpha <= 0.01f) {
            return;
        }

        // Smooth rise curve: rises fast initially, then drifts upward slowly
        float riseT = 1.0f - (float) Math.pow(1.0 - Mth.clamp(sec / 13.0f, 0.0f, 1.0f), 2.2);
        float drift = Math.max(0.0f, sec - 9.0f) * 1.15f;
        float stemHeight = 8.0f + 68.0f * riseT + drift;
        float capCenterY = stemHeight + 4.0f;

        // Heat glow inside the cloud fades from blazing orange to warm ash
        float heat = Mth.clamp(1.0f - (sec - 0.8f) / 10.5f, 0.0f, 1.0f);
        heat = heat * heat;

        poseStack.pushPose();
        poseStack.translate(blast.x - camPos.x, blast.y - camPos.y, blast.z - camPos.z);
        Matrix4f mat = poseStack.last().pose();

        // 1. Base surge dust collar near ground
        float surgeGrow = 1.0f - (float) Math.pow(1.0 - Mth.clamp(sec / 6.5f, 0.0f, 1.0f), 2.0);
        float surgeMajorR = 9.0f + 22.0f * surgeGrow;
        float surgeMinorR = 3.5f + 4.5f * surgeGrow;
        float surgeAlpha = cloudAlpha * Mth.clamp(1.0f - Math.max(0.0f, sec - 8.5f) / 7.5f, 0.0f, 1.0f) * 0.78f;
        if (surgeAlpha > 0.02f) {
            renderConvectingTorus(
                    buf, mat,
                    2.5f + surgeMinorR * 0.35f,
                    surgeMajorR, surgeMinorR, 0.62f,
                    sec * 0.35f, heat * 0.75f, surgeAlpha, 10.0f, 3.0f
            );
        }

        // 2. Rising mushroom stem with flared base and flared neck under the cap
        float stemAlpha = cloudAlpha * 0.88f;
        float baseR = 11.0f + 6.0f * riseT;
        float waistR = 6.2f + 2.8f * riseT;
        float neckR = 10.5f + 5.5f * riseT;
        float vScroll = -sec * 0.42f;
        float uTwist = sec * 0.06f;

        for (int i = 0; i < STEM_VERTICAL; i++) {
            float f0 = (float) i / STEM_VERTICAL;
            float f1 = (float) (i + 1) / STEM_VERTICAL;
            float y0 = -2.0f + f0 * stemHeight;
            float y1 = -2.0f + f1 * stemHeight;

            float r0 = stemProfileRadius(f0, baseR, waistR, neckR);
            float r1 = stemProfileRadius(f1, baseR, waistR, neckR);

            // Bottom of stem is hottest; top under cap is also illuminated from inside
            float glow0 = heat * (0.85f * (1.0f - f0) + 0.55f * f0 * f0);
            float glow1 = heat * (0.85f * (1.0f - f1) + 0.55f * f1 * f1);

            float cr0 = Mth.lerp(glow0, 0.32f + 0.14f * f0, 1.00f);
            float cg0 = Mth.lerp(glow0, 0.30f + 0.12f * f0, 0.48f);
            float cb0 = Mth.lerp(glow0, 0.30f + 0.11f * f0, 0.14f);

            float cr1 = Mth.lerp(glow1, 0.32f + 0.14f * f1, 1.00f);
            float cg1 = Mth.lerp(glow1, 0.30f + 0.12f * f1, 0.48f);
            float cb1 = Mth.lerp(glow1, 0.30f + 0.11f * f1, 0.14f);

            float a0 = stemAlpha * (f0 < 0.08f ? (0.4f + 0.6f * (f0 / 0.08f)) : 1.0f);
            float a1 = stemAlpha * (f1 > 0.92f ? (1.0f - 0.35f * ((f1 - 0.92f) / 0.08f)) : 1.0f);

            float v0 = f0 * 4.5f + vScroll;
            float v1 = f1 * 4.5f + vScroll;

            for (int j = 0; j < STEM_RADIAL; j++) {
                float aAng0 = (float) (2.0 * Math.PI * j / STEM_RADIAL);
                float aAng1 = (float) (2.0 * Math.PI * (j + 1) / STEM_RADIAL);
                float c0 = Mth.cos(aAng0);
                float s0 = Mth.sin(aAng0);
                float c1 = Mth.cos(aAng1);
                float s1 = Mth.sin(aAng1);

                float u0 = ((float) j / STEM_RADIAL) * 4.0f + uTwist + f0 * 0.25f;
                float u1 = ((float) (j + 1) / STEM_RADIAL) * 4.0f + uTwist + f0 * 0.25f;
                float u0Top = ((float) j / STEM_RADIAL) * 4.0f + uTwist + f1 * 0.25f;
                float u1Top = ((float) (j + 1) / STEM_RADIAL) * 4.0f + uTwist + f1 * 0.25f;

                emitVertex(buf, mat, c0 * r0, y0, s0 * r0, cr0, cg0, cb0, a0, u0, v0, c0, 0.0f, s0);
                emitVertex(buf, mat, c1 * r0, y0, s1 * r0, cr0, cg0, cb0, a0, u1, v0, c1, 0.0f, s1);
                emitVertex(buf, mat, c1 * r1, y1, s1 * r1, cr1, cg1, cb1, a1, u1Top, v1, c1, 0.0f, s1);
                emitVertex(buf, mat, c0 * r1, y1, s0 * r1, cr1, cg1, cb1, a1, u0Top, v1, c0, 0.0f, s0);
            }
        }

        // 3. Massive convecting toroidal mushroom cap
        float capGrow = 1.0f - (float) Math.pow(1.0 - Mth.clamp((sec - 0.35f) / 9.5f, 0.0f, 1.0f), 2.3);
        float capMajorR = 7.0f + 22.0f * capGrow;
        float capMinorR = 5.5f + 11.5f * capGrow;
        renderConvectingTorus(
                buf, mat,
                capCenterY,
                capMajorR, capMinorR, 0.84f,
                sec * 0.28f, heat, cloudAlpha * 0.93f, 8.0f, 3.0f
        );

        // 4. Upper billowing crown dome sealing the top of the mushroom cap
        float crownRadiusX = capMajorR * 0.92f;
        float crownRadiusY = capMinorR * 0.95f;
        float crownY = capCenterY + capMinorR * 0.42f;
        renderCloudCrownDome(buf, mat, crownY, crownRadiusX, crownRadiusY, sec * 0.14f, heat * 0.45f, cloudAlpha * 0.90f);

        poseStack.popPose();
    }

    private static float stemProfileRadius(float f, float baseR, float waistR, float neckR) {
        if (f < 0.45f) {
            float t = f / 0.45f;
            float smooth = t * t * (3.0f - 2.0f * t);
            return Mth.lerp(smooth, baseR, waistR);
        } else {
            float t = (f - 0.45f) / 0.55f;
            float smooth = t * t;
            return Mth.lerp(smooth, waistR, neckR);
        }
    }

    private static void renderConvectingTorus(VertexConsumer buf, Matrix4f mat,
                                              float centerY, float majorR, float minorR, float ySquash,
                                              float convectScroll, float heat, float alpha,
                                              float uTiles, float vTiles) {
        for (int i = 0; i < TORUS_MAJOR; i++) {
            float th0 = (float) (2.0 * Math.PI * i / TORUS_MAJOR);
            float th1 = (float) (2.0 * Math.PI * (i + 1) / TORUS_MAJOR);
            float cTh0 = Mth.cos(th0);
            float sTh0 = Mth.sin(th0);
            float cTh1 = Mth.cos(th1);
            float sTh1 = Mth.sin(th1);
            float u0 = ((float) i / TORUS_MAJOR) * uTiles;
            float u1 = ((float) (i + 1) / TORUS_MAJOR) * uTiles;

            for (int j = 0; j < TORUS_MINOR; j++) {
                float ph0 = (float) (2.0 * Math.PI * j / TORUS_MINOR);
                float ph1 = (float) (2.0 * Math.PI * (j + 1) / TORUS_MINOR);

                float cPh0 = Mth.cos(ph0);
                float sPh0 = Mth.sin(ph0);
                float cPh1 = Mth.cos(ph1);
                float sPh1 = Mth.sin(ph1);

                // Texture rolls outward over the top and down the sides like real mushroom convection
                float v0 = ((float) j / TORUS_MINOR) * vTiles - convectScroll;
                float v1 = ((float) (j + 1) / TORUS_MINOR) * vTiles - convectScroll;

                float rad0 = majorR + minorR * cPh0;
                float rad1 = majorR + minorR * cPh1;
                float y0 = centerY + minorR * sPh0 * ySquash;
                float y1 = centerY + minorR * sPh1 * ySquash;

                // Underside & inner rim glow hot orange-red; upper exterior is sunlit smoky ash
                float hot0 = heat * Mth.clamp(0.55f - 0.55f * sPh0 - 0.35f * cPh0, 0.0f, 1.0f);
                float hot1 = heat * Mth.clamp(0.55f - 0.55f * sPh1 - 0.35f * cPh1, 0.0f, 1.0f);

                float topLight0 = 0.42f + 0.34f * Math.max(0.0f, sPh0) + 0.08f * Math.max(0.0f, cPh0);
                float topLight1 = 0.42f + 0.34f * Math.max(0.0f, sPh1) + 0.08f * Math.max(0.0f, cPh1);

                float r0 = Mth.lerp(hot0, topLight0 * 1.04f, 1.00f);
                float g0 = Mth.lerp(hot0, topLight0 * 0.96f, 0.52f);
                float b0 = Mth.lerp(hot0, topLight0 * 0.90f, 0.14f);

                float r1 = Mth.lerp(hot1, topLight1 * 1.04f, 1.00f);
                float g1 = Mth.lerp(hot1, topLight1 * 0.96f, 0.52f);
                float b1 = Mth.lerp(hot1, topLight1 * 0.90f, 0.14f);

                emitVertex(buf, mat, cTh0 * rad0, y0, sTh0 * rad0, r0, g0, b0, alpha, u0, v0, cTh0 * cPh0, sPh0, sTh0 * cPh0);
                emitVertex(buf, mat, cTh1 * rad0, y0, sTh1 * rad0, r0, g0, b0, alpha, u1, v0, cTh1 * cPh0, sPh0, sTh1 * cPh0);
                emitVertex(buf, mat, cTh1 * rad1, y1, sTh1 * rad1, r1, g1, b1, alpha, u1, v1, cTh1 * cPh1, sPh1, sTh1 * cPh1);
                emitVertex(buf, mat, cTh0 * rad1, y1, sTh0 * rad1, r1, g1, b1, alpha, u0, v1, cTh0 * cPh1, sPh1, sTh0 * cPh1);
            }
        }
    }

    private static void renderCloudCrownDome(VertexConsumer buf, Matrix4f mat,
                                             float baseY, float rx, float ry,
                                             float scroll, float heat, float alpha) {
        int halfLat = SPHERE_LAT / 2;
        for (int i = 0; i < halfLat; i++) {
            float f0 = (float) i / halfLat;
            float f1 = (float) (i + 1) / halfLat;
            float v0 = f0 * 2.5f - scroll;
            float v1 = f1 * 2.5f - scroll;

            float shade0 = 0.78f - 0.18f * f0;
            float shade1 = 0.78f - 0.18f * f1;
            float r0 = Mth.lerp(heat * f0, shade0 * 1.04f, 1.0f);
            float g0 = Mth.lerp(heat * f0, shade0 * 0.98f, 0.56f);
            float b0 = Mth.lerp(heat * f0, shade0 * 0.92f, 0.22f);
            float r1 = Mth.lerp(heat * f1, shade1 * 1.04f, 1.0f);
            float g1 = Mth.lerp(heat * f1, shade1 * 0.98f, 0.56f);
            float b1 = Mth.lerp(heat * f1, shade1 * 0.92f, 0.22f);

            for (int j = 0; j < SPHERE_LON; j++) {
                float u0 = ((float) j / SPHERE_LON) * 6.0f + scroll * 0.3f;
                float u1 = ((float) (j + 1) / SPHERE_LON) * 6.0f + scroll * 0.3f;

                emitVertex(buf, mat, SX[i][j] * rx, baseY + SY[i][j] * ry, SZ[i][j] * rx, r0, g0, b0, alpha, u0, v0, SX[i][j], SY[i][j], SZ[i][j]);
                emitVertex(buf, mat, SX[i][j + 1] * rx, baseY + SY[i][j + 1] * ry, SZ[i][j + 1] * rx, r0, g0, b0, alpha, u1, v0, SX[i][j + 1], SY[i][j + 1], SZ[i][j + 1]);
                emitVertex(buf, mat, SX[i + 1][j + 1] * rx, baseY + SY[i + 1][j + 1] * ry, SZ[i + 1][j + 1] * rx, r1, g1, b1, alpha, u1, v1, SX[i + 1][j + 1], SY[i + 1][j + 1], SZ[i + 1][j + 1]);
                emitVertex(buf, mat, SX[i + 1][j] * rx, baseY + SY[i + 1][j] * ry, SZ[i + 1][j] * rx, r1, g1, b1, alpha, u0, v1, SX[i + 1][j], SY[i + 1][j], SZ[i + 1][j]);
            }
        }
    }

    private static void renderFireball(PoseStack poseStack, VertexConsumer buf,
                                       NuclearBombClientState.NuclearBlast blast,
                                       Vec3 camPos, float partialTick) {
        float sec = blast.getSeconds(partialTick);
        if (sec > 9.5f) {
            return;
        }

        float expand = 1.0f - (float) Math.pow(1.0 - Mth.clamp(sec / 2.2f, 0.0f, 1.0f), 3.0);
        float riseT = 1.0f - (float) Math.pow(1.0 - Mth.clamp(sec / 13.0f, 0.0f, 1.0f), 2.2);
        float centerY = 3.0f + 56.0f * riseT;

        poseStack.pushPose();
        poseStack.translate(blast.x - camPos.x, blast.y - camPos.y, blast.z - camPos.z);
        Matrix4f mat = poseStack.last().pose();

        // Outer boiling plasma fireball (white -> golden yellow -> fiery orange -> dying ember)
        float outerFade = sec < 1.2f ? 1.0f : Mth.clamp(1.0f - (sec - 1.2f) / 7.5f, 0.0f, 1.0f);
        if (outerFade > 0.01f) {
            float outerR = 3.5f + 30.5f * expand;
            float cool = Mth.clamp(sec / 5.5f, 0.0f, 1.0f);
            float r = 1.0f;
            float g = Mth.lerp(cool, 0.96f, 0.28f);
            float b = Mth.lerp(Mth.clamp(sec / 1.8f, 0.0f, 1.0f), 0.92f, 0.06f);
            float alpha = outerFade * outerFade * 0.92f;
            renderPixelSphere(buf, mat, centerY, outerR, outerR * 0.92f, r, g, b, alpha, sec * 0.25f, -sec * 0.35f, 6.0f, 4.0f);
        }

        // Blinding white-gold fusion core in the first 3.2 seconds
        float coreFade = Mth.clamp(1.0f - sec / 3.2f, 0.0f, 1.0f);
        if (coreFade > 0.01f) {
            float coreR = 2.0f + 20.0f * expand;
            float alpha = coreFade * 0.96f;
            renderPixelSphere(buf, mat, centerY * 0.75f, coreR, coreR, 1.0f, 0.98f, 0.86f, alpha, -sec * 0.4f, sec * 0.3f, 4.0f, 3.0f);
        }

        poseStack.popPose();
    }

    private static void renderWilsonCondensation(PoseStack poseStack, VertexConsumer buf,
                                                 NuclearBombClientState.NuclearBlast blast,
                                                 Vec3 camPos, float partialTick) {
        float sec = blast.getSeconds(partialTick);

        poseStack.pushPose();
        poseStack.translate(blast.x - camPos.x, blast.y - camPos.y, blast.z - camPos.z);
        Matrix4f mat = poseStack.last().pose();

        // 1. Expanding white hemispherical Wilson condensation dome (0.1s .. 3.8s)
        if (sec >= 0.05f && sec <= 4.0f) {
            float t = Mth.clamp((sec - 0.05f) / 3.8f, 0.0f, 1.0f);
            float ease = 1.0f - (float) Math.pow(1.0 - t, 2.2);
            float domeR = 5.0f + 78.0f * ease;
            float fade = (t < 0.15f ? t / 0.15f : 1.0f) * (float) Math.pow(1.0 - t, 1.5);
            float alpha = Mth.clamp(fade * 0.52f, 0.0f, 0.55f);
            if (alpha > 0.01f) {
                int halfLat = SPHERE_LAT / 2;
                float uScroll = sec * 0.08f;
                for (int i = 0; i < halfLat; i++) {
                    float v0 = (float) i / halfLat;
                    float v1 = (float) (i + 1) / halfLat;
                    // Denser near rim & lower band, wispy at zenith
                    float bandA0 = alpha * (0.35f + 0.65f * v0);
                    float bandA1 = alpha * (0.35f + 0.65f * v1);
                    for (int j = 0; j < SPHERE_LON; j++) {
                        float u0 = ((float) j / SPHERE_LON) * 8.0f + uScroll;
                        float u1 = ((float) (j + 1) / SPHERE_LON) * 8.0f + uScroll;
                        emitVertex(buf, mat, SX[i][j] * domeR, SY[i][j] * domeR, SZ[i][j] * domeR, 1.0f, 0.97f, 0.92f, bandA0, u0, v0, SX[i][j], SY[i][j], SZ[i][j]);
                        emitVertex(buf, mat, SX[i][j + 1] * domeR, SY[i][j + 1] * domeR, SZ[i][j + 1] * domeR, 1.0f, 0.97f, 0.92f, bandA0, u1, v0, SX[i][j + 1], SY[i][j + 1], SZ[i][j + 1]);
                        emitVertex(buf, mat, SX[i + 1][j + 1] * domeR, SY[i + 1][j + 1] * domeR, SZ[i + 1][j + 1] * domeR, 1.0f, 0.97f, 0.92f, bandA1, u1, v1, SX[i + 1][j + 1], SY[i + 1][j + 1], SZ[i + 1][j + 1]);
                        emitVertex(buf, mat, SX[i + 1][j] * domeR, SY[i + 1][j] * domeR, SZ[i + 1][j] * domeR, 1.0f, 0.97f, 0.92f, bandA1, u0, v1, SX[i + 1][j], SY[i + 1][j], SZ[i + 1][j]);
                    }
                }
            }
        }

        // 2. Floating white condensation ring (Wilson skirt) around mushroom stem (1.3s .. 10.5s)
        if (sec >= 1.3f && sec <= 10.5f) {
            float wt = Mth.clamp((sec - 1.3f) / 9.2f, 0.0f, 1.0f);
            float riseT = 1.0f - (float) Math.pow(1.0 - Mth.clamp(sec / 13.0f, 0.0f, 1.0f), 2.2);
            float ringY = 14.0f + 26.0f * riseT;
            float ringR = 13.0f + 20.0f * (1.0f - (1.0f - wt) * (1.0f - wt));
            float fadeIn = Mth.clamp(wt / 0.16f, 0.0f, 1.0f);
            float fadeOut = Mth.clamp((1.0f - wt) / 0.45f, 0.0f, 1.0f);
            float alpha = fadeIn * fadeOut * 0.68f;
            if (alpha > 0.01f) {
                renderHorizontalPixelRing(buf, mat, ringY, Math.max(4.0f, ringR - 5.5f), ringR + 5.5f,
                        0.96f, 0.97f, 1.0f, alpha, sec * 0.15f, 10);
            }
        }

        poseStack.popPose();
    }

    private static void renderGroundShockwaves(PoseStack poseStack, VertexConsumer buf,
                                               NuclearBombClientState.NuclearBlast blast,
                                               Vec3 camPos, float partialTick) {
        float waveP = blast.getShockwaveProgress(partialTick);
        if (waveP >= 1.0f) {
            return;
        }
        float sec = blast.getSeconds(partialTick);
        float waveR = blast.getShockwaveRadius(partialTick);
        float lifeFade = (float) Math.pow(1.0f - waveP, 1.25);

        poseStack.pushPose();
        poseStack.translate(blast.x - camPos.x, blast.y - camPos.y, blast.z - camPos.z);
        Matrix4f mat = poseStack.last().pose();

        // Primary razor-sharp shockwave front (white -> warm amber)
        float bandHalf = 3.5f + 6.5f * waveP;
        float r1 = 1.0f;
        float g1 = Mth.lerp(waveP, 0.96f, 0.64f);
        float b1 = Mth.lerp(waveP, 0.85f, 0.28f);
        float a1 = Mth.clamp(0.95f * lifeFade, 0.0f, 0.96f);

        renderHorizontalPixelRing(buf, mat, 1.2f, Math.max(0.5f, waveR - bandHalf), waveR + bandHalf * 0.55f,
                r1, g1, b1, a1, -sec * 0.9f, 18);

        // Vertical wall of the shockwave front so it reads dramatically from ground level
        float wallH = 4.5f + 11.0f * (1.0f - waveP * 0.45f);
        renderCylindricalShockWall(buf, mat, waveR, 0.2f, wallH, r1, g1, b1, a1 * 0.68f, -sec * 0.7f, 20);

        // Secondary trailing superheated dust wave
        float r2 = waveR * 0.72f;
        if (r2 > 2.0f) {
            float a2 = Mth.clamp(0.62f * lifeFade, 0.0f, 0.70f);
            renderHorizontalPixelRing(buf, mat, 2.2f, Math.max(0.5f, r2 - bandHalf * 0.85f), r2 + bandHalf * 0.45f,
                    1.0f, 0.56f, 0.18f, a2, sec * 0.6f, 14);
        }

        poseStack.popPose();
    }

    private static void renderPixelSphere(VertexConsumer buf, Matrix4f mat,
                                          float centerY, float rx, float ry,
                                          float r, float g, float b, float alpha,
                                          float uScroll, float vScroll, float uTiles, float vTiles) {
        for (int i = 0; i < SPHERE_LAT; i++) {
            float v0 = ((float) i / SPHERE_LAT) * vTiles + vScroll;
            float v1 = ((float) (i + 1) / SPHERE_LAT) * vTiles + vScroll;
            for (int j = 0; j < SPHERE_LON; j++) {
                float u0 = ((float) j / SPHERE_LON) * uTiles + uScroll;
                float u1 = ((float) (j + 1) / SPHERE_LON) * uTiles + uScroll;

                emitVertex(buf, mat, SX[i][j] * rx, centerY + SY[i][j] * ry, SZ[i][j] * rx, r, g, b, alpha, u0, v0, SX[i][j], SY[i][j], SZ[i][j]);
                emitVertex(buf, mat, SX[i][j + 1] * rx, centerY + SY[i][j + 1] * ry, SZ[i][j + 1] * rx, r, g, b, alpha, u1, v0, SX[i][j + 1], SY[i][j + 1], SZ[i][j + 1]);
                emitVertex(buf, mat, SX[i + 1][j + 1] * rx, centerY + SY[i + 1][j + 1] * ry, SZ[i + 1][j + 1] * rx, r, g, b, alpha, u1, v1, SX[i + 1][j + 1], SY[i + 1][j + 1], SZ[i + 1][j + 1]);
                emitVertex(buf, mat, SX[i + 1][j] * rx, centerY + SY[i + 1][j] * ry, SZ[i + 1][j] * rx, r, g, b, alpha, u0, v1, SX[i + 1][j], SY[i + 1][j], SZ[i + 1][j]);
            }
        }
    }

    private static void renderHorizontalPixelRing(VertexConsumer buf, Matrix4f mat,
                                                  float y, float innerR, float outerR,
                                                  float r, float g, float b, float alpha,
                                                  float uScroll, int uTiles) {
        for (int s = 0; s < RING_SEGMENTS; s++) {
            float a0 = (float) (2.0 * Math.PI * s / RING_SEGMENTS);
            float a1 = (float) (2.0 * Math.PI * (s + 1) / RING_SEGMENTS);
            float u0 = ((float) s / RING_SEGMENTS) * uTiles + uScroll;
            float u1 = ((float) (s + 1) / RING_SEGMENTS) * uTiles + uScroll;
            float c0 = Mth.cos(a0);
            float s0 = Mth.sin(a0);
            float c1 = Mth.cos(a1);
            float s1 = Mth.sin(a1);

            emitVertex(buf, mat, c0 * innerR, y, s0 * innerR, r, g, b, alpha, u0, 1.0f, 0.0f, 1.0f, 0.0f);
            emitVertex(buf, mat, c1 * innerR, y, s1 * innerR, r, g, b, alpha, u1, 1.0f, 0.0f, 1.0f, 0.0f);
            emitVertex(buf, mat, c1 * outerR, y, s1 * outerR, r, g, b, alpha, u1, 0.0f, 0.0f, 1.0f, 0.0f);
            emitVertex(buf, mat, c0 * outerR, y, s0 * outerR, r, g, b, alpha, u0, 0.0f, 0.0f, 1.0f, 0.0f);
        }
    }

    private static void renderCylindricalShockWall(VertexConsumer buf, Matrix4f mat,
                                                   float radius, float yBottom, float yTop,
                                                   float r, float g, float b, float alpha,
                                                   float uScroll, int uTiles) {
        float topRadius = radius * 0.96f;
        for (int s = 0; s < RING_SEGMENTS; s++) {
            float a0 = (float) (2.0 * Math.PI * s / RING_SEGMENTS);
            float a1 = (float) (2.0 * Math.PI * (s + 1) / RING_SEGMENTS);
            float u0 = ((float) s / RING_SEGMENTS) * uTiles + uScroll;
            float u1 = ((float) (s + 1) / RING_SEGMENTS) * uTiles + uScroll;
            float c0 = Mth.cos(a0);
            float s0 = Mth.sin(a0);
            float c1 = Mth.cos(a1);
            float s1 = Mth.sin(a1);

            emitVertex(buf, mat, c0 * radius, yBottom, s0 * radius, r, g, b, alpha, u0, 0.35f, c0, 0.0f, s0);
            emitVertex(buf, mat, c1 * radius, yBottom, s1 * radius, r, g, b, alpha, u1, 0.35f, c1, 0.0f, s1);
            emitVertex(buf, mat, c1 * topRadius, yTop, s1 * topRadius, r, g, b, 0.0f, u1, 1.0f, c1, 0.0f, s1);
            emitVertex(buf, mat, c0 * topRadius, yTop, s0 * topRadius, r, g, b, 0.0f, u0, 1.0f, c0, 0.0f, s0);
        }
    }

    private static void emitVertex(VertexConsumer buf, Matrix4f mat,
                                   float x, float y, float z,
                                   float r, float g, float b, float a,
                                   float u, float v,
                                   float nx, float ny, float nz) {
        buf.addVertex(mat, x, y, z)
                .setColor(r, g, b, a)
                .setUv(u, v)
                .setOverlay(OverlayTexture.NO_OVERLAY)
                .setLight(LightTexture.FULL_BRIGHT)
                .setNormal(nx, ny, nz);
    }
}
