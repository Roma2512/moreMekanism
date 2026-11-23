package ru.vanilaworld.moremekanism.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import org.joml.Matrix4f;
import ru.vanilaworld.moremekanism.Moremekanism;
import ru.vanilaworld.moremekanism.shield.EnergyShieldClientState;
import ru.vanilaworld.moremekanism.shield.EnergyShieldTier;

import java.util.ArrayList;
import java.util.List;

@EventBusSubscriber(modid = Moremekanism.MODID, value = Dist.CLIENT)
public final class EnergyShieldRenderer {

    private static final int LAT_SEGMENTS = 22;
    private static final int LON_SEGMENTS = 36;
    private static final int RING_SEGMENTS = 20;
    private static final int LOCAL_RING_SEGMENTS = 16;
    private static final double MAX_RENDER_DIST_SQ = 96.0 * 96.0;

    private static final float[][] SPHERE_X = new float[LAT_SEGMENTS + 1][LON_SEGMENTS + 1];
    private static final float[][] SPHERE_Y = new float[LAT_SEGMENTS + 1][LON_SEGMENTS + 1];
    private static final float[][] SPHERE_Z = new float[LAT_SEGMENTS + 1][LON_SEGMENTS + 1];

    private static final float[][] VX = new float[LAT_SEGMENTS + 1][LON_SEGMENTS + 1];
    private static final float[][] VY = new float[LAT_SEGMENTS + 1][LON_SEGMENTS + 1];
    private static final float[][] VZ = new float[LAT_SEGMENTS + 1][LON_SEGMENTS + 1];
    private static final float[][] VR = new float[LAT_SEGMENTS + 1][LON_SEGMENTS + 1];
    private static final float[][] VG = new float[LAT_SEGMENTS + 1][LON_SEGMENTS + 1];
    private static final float[][] VB = new float[LAT_SEGMENTS + 1][LON_SEGMENTS + 1];
    private static final float[][] VA = new float[LAT_SEGMENTS + 1][LON_SEGMENTS + 1];
    private static final float[][] V_FRESNEL = new float[LAT_SEGMENTS + 1][LON_SEGMENTS + 1];
    private static final float[][] V_RIPPLE = new float[LAT_SEGMENTS + 1][LON_SEGMENTS + 1];
    private static final float[][] V_SCAN = new float[LAT_SEGMENTS + 1][LON_SEGMENTS + 1];

    static {
        for (int i = 0; i <= LAT_SEGMENTS; i++) {
            double phi = Math.PI * i / LAT_SEGMENTS;
            float sinPhi = (float) Math.sin(phi);
            float cosPhi = (float) Math.cos(phi);
            for (int j = 0; j <= LON_SEGMENTS; j++) {
                double theta = (2.0 * Math.PI * j) / LON_SEGMENTS;
                SPHERE_X[i][j] = sinPhi * (float) Math.cos(theta);
                SPHERE_Y[i][j] = cosPhi;
                SPHERE_Z[i][j] = sinPhi * (float) Math.sin(theta);
            }
        }
    }

    private EnergyShieldRenderer() {
    }

    @SubscribeEvent
    public static void onRenderLevelStage(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_ENTITIES) {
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
        float time = (mc.level.getGameTime() + partialTick) / 20.0f;

        boolean renderedShell = false;
        boolean renderedHex = false;
        boolean renderedBands = false;

        for (Player player : mc.level.players()) {
            if (player.isSpectator() || !player.isAlive()) {
                continue;
            }

            if (player == mc.player && mc.options.getCameraType().isFirstPerson()) {
                continue;
            }

            EnergyShieldClientState.PlayerShieldState state = EnergyShieldClientState.get(player.getId());
            if (state == null || !state.isVisible()) {
                continue;
            }

            EnergyShieldTier tier = state.renderTier;
            if (tier == null) {
                continue;
            }

            double px = Mth.lerp(partialTick, player.xo, player.getX());
            double py = Mth.lerp(partialTick, player.yo, player.getY());
            double pz = Mth.lerp(partialTick, player.zo, player.getZ());

            double dx = px - camPos.x;
            double dy = py - camPos.y;
            double dz = pz - camPos.z;
            if (dx * dx + dy * dy + dz * dz > MAX_RENDER_DIST_SQ) {
                continue;
            }

            EnergyShieldTier.DisplayMode mode = tier.getDisplayMode();
            List<RippleSnapshot> ripples = snapshotRipples(state, partialTick);

            if (mode == EnergyShieldTier.DisplayMode.LOCALIZED_ON_HIT && (ripples == null || ripples.isEmpty())) {
                continue;
            }

            float recoil = state.getImpactRecoil(partialTick);
            float visibility;
            if (mode == EnergyShieldTier.DisplayMode.ALWAYS_ON) {
                visibility = state.getDeployProgress(partialTick);
            } else if (mode == EnergyShieldTier.DisplayMode.FULL_ON_HIT) {
                visibility = state.getHitVisibility(partialTick);
            } else {
                visibility = 1.0f;
            }

            if (visibility <= 0.001f) {
                continue;
            }

            float baseRx;
            float baseRy;
            float centerY;
            Pose pose = player.getPose();
            if (pose == Pose.CROUCHING) {
                baseRx = 0.88f;
                baseRy = 0.96f;
                centerY = 0.78f;
            } else if (pose == Pose.SWIMMING || pose == Pose.FALL_FLYING || pose == Pose.SPIN_ATTACK) {
                baseRx = 0.96f;
                baseRy = 0.74f;
                centerY = 0.48f;
            } else if (pose == Pose.SLEEPING) {
                baseRx = 0.92f;
                baseRy = 0.65f;
                centerY = 0.42f;
            } else {
                baseRx = 0.90f;
                baseRy = 1.18f;
                centerY = 0.98f;
            }

            float breath = 1.0f + 0.012f * Mth.sin(time * 2.6f * tier.getScanSpeed() + player.getId() * 0.7f);
            float recoilScale = 1.0f + recoil * 0.05f;
            float rx;
            float ry;
            if (mode == EnergyShieldTier.DisplayMode.ALWAYS_ON) {
                float easedDeploy = easeOutBack(visibility);
                rx = baseRx * (0.45f + 0.55f * easedDeploy) * breath * recoilScale;
                ry = baseRy * (0.30f + 0.70f * easedDeploy) * breath * recoilScale;
            } else if (mode == EnergyShieldTier.DisplayMode.FULL_ON_HIT) {
                float pop = 0.88f + 0.12f * easeOutBack(visibility);
                rx = baseRx * pop * recoilScale;
                ry = baseRy * pop * recoilScale;
            } else {
                rx = baseRx * 1.02f * recoilScale;
                ry = baseRy * 1.02f * recoilScale;
            }

            float lowEnergyFactor = state.energyRatio < 0.15f
                    ? Mth.clamp((0.15f - state.energyRatio) / 0.15f, 0.0f, 1.0f)
                    : 0.0f;
            float flicker = 1.0f;
            if (lowEnergyFactor > 0.0f) {
                float wave = Mth.sin(time * 24.0f) * Mth.cos(time * 11.0f);
                flicker = 1.0f - lowEnergyFactor * (0.28f + 0.25f * (0.5f + 0.5f * wave));
            }

            float globalAlpha = Mth.clamp(visibility * 1.15f, 0.0f, 1.0f) * flicker;
            boolean localizedMode = (mode == EnergyShieldTier.DisplayMode.LOCALIZED_ON_HIT);

            float relCamX = (float) (camPos.x - px);
            float relCamY = (float) (camPos.y - (py + centerY));
            float relCamZ = (float) (camPos.z - pz);

            poseStack.pushPose();
            poseStack.translate(dx, dy + centerY, dz);

            evaluateDomeVertices(rx, ry, relCamX, relCamY, relCamZ, tier, time,
                    mode == EnergyShieldTier.DisplayMode.ALWAYS_ON ? visibility : 1.0f,
                    lowEnergyFactor, ripples, localizedMode);

            Matrix4f mat = poseStack.last().pose();
            float uScroll = time * 0.045f * tier.getScanSpeed();
            float vScroll = -time * 0.035f * tier.getScanSpeed();

            // Strictly sequential single-buffer passes (1.21.1 BufferSource safety)
            // Pass 1: Translucent pixel-art hex membrane (crisp Minecraft pixels even in daylight)
            VertexConsumer shellBuf = bufferSource.getBuffer(EnergyShieldRenderTypes.shieldHexTranslucent());
            renderPixelHexShell(shellBuf, mat, tier.getUTiling(), tier.getVTiling(), uScroll, vScroll,
                    globalAlpha * 0.52f, localizedMode ? 1.15f : 0.78f, false, localizedMode);
            renderedShell = true;

            // Pass 2: Additive glowing pixel-art hexagonal forcefield lattice (+ secondary shell for Elite/Ultimate)
            VertexConsumer hexBuf = bufferSource.getBuffer(EnergyShieldRenderTypes.shieldHexAdditive());
            renderPixelHexShell(hexBuf, mat, tier.getUTiling(), tier.getVTiling(), uScroll, vScroll,
                    globalAlpha, localizedMode ? 1.25f : 1.0f, false, localizedMode);
            if (tier.hasSecondaryShell()) {
                poseStack.pushPose();
                poseStack.scale(0.962f, 0.968f, 0.962f);
                float secondaryAlpha = tier == EnergyShieldTier.ULTIMATE ? 0.62f : 0.38f;
                renderPixelHexShell(hexBuf, poseStack.last().pose(),
                        tier.getUTiling(), tier.getVTiling(),
                        -uScroll * 1.35f, vScroll * 1.15f,
                        globalAlpha * secondaryAlpha, localizedMode ? 1.05f : 0.85f, true, localizedMode);
                poseStack.popPose();
            }
            renderedHex = true;

            // Pass 3: Pixel-art textured energy rings (gyroscopic / base / localized impact rings)
            VertexConsumer bandBuf = bufferSource.getBuffer(EnergyShieldRenderTypes.shieldBandAdditive());
            if (localizedMode) {
                renderLocalizedImpactRings(bandBuf, poseStack, tier, rx, ry, time, lowEnergyFactor, ripples);
            } else {
                renderGyroscopicRings(bandBuf, poseStack, tier, rx, ry, time, globalAlpha, lowEnergyFactor, recoil);
                renderBaseEmitterRing(bandBuf, poseStack, tier, rx, centerY, time, globalAlpha, lowEnergyFactor);
            }
            renderedBands = true;

            poseStack.popPose();
        }

        if (renderedShell) {
            bufferSource.endBatch(EnergyShieldRenderTypes.shieldHexTranslucent());
        }
        if (renderedHex) {
            bufferSource.endBatch(EnergyShieldRenderTypes.shieldHexAdditive());
        }
        if (renderedBands) {
            bufferSource.endBatch(EnergyShieldRenderTypes.shieldBandAdditive());
        }
    }

    private static List<RippleSnapshot> snapshotRipples(EnergyShieldClientState.PlayerShieldState state, float partialTick) {
        List<RippleSnapshot> list = null;
        synchronized (state.ripples) {
            if (!state.ripples.isEmpty()) {
                list = new ArrayList<>(state.ripples.size());
                for (EnergyShieldClientState.ImpactRipple r : state.ripples) {
                    list.add(new RippleSnapshot(r.dirX, r.dirY, r.dirZ, r.getProgress(partialTick), r.intensity));
                }
            }
        }
        return list;
    }

    private record RippleSnapshot(float dirX, float dirY, float dirZ, float progress, float intensity) {}

    private static void evaluateDomeVertices(float rx, float ry,
                                             float relCamX, float relCamY, float relCamZ,
                                             EnergyShieldTier tier, float time, float deploy,
                                             float lowEnergyFactor, List<RippleSnapshot> ripples,
                                             boolean localizedMode) {
        float pR = tier.getPrimaryR();
        float pG = tier.getPrimaryG();
        float pB = tier.getPrimaryB();
        float sR = tier.getSecondaryR();
        float sG = tier.getSecondaryG();
        float sB = tier.getSecondaryB();

        float scanCycle = (time * 0.62f * tier.getScanSpeed()) % 2.7f;
        float scanY = -1.35f + scanCycle;
        float revealLimit = deploy * 1.18f;

        float invRx = 1.0f / Math.max(0.05f, rx);
        float invRy = 1.0f / Math.max(0.05f, ry);

        for (int i = 0; i <= LAT_SEGMENTS; i++) {
            for (int j = 0; j <= LON_SEGMENTS; j++) {
                float ux = SPHERE_X[i][j];
                float uy = SPHERE_Y[i][j];
                float uz = SPHERE_Z[i][j];

                float x = ux * rx;
                float y = uy * ry;
                float z = uz * rx;

                VX[i][j] = x;
                VY[i][j] = y;
                VZ[i][j] = z;

                float nx = ux * invRx;
                float ny = uy * invRy;
                float nz = uz * invRx;
                float nLen = Mth.sqrt(nx * nx + ny * ny + nz * nz);
                if (nLen > 1.0e-5f) {
                    nx /= nLen;
                    ny /= nLen;
                    nz /= nLen;
                }

                float vx = relCamX - x;
                float vy = relCamY - y;
                float vz = relCamZ - z;
                float vLen = Mth.sqrt(vx * vx + vy * vy + vz * vz);
                float ndotv = 0.0f;
                if (vLen > 1.0e-5f) {
                    ndotv = Math.abs((nx * vx + ny * vy + nz * vz) / vLen);
                }
                float fresnel = Mth.clamp(1.0f - ndotv, 0.0f, 1.0f);
                V_FRESNEL[i][j] = fresnel;

                float scanGlow = 0.0f;
                if (!localizedMode) {
                    float scanDist = Math.abs(uy - scanY);
                    scanGlow = (float) Math.exp(-(scanDist * scanDist) / 0.028);
                }
                V_SCAN[i][j] = scanGlow;

                float rippleGlow = 0.0f;
                float vertexMask;
                float deployEdgeGlow = 0.0f;

                if (localizedMode) {
                    boolean isUltimate = (tier == EnergyShieldTier.ULTIMATE);
                    float patchStart = isUltimate ? 0.21f : 0.32f;
                    float patchSpan = isUltimate ? 0.19f : 0.28f;
                    float edgeSoftness = isUltimate ? 0.08f : 0.105f;
                    double rimDenom = isUltimate ? 0.0045 : 0.007;
                    double ringDenom = isUltimate ? 0.009 : 0.015;
                    double spotDenom = isUltimate ? 0.032 : 0.06;

                    float bestPatchMask = 0.0f;
                    float patchRimBoost = 0.0f;

                    if (ripples != null) {
                        for (RippleSnapshot r : ripples) {
                            float t = r.progress;
                            float life = localizedLifeEnvelope(t);
                            if (life <= 0.001f) {
                                continue;
                            }

                            float dot = Mth.clamp(ux * r.dirX + uy * r.dirY + uz * r.dirZ, -1.0f, 1.0f);
                            float angle = (float) Math.acos(dot);

                            float openT = Mth.clamp(t * 3.4f, 0.0f, 1.0f);
                            float openEase = 1.0f - (1.0f - openT) * (1.0f - openT);
                            float patchRadius = (patchStart + patchSpan * openEase) * (0.92f + 0.10f * Math.min(1.5f, r.intensity));

                            if (angle > patchRadius + edgeSoftness * 2.0f) {
                                continue;
                            }

                            float capMask = smoothstep(patchRadius + edgeSoftness, patchRadius - edgeSoftness, angle) * life;
                            if (capMask > bestPatchMask) {
                                bestPatchMask = capMask;
                            }

                            float rimDist = Math.abs(angle - patchRadius);
                            float rimGlow = (float) Math.exp(-(rimDist * rimDist) / rimDenom) * life * 0.95f;
                            patchRimBoost = Math.max(patchRimBoost, rimGlow);

                            float waveAngle = t * patchRadius * 1.45f;
                            float ringDist = Math.abs(angle - waveAngle);
                            float ring = (float) Math.exp(-(ringDist * ringDist) / ringDenom) * (1.0f - t) * 1.25f;

                            float spotFade = Math.max(0.0f, 1.0f - t * 2.5f);
                            float spot = (float) Math.exp(-(angle * angle) / spotDenom) * spotFade * 1.55f;

                            rippleGlow += (ring + spot) * r.intensity;
                        }
                    }

                    vertexMask = Mth.clamp(bestPatchMask + patchRimBoost * 0.35f, 0.0f, 1.0f);
                    rippleGlow = Mth.clamp(rippleGlow + patchRimBoost * 0.65f, 0.0f, 1.8f);
                } else {
                    if (ripples != null) {
                        for (RippleSnapshot r : ripples) {
                            float dot = Mth.clamp(ux * r.dirX + uy * r.dirY + uz * r.dirZ, -1.0f, 1.0f);
                            float angle = (float) Math.acos(dot);
                            float waveAngle = r.progress * 2.55f;
                            float ringDist = Math.abs(angle - waveAngle);
                            float fade = 1.0f - r.progress;
                            float ring = (float) Math.exp(-(ringDist * ringDist) / 0.055) * fade * fade * 1.35f;
                            float spotFade = Math.max(0.0f, 1.0f - r.progress * 2.6f);
                            float spot = (float) Math.exp(-(angle * angle) / 0.18) * spotFade * 1.4f;
                            rippleGlow += (ring + spot) * r.intensity;
                        }
                    }
                    rippleGlow = Mth.clamp(rippleGlow, 0.0f, 1.6f);

                    float absY = Math.abs(uy);
                    float revealAlpha = 1.0f;
                    if (deploy < 0.999f) {
                        revealAlpha = Mth.clamp((revealLimit - absY) * 5.0f, 0.0f, 1.0f);
                        float edgeDist = Math.abs(absY - revealLimit);
                        deployEdgeGlow = (float) Math.exp(-(edgeDist * edgeDist) / 0.02) * (1.0f - deploy) * 1.4f;
                    }
                    vertexMask = Mth.clamp(revealAlpha + deployEdgeGlow * 0.4f, 0.0f, 1.0f);
                }

                V_RIPPLE[i][j] = rippleGlow;
                VA[i][j] = vertexMask;

                if (vertexMask <= 0.001f) {
                    VR[i][j] = pR;
                    VG[i][j] = pG;
                    VB[i][j] = pB;
                    continue;
                }

                float accentMix = fresnel * 0.42f + scanGlow * 0.45f;
                if (tier.hasPrismaticShift()) {
                    float theta = (float) (2.0 * Math.PI * j / LON_SEGMENTS);
                    float prism = 0.5f + 0.5f * Mth.sin(time * 2.4f + uy * 3.2f + theta * 1.5f);
                    accentMix = Mth.clamp(0.15f + prism * 0.78f, 0.0f, 1.0f);
                } else {
                    accentMix = Mth.clamp(accentMix, 0.0f, 1.0f);
                }

                float r = Mth.lerp(accentMix, pR, sR);
                float g = Mth.lerp(accentMix, pG, sG);
                float b = Mth.lerp(accentMix, pB, sB);

                if (lowEnergyFactor > 0.0f) {
                    float warnMix = lowEnergyFactor * 0.45f;
                    r = Mth.lerp(warnMix, r, 1.0f);
                    g = Mth.lerp(warnMix, g, 0.22f);
                    b = Mth.lerp(warnMix, b, 0.14f);
                }

                float whiteFlare = Mth.clamp(rippleGlow * 0.52f + deployEdgeGlow * 0.55f, 0.0f, 0.90f);
                r = Mth.lerp(whiteFlare, r, 1.0f);
                g = Mth.lerp(whiteFlare, g, 1.0f);
                b = Mth.lerp(whiteFlare, b, 1.0f);

                VR[i][j] = r;
                VG[i][j] = g;
                VB[i][j] = b;
            }
        }
    }

    private static boolean quadIsInvisible(int i, int j) {
        return VA[i][j] <= 0.002f
                && VA[i][j + 1] <= 0.002f
                && VA[i + 1][j + 1] <= 0.002f
                && VA[i + 1][j] <= 0.002f;
    }

    private static void renderPixelHexShell(VertexConsumer buf, Matrix4f mat,
                                            int uTiling, float vTiling,
                                            float uScroll, float vScroll,
                                            float globalAlpha, float intensityScale,
                                            boolean swapChannels, boolean localizedMode) {
        for (int i = 0; i < LAT_SEGMENTS; i++) {
            float v0 = ((float) i / LAT_SEGMENTS) * vTiling + vScroll;
            float v1 = ((float) (i + 1) / LAT_SEGMENTS) * vTiling + vScroll;
            for (int j = 0; j < LON_SEGMENTS; j++) {
                if (quadIsInvisible(i, j)) {
                    continue;
                }
                float u0 = ((float) j / LON_SEGMENTS) * uTiling + uScroll;
                float u1 = ((float) (j + 1) / LON_SEGMENTS) * uTiling + uScroll;

                emitHexVertex(buf, mat, i, j, u0, v0, globalAlpha, intensityScale, swapChannels, localizedMode);
                emitHexVertex(buf, mat, i, j + 1, u1, v0, globalAlpha, intensityScale, swapChannels, localizedMode);
                emitHexVertex(buf, mat, i + 1, j + 1, u1, v1, globalAlpha, intensityScale, swapChannels, localizedMode);
                emitHexVertex(buf, mat, i + 1, j, u0, v1, globalAlpha, intensityScale, swapChannels, localizedMode);
            }
        }
    }

    private static void emitHexVertex(VertexConsumer buf, Matrix4f mat, int i, int j,
                                      float u, float v, float globalAlpha, float intensityScale,
                                      boolean swapChannels, boolean localizedMode) {
        float fresnel = V_FRESNEL[i][j];
        float scan = V_SCAN[i][j];
        float ripple = V_RIPPLE[i][j];

        float poleFade = 0.55f + 0.45f * Mth.sqrt(Math.max(0.0f, 1.0f - SPHERE_Y[i][j] * SPHERE_Y[i][j]));

        float baseAlpha = localizedMode
                ? (0.48f + 0.34f * fresnel + ripple * 0.55f)
                : (0.14f + 0.64f * (float) Math.pow(fresnel, 1.45) + scan * 0.34f + ripple * 0.65f);
        float alpha = Mth.clamp(baseAlpha * poleFade * VA[i][j] * globalAlpha * intensityScale, 0.0f, 0.98f);

        float r = swapChannels ? Mth.lerp(0.35f, VR[i][j], VB[i][j]) : VR[i][j];
        float g = VG[i][j];
        float b = swapChannels ? Mth.lerp(0.35f, VB[i][j], VR[i][j]) : VB[i][j];

        buf.addVertex(mat, VX[i][j], VY[i][j], VZ[i][j])
                .setColor(r, g, b, alpha)
                .setUv(u, v)
                .setOverlay(OverlayTexture.NO_OVERLAY)
                .setLight(LightTexture.FULL_BRIGHT)
                .setNormal(SPHERE_X[i][j], SPHERE_Y[i][j], SPHERE_Z[i][j]);
    }

    private static void renderLocalizedImpactRings(VertexConsumer buf, PoseStack poseStack, EnergyShieldTier tier,
                                                   float rx, float ry, float time, float lowEnergyFactor,
                                                   List<RippleSnapshot> ripples) {
        if (ripples == null || ripples.isEmpty()) {
            return;
        }
        Matrix4f mat = poseStack.last().pose();
        int ringLayers = (tier == EnergyShieldTier.ULTIMATE) ? 2 : 1;
        boolean isUltimate = (tier == EnergyShieldTier.ULTIMATE);

        for (RippleSnapshot r : ripples) {
            float t = r.progress;
            float life = localizedLifeEnvelope(t);
            if (life <= 0.005f) {
                continue;
            }

            float cx = r.dirX * rx * 1.02f;
            float cy = r.dirY * ry * 1.02f;
            float cz = r.dirZ * rx * 1.02f;

            float nx = r.dirX / rx;
            float ny = r.dirY / ry;
            float nz = r.dirZ / rx;
            float nLen = Mth.sqrt(nx * nx + ny * ny + nz * nz);
            if (nLen < 1.0e-5f) {
                continue;
            }
            nx /= nLen;
            ny /= nLen;
            nz /= nLen;

            float tx = Math.abs(ny) < 0.9f ? -nz : 1.0f;
            float ty = 0.0f;
            float tz = Math.abs(ny) < 0.9f ? nx : 0.0f;
            float tLen = Mth.sqrt(tx * tx + ty * ty + tz * tz);
            tx /= tLen;
            ty /= tLen;
            tz /= tLen;

            float bx = ny * tz - nz * ty;
            float by = nz * tx - nx * tz;
            float bz = nx * ty - ny * tx;

            float openT = Mth.clamp(t * 2.8f, 0.0f, 1.0f);
            float openEase = 1.0f - (1.0f - openT) * (1.0f - openT);

            for (int layer = 0; layer < ringLayers; layer++) {
                float ringRadius;
                float halfBand;
                if (isUltimate) {
                    ringRadius = (layer == 0) ? (0.10f + 0.19f * openEase) : (0.06f + 0.12f * openEase);
                    halfBand = (layer == 0) ? 0.042f : 0.034f;
                } else {
                    ringRadius = 0.14f + 0.28f * openEase;
                    halfBand = 0.052f;
                }
                float spinDir = (layer == 0) ? 1.0f : -1.45f;
                float offsetOut = (layer == 0) ? 0.020f : 0.045f;

                float colorMix = (layer == 1) ? 0.75f : 0.22f;
                if (tier.hasPrismaticShift()) {
                    colorMix = 0.5f + 0.5f * Mth.sin(time * 3.0f + layer * 2.2f);
                }
                float cr = Mth.lerp(colorMix, tier.getPrimaryR(), tier.getSecondaryR());
                float cg = Mth.lerp(colorMix, tier.getPrimaryG(), tier.getSecondaryG());
                float cb = Mth.lerp(colorMix, tier.getPrimaryB(), tier.getSecondaryB());

                if (lowEnergyFactor > 0.0f) {
                    cr = Mth.lerp(lowEnergyFactor * 0.45f, cr, 1.0f);
                    cg = Mth.lerp(lowEnergyFactor * 0.45f, cg, 0.25f);
                    cb = Mth.lerp(lowEnergyFactor * 0.45f, cb, 0.15f);
                }

                float flash = Math.max(0.0f, 1.0f - t * 3.0f) * 0.7f;
                cr = Mth.lerp(flash, cr, 1.0f);
                cg = Mth.lerp(flash, cg, 1.0f);
                cb = Mth.lerp(flash, cb, 1.0f);

                float alpha = Mth.clamp((0.76f * life) * Math.min(1.4f, r.intensity), 0.0f, 0.96f);
                float rIn = Math.max(0.01f, ringRadius - halfBand);
                float rOut = ringRadius + halfBand;

                float ox = cx + nx * offsetOut;
                float oy = cy + ny * offsetOut;
                float oz = cz + nz * offsetOut;

                float uScroll = -time * 0.65f * spinDir;
                int uTiles = 2;

                for (int s = 0; s < LOCAL_RING_SEGMENTS; s++) {
                    float a0 = (float) (2.0 * Math.PI * s / LOCAL_RING_SEGMENTS);
                    float a1 = (float) (2.0 * Math.PI * (s + 1) / LOCAL_RING_SEGMENTS);
                    float u0 = ((float) s / LOCAL_RING_SEGMENTS) * uTiles + uScroll;
                    float u1 = ((float) (s + 1) / LOCAL_RING_SEGMENTS) * uTiles + uScroll;

                    float c0 = Mth.cos(a0);
                    float s0 = Mth.sin(a0);
                    float c1 = Mth.cos(a1);
                    float s1 = Mth.sin(a1);

                    float d0x = tx * c0 + bx * s0;
                    float d0y = ty * c0 + by * s0;
                    float d0z = tz * c0 + bz * s0;
                    float d1x = tx * c1 + bx * s1;
                    float d1y = ty * c1 + by * s1;
                    float d1z = tz * c1 + bz * s1;

                    emitBandVertex(buf, mat, ox + d0x * rIn, oy + d0y * rIn, oz + d0z * rIn, cr, cg, cb, alpha, u0, 0.0f);
                    emitBandVertex(buf, mat, ox + d1x * rIn, oy + d1y * rIn, oz + d1z * rIn, cr, cg, cb, alpha, u1, 0.0f);
                    emitBandVertex(buf, mat, ox + d1x * rOut, oy + d1y * rOut, oz + d1z * rOut, cr, cg, cb, alpha, u1, 1.0f);
                    emitBandVertex(buf, mat, ox + d0x * rOut, oy + d0y * rOut, oz + d0z * rOut, cr, cg, cb, alpha, u0, 1.0f);
                }
            }
        }
    }

    private static void renderGyroscopicRings(VertexConsumer buf, PoseStack poseStack, EnergyShieldTier tier,
                                              float rx, float ry, float time, float globalAlpha,
                                              float lowEnergyFactor, float recoil) {
        int ringCount = tier.getRingCount();
        float rBase = Math.max(rx, ry * 0.82f) + 0.085f + recoil * 0.04f;

        for (int k = 0; k < ringCount; k++) {
            poseStack.pushPose();

            float tiltX;
            float tiltZ;
            float spinSpeed;
            float precessionSpeed;
            float ringRadius = rBase + k * 0.055f;
            float halfWidth = 0.075f - k * 0.008f;

            if (k == 0) {
                tiltX = 16.0f + 5.0f * Mth.sin(time * 0.9f);
                tiltZ = 8.0f * Mth.cos(time * 0.7f);
                spinSpeed = 52.0f * tier.getScanSpeed();
                precessionSpeed = 24.0f;
            } else if (k == 1) {
                tiltX = -34.0f;
                tiltZ = 24.0f;
                spinSpeed = -68.0f * tier.getScanSpeed();
                precessionSpeed = -31.0f;
            } else {
                tiltX = 56.0f;
                tiltZ = -38.0f;
                spinSpeed = 84.0f * tier.getScanSpeed();
                precessionSpeed = 42.0f;
            }

            poseStack.mulPose(Axis.YP.rotationDegrees(time * precessionSpeed + k * 120.0f));
            poseStack.mulPose(Axis.XP.rotationDegrees(tiltX));
            poseStack.mulPose(Axis.ZP.rotationDegrees(tiltZ));
            poseStack.mulPose(Axis.YP.rotationDegrees(time * spinSpeed));

            float colorMix = (k % 2 == 1) ? 0.65f : 0.2f;
            if (tier.hasPrismaticShift()) {
                colorMix = 0.5f + 0.5f * Mth.sin(time * 2.4f + k * 2.1f);
            }
            float cr = Mth.lerp(colorMix, tier.getPrimaryR(), tier.getSecondaryR());
            float cg = Mth.lerp(colorMix, tier.getPrimaryG(), tier.getSecondaryG());
            float cb = Mth.lerp(colorMix, tier.getPrimaryB(), tier.getSecondaryB());

            if (lowEnergyFactor > 0.0f) {
                cr = Mth.lerp(lowEnergyFactor * 0.45f, cr, 1.0f);
                cg = Mth.lerp(lowEnergyFactor * 0.45f, cg, 0.25f);
                cb = Mth.lerp(lowEnergyFactor * 0.45f, cb, 0.15f);
            }

            float flare = Mth.clamp(recoil * 0.55f, 0.0f, 0.7f);
            cr = Mth.lerp(flare, cr, 1.0f);
            cg = Mth.lerp(flare, cg, 1.0f);
            cb = Mth.lerp(flare, cb, 1.0f);

            Matrix4f mat = poseStack.last().pose();
            float alpha = Mth.clamp((0.62f + recoil * 0.35f) * globalAlpha, 0.0f, 0.96f);
            float uScroll = -time * 0.55f * tier.getScanSpeed() + k * 0.33f;
            int uTiles = 4;

            for (int s = 0; s < RING_SEGMENTS; s++) {
                float a0 = (float) (2.0 * Math.PI * s / RING_SEGMENTS);
                float a1 = (float) (2.0 * Math.PI * (s + 1) / RING_SEGMENTS);
                float u0 = ((float) s / RING_SEGMENTS) * uTiles + uScroll;
                float u1 = ((float) (s + 1) / RING_SEGMENTS) * uTiles + uScroll;

                float x0 = Mth.cos(a0) * ringRadius;
                float z0 = Mth.sin(a0) * ringRadius;
                float x1 = Mth.cos(a1) * ringRadius;
                float z1 = Mth.sin(a1) * ringRadius;

                emitBandVertex(buf, mat, x0, -halfWidth, z0, cr, cg, cb, alpha, u0, 0.0f);
                emitBandVertex(buf, mat, x1, -halfWidth, z1, cr, cg, cb, alpha, u1, 0.0f);
                emitBandVertex(buf, mat, x1, halfWidth, z1, cr, cg, cb, alpha, u1, 1.0f);
                emitBandVertex(buf, mat, x0, halfWidth, z0, cr, cg, cb, alpha, u0, 1.0f);
            }

            poseStack.popPose();
        }
    }

    private static void renderBaseEmitterRing(VertexConsumer buf, PoseStack poseStack, EnergyShieldTier tier,
                                              float rx, float centerY, float time, float globalAlpha,
                                              float lowEnergyFactor) {
        poseStack.pushPose();
        poseStack.translate(0.0, -centerY + 0.05, 0.0);

        float innerR = rx * 0.64f;
        float outerR = rx * 1.02f;

        float cr = tier.getPrimaryR();
        float cg = tier.getPrimaryG();
        float cb = tier.getPrimaryB();
        if (lowEnergyFactor > 0.0f) {
            cr = Mth.lerp(lowEnergyFactor * 0.45f, cr, 1.0f);
            cg = Mth.lerp(lowEnergyFactor * 0.45f, cg, 0.25f);
            cb = Mth.lerp(lowEnergyFactor * 0.45f, cb, 0.15f);
        }

        float pulse = 0.75f + 0.25f * Mth.sin(time * 3.2f * tier.getScanSpeed());
        float alpha = Mth.clamp(0.45f * pulse * globalAlpha, 0.0f, 0.78f);
        Matrix4f mat = poseStack.last().pose();
        float uScroll = time * 0.35f;
        int uTiles = 4;

        for (int s = 0; s < RING_SEGMENTS; s++) {
            float a0 = (float) (2.0 * Math.PI * s / RING_SEGMENTS);
            float a1 = (float) (2.0 * Math.PI * (s + 1) / RING_SEGMENTS);
            float u0 = ((float) s / RING_SEGMENTS) * uTiles + uScroll;
            float u1 = ((float) (s + 1) / RING_SEGMENTS) * uTiles + uScroll;

            float c0 = Mth.cos(a0);
            float s0 = Mth.sin(a0);
            float c1 = Mth.cos(a1);
            float s1 = Mth.sin(a1);

            emitBandVertex(buf, mat, c0 * innerR, 0.0f, s0 * innerR, cr, cg, cb, alpha, u0, 0.0f);
            emitBandVertex(buf, mat, c1 * innerR, 0.0f, s1 * innerR, cr, cg, cb, alpha, u1, 0.0f);
            emitBandVertex(buf, mat, c1 * outerR, 0.0f, s1 * outerR, cr, cg, cb, alpha, u1, 1.0f);
            emitBandVertex(buf, mat, c0 * outerR, 0.0f, s0 * outerR, cr, cg, cb, alpha, u0, 1.0f);
        }

        poseStack.popPose();
    }

    private static void emitBandVertex(VertexConsumer buf, Matrix4f mat,
                                       float x, float y, float z,
                                       float r, float g, float b, float a,
                                       float u, float v) {
        buf.addVertex(mat, x, y, z)
                .setColor(r, g, b, a)
                .setUv(u, v)
                .setOverlay(OverlayTexture.NO_OVERLAY)
                .setLight(LightTexture.FULL_BRIGHT)
                .setNormal(0.0f, 1.0f, 0.0f);
    }

    private static float localizedLifeEnvelope(float t) {
        if (t <= 0.0f || t >= 1.0f) {
            return 0.0f;
        }
        if (t < 0.08f) {
            return t / 0.08f;
        }
        if (t <= 0.42f) {
            return 1.0f;
        }
        float fade = (1.0f - t) / 0.58f;
        return (float) Math.pow(Mth.clamp(fade, 0.0f, 1.0f), 1.35);
    }

    private static float smoothstep(float edge0, float edge1, float x) {
        float t = Mth.clamp((x - edge0) / (edge1 - edge0), 0.0f, 1.0f);
        return t * t * (3.0f - 2.0f * t);
    }

    private static float easeOutBack(float t) {
        float clamped = Mth.clamp(t, 0.0f, 1.0f);
        float c1 = 1.15f;
        float c3 = c1 + 1.0f;
        float inv = clamped - 1.0f;
        return 1.0f + c3 * inv * inv * inv + c1 * inv * inv;
    }
}
