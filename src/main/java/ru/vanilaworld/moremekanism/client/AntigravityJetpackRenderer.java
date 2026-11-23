package ru.vanilaworld.moremekanism.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import org.joml.Matrix4f;
import ru.vanilaworld.moremekanism.Moremekanism;
import ru.vanilaworld.moremekanism.jetpack.AntigravityJetpackClientState;
import ru.vanilaworld.moremekanism.jetpack.AntigravityJetpackNetwork;

import java.util.ArrayList;
import java.util.List;

@EventBusSubscriber(modid = Moremekanism.MODID, value = Dist.CLIENT)
public final class AntigravityJetpackRenderer {

    // Hover antigravity rings palette (emerald mint -> cyan)
    public static final float HOVER_PRI_R = 0.369f;
    public static final float HOVER_PRI_G = 0.988f;
    public static final float HOVER_PRI_B = 0.714f;

    public static final float CYAN_R = 0.290f;
    public static final float CYAN_G = 0.961f;
    public static final float CYAN_B = 0.988f;

    // Elytra pure-white pixel wind ribbon palette
    public static final float WIND_R = 0.97f;
    public static final float WIND_G = 0.99f;
    public static final float WIND_B = 1.00f;

    private static final int RING_SEGMENTS = 16;
    private static final double MAX_RENDER_DIST_SQ = 128.0 * 128.0;

    private record ActiveFlyer(
            AntigravityJetpackClientState.PlayerJetpackState state,
            Vec3 basePos,
            Vec3 leftHand,
            Vec3 rightHand,
            float currentSpeed,
            boolean isFallFlying,
            float hoverAmt,
            boolean isLocalFirstPerson
    ) {}

    public record HandPair(Vec3 leftHand, Vec3 rightHand) {}

    private AntigravityJetpackRenderer() {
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

        List<ActiveFlyer> flyers = null;
        boolean anyHover = false;
        boolean anyWind = false;

        for (Player player : mc.level.players()) {
            if (!player.isAlive() || player.isSpectator()) {
                continue;
            }
            if (!AntigravityJetpackNetwork.hasPoweredJetpack(player)) {
                continue;
            }

            AntigravityJetpackClientState.PlayerJetpackState state =
                    AntigravityJetpackClientState.getPlayerState(player.getId());
            if (state == null) {
                continue;
            }

            float hoverAmt = state.getHoverAmount(partialTick);
            boolean isFallFlying = player.isFallFlying();
            boolean hasTrails = !state.snapshotWingTrails().isEmpty();

            if (hoverAmt <= 0.005f && !isFallFlying && !hasTrails) {
                continue;
            }

            double px = Mth.lerp(partialTick, player.xo, player.getX());
            double py = Mth.lerp(partialTick, player.yo, player.getY());
            double pz = Mth.lerp(partialTick, player.zo, player.getZ());
            Vec3 basePos = new Vec3(px, py, pz);
            if (basePos.distanceToSqr(camPos) > MAX_RENDER_DIST_SQ) {
                continue;
            }

            boolean isLocalFirstPerson = (player == mc.player && mc.options.getCameraType().isFirstPerson());
            HandPair hands = computeElytraHands(player, basePos, partialTick, isLocalFirstPerson);
            float currentSpeed = (float) player.getDeltaMovement().length();

            if (flyers == null) {
                flyers = new ArrayList<>();
            }
            flyers.add(new ActiveFlyer(state, basePos, hands.leftHand, hands.rightHand,
                    currentSpeed, isFallFlying, hoverAmt, isLocalFirstPerson));

            if (hoverAmt > 0.005f && !isLocalFirstPerson) {
                anyHover = true;
            }
            if (isFallFlying || hasTrails) {
                anyWind = true;
            }
        }

        if (flyers == null || flyers.isEmpty()) {
            return;
        }

        Matrix4f mat = poseStack.last().pose();

        // Strictly sequential single-buffer passes (1.21.1 BufferSource safety)
        // Pass 1: Creative / Hover mode — ONLY crisp pixel-art antigravity circles beneath the feet
        if (anyHover) {
            VertexConsumer bandBuf = bufferSource.getBuffer(EnergyShieldRenderTypes.shieldBandAdditive());
            for (ActiveFlyer f : flyers) {
                if (f.hoverAmt > 0.005f && !f.isLocalFirstPerson) {
                    renderHoverRepulsorRings(bandBuf, mat, f, camPos, time);
                }
            }
            bufferSource.endBatch(EnergyShieldRenderTypes.shieldBandAdditive());
        }

        // Pass 2: Elytra mode — ONLY 2 crisp pixel-art white wind ribbons streaming from the hands
        if (anyWind) {
            VertexConsumer windBuf = bufferSource.getBuffer(EnergyShieldRenderTypes.windRibbonPixelTranslucent());
            for (ActiveFlyer f : flyers) {
                renderHandWindStrips(windBuf, mat, f, camPos, time);
            }
            bufferSource.endBatch(EnergyShieldRenderTypes.windRibbonPixelTranslucent());
        }
    }

    public static HandPair computeElytraHands(Player player, Vec3 basePos, float partialTick, boolean isLocalFirstPerson) {
        Vec3 vel = player.getDeltaMovement();
        Vec3 fwd = vel.lengthSqr() > 0.008 ? vel.normalize() : player.getViewVector(partialTick);
        Vec3 worldUp = new Vec3(0.0, 1.0, 0.0);
        Vec3 right = fwd.cross(worldUp);
        if (right.lengthSqr() < 1.0e-4) {
            float yawRad = (float) Math.toRadians(Mth.lerp(partialTick, player.yBodyRotO, player.yBodyRot));
            right = new Vec3(-Math.cos(yawRad), 0.0, -Math.sin(yawRad));
        } else {
            right = right.normalize();
        }
        Vec3 up = right.cross(fwd).normalize();
        Vec3 bodyCenter = basePos.add(0.0, 0.12, 0.0);

        double sideOffset = isLocalFirstPerson ? 0.44 : 0.42;
        double fwdOffset = isLocalFirstPerson ? -0.22 : -0.10;
        double upOffset = isLocalFirstPerson ? -0.14 : -0.05;

        Vec3 anchor = bodyCenter.add(fwd.scale(fwdOffset)).add(up.scale(upOffset));
        Vec3 leftHand = anchor.add(right.scale(-sideOffset));
        Vec3 rightHand = anchor.add(right.scale(sideOffset));
        return new HandPair(leftHand, rightHand);
    }

    /**
     * Creative / Hover mode: ONLY crisp pixel-art descending antigravity circles beneath the boots.
     */
    private static void renderHoverRepulsorRings(VertexConsumer bandBuf, Matrix4f mat,
                                                 ActiveFlyer f, Vec3 camPos, float time) {
        float cx = (float) (f.basePos.x - camPos.x);
        float baseY = (float) (f.basePos.y - camPos.y);
        float cz = (float) (f.basePos.z - camPos.z);

        for (int k = 0; k < 3; k++) {
            float cycle = (time * 1.45f + k / 3.0f) % 1.0f;
            float y = baseY - 0.06f - cycle * 0.68f;
            float radius = (0.34f + cycle * 0.54f) * f.hoverAmt;
            float halfBand = 0.088f * (1.0f - cycle * 0.30f);
            float alpha = Mth.clamp(Mth.sin(cycle * Mth.PI) * 0.85f * f.hoverAmt, 0.0f, 0.94f);

            float r = Mth.lerp(cycle, HOVER_PRI_R, CYAN_R);
            float g = Mth.lerp(cycle, HOVER_PRI_G, CYAN_G);
            float b = Mth.lerp(cycle, HOVER_PRI_B, CYAN_B);

            renderPixelHorizontalRing(bandBuf, mat, cx, y, cz, radius, halfBand, r, g, b, alpha,
                    -time * 0.65f + k * 0.33f, 3);
        }
    }

    /**
     * Elytra mode: 2 crisp pixel-art pure-white wind ribbons originating directly from both hands.
     * Higher speed increases visibility, width, and opacity (less transparent).
     */
    private static void renderHandWindStrips(VertexConsumer windBuf, Matrix4f mat,
                                             ActiveFlyer f, Vec3 camPos, float time) {
        List<AntigravityJetpackClientState.TrailPoint> history = f.state.snapshotWingTrails();
        int histSize = history.size();
        if (histSize == 0) {
            return;
        }

        List<AntigravityJetpackClientState.TrailPoint> points = new ArrayList<>(histSize + 1);
        points.addAll(history);
        if (f.isFallFlying) {
            points.add(new AntigravityJetpackClientState.TrailPoint(
                    f.leftHand.x, f.leftHand.y, f.leftHand.z,
                    f.rightHand.x, f.rightHand.y, f.rightHand.z,
                    f.currentSpeed
            ));
        }

        if (points.size() < 2) {
            return;
        }

        renderSinglePixelHandStrip(windBuf, mat, points, camPos, time, true);
        renderSinglePixelHandStrip(windBuf, mat, points, camPos, time, false);
    }

    private static void renderSinglePixelHandStrip(VertexConsumer buf, Matrix4f mat,
                                                   List<AntigravityJetpackClientState.TrailPoint> points,
                                                   Vec3 camPos, float time, boolean isLeft) {
        int n = points.size();
        float[] px = new float[n];
        float[] py = new float[n];
        float[] pz = new float[n];
        float[] sx = new float[n];
        float[] sy = new float[n];
        float[] sz = new float[n];
        float[] alpha = new float[n];
        float[] uCoord = new float[n];

        float accumDist = 0.0f;
        for (int i = 0; i < n; i++) {
            AntigravityJetpackClientState.TrailPoint pt = points.get(i);
            px[i] = (float) ((isLeft ? pt.lx() : pt.rx()) - camPos.x);
            py[i] = (float) ((isLeft ? pt.ly() : pt.ry()) - camPos.y);
            pz[i] = (float) ((isLeft ? pt.lz() : pt.rz()) - camPos.z);

            if (i > 0) {
                float dx = px[i] - px[i - 1];
                float dy = py[i] - py[i - 1];
                float dz = pz[i] - pz[i - 1];
                float seg = Mth.sqrt(dx * dx + dy * dy + dz * dz);
                if (seg < 10.0f) {
                    accumDist += seg;
                }
            }
            uCoord[i] = accumDist * 0.72f - time * 1.4f + (isLeft ? 0.0f : 0.45f);

            float t = (float) i / (float) (n - 1);
            float speedIntensity = speedToIntensity(pt.speed());
            float tailFade = t * t;
            float tipFade = (t > 0.92f) ? (1.0f - (t - 0.92f) / 0.08f * 0.20f) : 1.0f;

            // Higher speed -> visibly stronger and much less transparent (up to ~0.96 alpha!)
            alpha[i] = Mth.clamp(speedIntensity * 0.96f * tailFade * tipFade, 0.0f, 0.96f);
        }

        for (int i = 0; i < n; i++) {
            int iPrev = Math.max(0, i - 1);
            int iNext = Math.min(n - 1, i + 1);
            float tx = px[iNext] - px[iPrev];
            float ty = py[iNext] - py[iPrev];
            float tz = pz[iNext] - pz[iPrev];
            float tLen = Mth.sqrt(tx * tx + ty * ty + tz * tz);
            if (tLen < 1.0e-5f) {
                sx[i] = 0.0f;
                sy[i] = 0.0f;
                sz[i] = 0.0f;
                continue;
            }
            tx /= tLen;
            ty /= tLen;
            tz /= tLen;

            float vx = -px[i];
            float vy = -py[i];
            float vz = -pz[i];

            float rx = ty * vz - tz * vy;
            float ry = tz * vx - tx * vz;
            float rz = tx * vy - ty * vx;
            float rLen = Mth.sqrt(rx * rx + ry * ry + rz * rz);
            if (rLen < 1.0e-5f) {
                rx = 0.0f;
                ry = 1.0f;
                rz = 0.0f;
                rLen = 1.0f;
            }

            float t = (float) i / (float) (n - 1);
            float speedIntensity = speedToIntensity(points.get(i).speed());
            // Slightly wider half-width so the 16px pixel-art wind streak texture is crisp and legible
            float halfWidth = (0.028f + 0.085f * (0.28f + 0.72f * speedIntensity)) * (0.30f + 0.70f * t);

            sx[i] = (rx / rLen) * halfWidth;
            sy[i] = (ry / rLen) * halfWidth;
            sz[i] = (rz / rLen) * halfWidth;
        }

        for (int i = 0; i < n - 1; i++) {
            if (alpha[i] <= 0.003f && alpha[i + 1] <= 0.003f) {
                continue;
            }
            float dx = px[i + 1] - px[i];
            float dy = py[i + 1] - py[i];
            float dz = pz[i + 1] - pz[i];
            if (dx * dx + dy * dy + dz * dz > 100.0f) {
                continue;
            }

            float a0 = alpha[i];
            float a1 = alpha[i + 1];

            emitPixelVertex(buf, mat, px[i] - sx[i], py[i] - sy[i], pz[i] - sz[i], WIND_R, WIND_G, WIND_B, a0, uCoord[i], 0.0f);
            emitPixelVertex(buf, mat, px[i] + sx[i], py[i] + sy[i], pz[i] + sz[i], WIND_R, WIND_G, WIND_B, a0, uCoord[i], 1.0f);
            emitPixelVertex(buf, mat, px[i + 1] + sx[i + 1], py[i + 1] + sy[i + 1], pz[i + 1] + sz[i + 1], WIND_R, WIND_G, WIND_B, a1, uCoord[i + 1], 1.0f);
            emitPixelVertex(buf, mat, px[i + 1] - sx[i + 1], py[i + 1] - sy[i + 1], pz[i + 1] - sz[i + 1], WIND_R, WIND_G, WIND_B, a1, uCoord[i + 1], 0.0f);
        }
    }

    private static float speedToIntensity(float speed) {
        float norm = Mth.clamp((speed - 0.25f) / 2.25f, 0.0f, 1.0f);
        return (float) Math.pow(norm, 0.85);
    }

    private static void renderPixelHorizontalRing(VertexConsumer buf, Matrix4f mat,
                                                  float cx, float cy, float cz,
                                                  float radius, float halfBand,
                                                  float r, float g, float b, float alpha,
                                                  float uScroll, int uTiles) {
        float rIn = Math.max(0.01f, radius - halfBand);
        float rOut = radius + halfBand;

        for (int s = 0; s < RING_SEGMENTS; s++) {
            float a0 = (float) (2.0 * Math.PI * s / RING_SEGMENTS);
            float a1 = (float) (2.0 * Math.PI * (s + 1) / RING_SEGMENTS);
            float u0 = ((float) s / RING_SEGMENTS) * uTiles + uScroll;
            float u1 = ((float) (s + 1) / RING_SEGMENTS) * uTiles + uScroll;
            float c0 = Mth.cos(a0);
            float s0 = Mth.sin(a0);
            float c1 = Mth.cos(a1);
            float s1 = Mth.sin(a1);

            emitPixelVertex(buf, mat, cx + c0 * rIn, cy, cz + s0 * rIn, r, g, b, alpha, u0, 0.0f);
            emitPixelVertex(buf, mat, cx + c1 * rIn, cy, cz + s1 * rIn, r, g, b, alpha, u1, 0.0f);
            emitPixelVertex(buf, mat, cx + c1 * rOut, cy, cz + s1 * rOut, r, g, b, alpha, u1, 1.0f);
            emitPixelVertex(buf, mat, cx + c0 * rOut, cy, cz + s0 * rOut, r, g, b, alpha, u0, 1.0f);
        }
    }

    private static void emitPixelVertex(VertexConsumer buf, Matrix4f mat,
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
}
