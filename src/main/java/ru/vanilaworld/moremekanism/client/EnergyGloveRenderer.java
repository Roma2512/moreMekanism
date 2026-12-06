package ru.vanilaworld.moremekanism.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import org.joml.Matrix4f;
import ru.vanilaworld.moremekanism.Moremekanism;
import ru.vanilaworld.moremekanism.glove.EnergyGloveClientState;
import ru.vanilaworld.moremekanism.glove.EnergyGloveMass;
import ru.vanilaworld.moremekanism.glove.SableGloveCompat;

import java.util.ArrayList;
import java.util.List;

@EventBusSubscriber(modid = Moremekanism.MODID, value = Dist.CLIENT)
public final class EnergyGloveRenderer {

    // Glove signature palette: Neon Magenta (#F485FC) + Electric Cyan (#6FF5FF)
    public static final float PRI_R = 0.957f;
    public static final float PRI_G = 0.522f;
    public static final float PRI_B = 0.988f;

    public static final float SEC_R = 0.435f;
    public static final float SEC_G = 0.961f;
    public static final float SEC_B = 1.000f;

    // Overload / heavy strain palette: Hot Orange-Red (#FF5430)
    public static final float STRAIN_R = 1.000f;
    public static final float STRAIN_G = 0.329f;
    public static final float STRAIN_B = 0.188f;

    private static final int SPHERE_LAT = 14;
    private static final int SPHERE_LON = 24;
    private static final int BEAM_SEGMENTS = 20;
    private static final int RING_SEGMENTS = 18;
    private static final double MAX_RENDER_DIST_SQ = 140.0 * 140.0;

    private static final float[][] SX = new float[SPHERE_LAT + 1][SPHERE_LON + 1];
    private static final float[][] SY = new float[SPHERE_LAT + 1][SPHERE_LON + 1];
    private static final float[][] SZ = new float[SPHERE_LAT + 1][SPHERE_LON + 1];

    private static final double[] BX = new double[BEAM_SEGMENTS + 1];
    private static final double[] BY = new double[BEAM_SEGMENTS + 1];
    private static final double[] BZ = new double[BEAM_SEGMENTS + 1];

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

    private record ActiveHold(Vec3 handPos, Vec3 targetCenter, Vec3 look,
                              float lock, float scrollPulse, float scrollDir,
                              float loadRatio, boolean isLocalFirstPerson) {}

    private EnergyGloveRenderer() {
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

        List<ActiveHold> holds = null;
        for (Player player : mc.level.players()) {
            if (!player.isAlive() || player.isSpectator()) {
                continue;
            }
            EnergyGloveClientState.PlayerGloveState state = EnergyGloveClientState.getPlayerState(player.getId());
            if (state == null || !state.isHoldingAnything()) {
                continue;
            }

            Vec3 targetCenter = null;
            if (state.grabbedEntityId > 0) {
                Entity target = mc.level.getEntity(state.grabbedEntityId);
                if (target != null && target.isAlive()) {
                    targetCenter = new Vec3(
                            Mth.lerp(partialTick, target.xo, target.getX()),
                            Mth.lerp(partialTick, target.yo, target.getY()) + target.getBbHeight() * 0.5,
                            Mth.lerp(partialTick, target.zo, target.getZ())
                    );
                }
            } else if (state.grabbedSubLevelId != null) {
                targetCenter = SableGloveCompat.getSubLevelWorldCenter(mc.level, state.grabbedSubLevelId, partialTick);
            }

            if (targetCenter == null || targetCenter.distanceToSqr(camPos) > MAX_RENDER_DIST_SQ) {
                continue;
            }

            boolean isLocalFirstPerson = (player == mc.player && mc.options.getCameraType().isFirstPerson());
            Vec3 handPos = computeHandPos(player, state.mainHand, isLocalFirstPerson, partialTick, camPos);
            Vec3 look = player.getViewVector(partialTick);

            if (holds == null) {
                holds = new ArrayList<>();
            }
            holds.add(new ActiveHold(handPos, targetCenter, look,
                    state.getLockProgress(partialTick),
                    state.getScrollPulse(partialTick),
                    state.scrollDir,
                    state.loadRatio,
                    isLocalFirstPerson));
        }

        List<EnergyGloveClientState.ThrowBlast> throwBlasts = EnergyGloveClientState.snapshotThrowBlasts();
        List<EnergyGloveClientState.PushShockwave> pushWaves = EnergyGloveClientState.snapshotPushWaves();

        boolean hasHolds = holds != null && !holds.isEmpty();
        boolean hasThrows = !throwBlasts.isEmpty();
        boolean hasPushes = !pushWaves.isEmpty();
        if (!hasHolds && !hasThrows && !hasPushes) {
            return;
        }

        // Strictly sequential single-buffer passes (1.21.1 BufferSource safety)
        // Pass 1: Translucent pixel-art hex shell for AoE Push shockwaves
        if (hasPushes) {
            VertexConsumer shellBuf = bufferSource.getBuffer(EnergyShieldRenderTypes.shieldHexTranslucent());
            for (EnergyGloveClientState.PushShockwave wave : pushWaves) {
                renderPushShockwaveHex(poseStack, shellBuf, wave, camPos, partialTick, time, 0.45f);
            }
            bufferSource.endBatch(EnergyShieldRenderTypes.shieldHexTranslucent());
        }

        // Pass 2: Additive pixel-art hexagonal lattice for AoE Push shockwaves
        if (hasPushes) {
            VertexConsumer hexBuf = bufferSource.getBuffer(EnergyShieldRenderTypes.shieldHexAdditive());
            for (EnergyGloveClientState.PushShockwave wave : pushWaves) {
                renderPushShockwaveHex(poseStack, hexBuf, wave, camPos, partialTick, time, 1.0f);
            }
            bufferSource.endBatch(EnergyShieldRenderTypes.shieldHexAdditive());
        }

        // Pass 3: Pixel-art textured beams, spiral strands, muzzle rings, throw cones & push ground rings
        VertexConsumer bandBuf = bufferSource.getBuffer(EnergyShieldRenderTypes.shieldBandAdditive());
        if (hasHolds) {
            for (ActiveHold h : holds) {
                renderTelekinesisBeam(poseStack, bandBuf, h.handPos, h.targetCenter, h.look, camPos,
                        time, h.lock, h.scrollPulse, h.scrollDir, h.loadRatio, h.isLocalFirstPerson);
            }
        }
        if (hasThrows) {
            for (EnergyGloveClientState.ThrowBlast blast : throwBlasts) {
                renderThrowBlast(poseStack, bandBuf, blast, camPos, partialTick, time);
            }
        }
        if (hasPushes) {
            for (EnergyGloveClientState.PushShockwave wave : pushWaves) {
                renderPushGroundRing(poseStack, bandBuf, wave, camPos, partialTick, time);
            }
        }
        bufferSource.endBatch(EnergyShieldRenderTypes.shieldBandAdditive());
    }

    private static Vec3 computeHandPos(Player player, boolean mainHand,
                                       boolean isLocalFirstPerson, float partialTick, Vec3 camPos) {
        boolean rightHanded = (player.getMainArm() == HumanoidArm.RIGHT);
        float sideSign = (mainHand == rightHanded) ? 1.0f : -1.0f;

        Vec3 look = player.getViewVector(partialTick);
        Vec3 worldUp = new Vec3(0.0, 1.0, 0.0);
        Vec3 right = look.cross(worldUp);
        if (right.lengthSqr() < 1.0e-5) {
            right = new Vec3(1.0, 0.0, 0.0);
        } else {
            right = right.normalize();
        }
        Vec3 up = right.cross(look).normalize();

        if (isLocalFirstPerson) {
            return camPos
                    .add(look.scale(0.68))
                    .add(right.scale(0.32 * sideSign))
                    .add(up.scale(-0.22));
        }

        double px = Mth.lerp(partialTick, player.xo, player.getX());
        double py = Mth.lerp(partialTick, player.yo, player.getY());
        double pz = Mth.lerp(partialTick, player.zo, player.getZ());
        float bodyYawRad = (float) Math.toRadians(Mth.lerp(partialTick, player.yBodyRotO, player.yBodyRot));
        Vec3 bodyRight = new Vec3(-Math.cos(bodyYawRad), 0.0, -Math.sin(bodyYawRad));

        return new Vec3(px, py + player.getBbHeight() * 0.80, pz)
                .add(bodyRight.scale(0.30 * sideSign))
                .add(look.scale(0.68));
    }

    private static void renderTelekinesisBeam(PoseStack poseStack, VertexConsumer bandBuf,
                                              Vec3 startWorld, Vec3 endWorld, Vec3 look, Vec3 camPos,
                                              float time, float lock, float scrollPulse, float scrollDir,
                                              float loadRatio, boolean isLocalFirstPerson) {
        double dist = startWorld.distanceTo(endWorld);
        if (dist < 0.08) {
            return;
        }

        float strain = Mth.clamp(loadRatio, 0.0f, 1.0f);
        float priR = Mth.lerp(strain * 0.92f, PRI_R, STRAIN_R);
        float priG = Mth.lerp(strain * 0.92f, PRI_G, STRAIN_G);
        float priB = Mth.lerp(strain * 0.92f, PRI_B, STRAIN_B);
        float secR = Mth.lerp(strain * 0.85f, SEC_R, 1.000f);
        float secG = Mth.lerp(strain * 0.85f, SEC_G, 0.580f);
        float secB = Mth.lerp(strain * 0.85f, SEC_B, 0.220f);

        double ctrlDist = Math.min(dist * 0.48, 12.0);
        Vec3 ctrlWorld = startWorld.add(look.scale(ctrlDist));

        for (int s = 0; s <= BEAM_SEGMENTS; s++) {
            double t = (double) s / BEAM_SEGMENTS;
            double omt = 1.0 - t;
            double bx = omt * omt * startWorld.x + 2.0 * omt * t * ctrlWorld.x + t * t * endWorld.x - camPos.x;
            double by = omt * omt * startWorld.y + 2.0 * omt * t * ctrlWorld.y + t * t * endWorld.y - camPos.y;
            double bz = omt * omt * startWorld.z + 2.0 * omt * t * ctrlWorld.z + t * t * endWorld.z - camPos.z;
            if (strain > 0.08f && s > 0 && s < BEAM_SEGMENTS) {
                double amp = strain * strain * 0.075 * Math.sin(t * Math.PI);
                bx += Math.sin(time * 42.0 + s * 2.1) * amp;
                by += Math.cos(time * 49.0 + s * 1.7) * amp;
                bz += Math.sin(time * 38.0 - s * 2.3) * amp;
            }
            BX[s] = bx;
            BY[s] = by;
            BZ[s] = bz;
        }

        Matrix4f mat = poseStack.last().pose();
        float normPower = (float) EnergyGloveMass.computeNormalizedPower(dist);
        float powerWidthScale = 0.68f + 0.44f * normPower;
        float powerAlphaScale = 0.62f + 0.38f * normPower;
        float alphaScale = Mth.clamp(lock * 1.15f, 0.0f, 1.0f) * powerAlphaScale;
        float flowDir = scrollPulse > 0.05f ? scrollDir : 1.0f;
        float uTiles = Math.max(2.0f, (float) (dist * 0.85));
        float uScroll = -time * (1.45f + strain * 1.35f) * flowDir;

        for (int s = 0; s < BEAM_SEGMENTS; s++) {
            float t0 = (float) s / BEAM_SEGMENTS;
            float t1 = (float) (s + 1) / BEAM_SEGMENTS;

            float x0 = (float) BX[s];
            float y0 = (float) BY[s];
            float z0 = (float) BZ[s];
            float x1 = (float) BX[s + 1];
            float y1 = (float) BY[s + 1];
            float z1 = (float) BZ[s + 1];

            float dx = x1 - x0;
            float dy = y1 - y0;
            float dz = z1 - z0;
            float len = Mth.sqrt(dx * dx + dy * dy + dz * dz);
            if (len < 1.0e-5f) {
                continue;
            }
            float tx = dx / len;
            float ty = dy / len;
            float tz = dz / len;

            float ux = Math.abs(ty) < 0.9f ? -tz : 1.0f;
            float uy = 0.0f;
            float uz = Math.abs(ty) < 0.9f ? tx : 0.0f;
            float uLen = Mth.sqrt(ux * ux + uy * uy + uz * uz);
            ux /= uLen;
            uy /= uLen;
            uz /= uLen;

            float vx = ty * uz - tz * uy;
            float vy = tz * ux - tx * uz;
            float vz = tx * uy - ty * ux;

            float endFade0 = (isLocalFirstPerson && t0 < 0.12f) ? (0.45f + 0.55f * (t0 / 0.12f)) : 1.0f;
            float endFade1 = (isLocalFirstPerson && t1 < 0.12f) ? (0.45f + 0.55f * (t1 / 0.12f)) : 1.0f;
            if (t0 > 0.85f) {
                endFade0 *= (1.0f - (t0 - 0.85f) / 0.15f);
            }
            if (t1 > 0.85f) {
                endFade1 *= (1.0f - (t1 - 0.85f) / 0.15f);
            }

            float mix0 = 0.5f + 0.5f * Mth.sin(t0 * 6.0f - time * 4.5f);
            float mix1 = 0.5f + 0.5f * Mth.sin(t1 * 6.0f - time * 4.5f);

            float r0 = Mth.lerp(mix0, priR, secR);
            float g0 = Mth.lerp(mix0, priG, secG);
            float b0 = Mth.lerp(mix0, priB, secB);
            float r1 = Mth.lerp(mix1, priR, secR);
            float g1 = Mth.lerp(mix1, priG, secG);
            float b1 = Mth.lerp(mix1, priB, secB);

            float u0 = t0 * uTiles + uScroll;
            float u1 = t1 * uTiles + uScroll;

            float beamW = (0.105f + scrollPulse * 0.04f + strain * 0.025f) * powerWidthScale;
            float beamA0 = Mth.clamp((0.82f + scrollPulse * 0.25f) * alphaScale * endFade0, 0.0f, 0.98f);
            float beamA1 = Mth.clamp((0.82f + scrollPulse * 0.25f) * alphaScale * endFade1, 0.0f, 0.98f);

            // Pixel-art textured crossed energy beam ribbons
            emitTexturedBeamRibbon(bandBuf, mat, x0, y0, z0, x1, y1, z1, ux * beamW, uy * beamW, uz * beamW, r0, g0, b0, beamA0, r1, g1, b1, beamA1, u0, u1);
            emitTexturedBeamRibbon(bandBuf, mat, x0, y0, z0, x1, y1, z1, vx * beamW, vy * beamW, vz * beamW, r0, g0, b0, beamA0, r1, g1, b1, beamA1, u0, u1);

            // Twin pixel-art helical strands spiraling around the beam
            for (int h = 0; h < 2; h++) {
                float phase = h * Mth.PI;
                float ang0 = t0 * 14.0f - time * (7.0f + strain * 5.0f) * flowDir + phase;
                float ang1 = t1 * 14.0f - time * (7.0f + strain * 5.0f) * flowDir + phase;

                float rad0 = (0.050f + 0.085f * Mth.sin(t0 * Mth.PI)) * (1.0f + scrollPulse * 0.3f);
                float rad1 = (0.050f + 0.085f * Mth.sin(t1 * Mth.PI)) * (1.0f + scrollPulse * 0.3f);

                float hx0 = x0 + (ux * Mth.cos(ang0) + vx * Mth.sin(ang0)) * rad0;
                float hy0 = y0 + (uy * Mth.cos(ang0) + vy * Mth.sin(ang0)) * rad0;
                float hz0 = z0 + (uz * Mth.cos(ang0) + vz * Mth.sin(ang0)) * rad0;

                float hx1 = x1 + (ux * Mth.cos(ang1) + vx * Mth.sin(ang1)) * rad1;
                float hy1 = y1 + (uy * Mth.cos(ang1) + vy * Mth.sin(ang1)) * rad1;
                float hz1 = z1 + (uz * Mth.cos(ang1) + vz * Mth.sin(ang1)) * rad1;

                float sr = (h == 0) ? priR : secR;
                float sg = (h == 0) ? priG : secG;
                float sb = (h == 0) ? priB : secB;
                float sa0 = Mth.clamp(0.68f * alphaScale * endFade0, 0.0f, 0.92f);
                float sa1 = Mth.clamp(0.68f * alphaScale * endFade1, 0.0f, 0.92f);
                float sw = 0.036f * powerWidthScale;

                emitTexturedBeamRibbon(bandBuf, mat, hx0, hy0, hz0, hx1, hy1, hz1, ux * sw, uy * sw, uz * sw, sr, sg, sb, sa0, sr, sg, sb, sa1, u0 * 1.2f, u1 * 1.2f);
                emitTexturedBeamRibbon(bandBuf, mat, hx0, hy0, hz0, hx1, hy1, hz1, vx * sw, vy * sw, vz * sw, sr, sg, sb, sa0, sr, sg, sb, sa1, u0 * 1.2f, u1 * 1.2f);
            }
        }

        // Pixel-art muzzle ring right at the glove
        float muzzleR = isLocalFirstPerson ? 0.085f : 0.14f;
        renderPixelOrientedRing(
                bandBuf, mat,
                (float) (startWorld.x - camPos.x),
                (float) (startWorld.y - camPos.y),
                (float) (startWorld.z - camPos.z),
                (float) look.x, (float) look.y, (float) look.z,
                muzzleR * (0.7f + 0.3f * lock),
                muzzleR * 0.45f,
                priR, priG, priB,
                Mth.clamp(0.75f * alphaScale, 0.0f, 0.94f),
                time * 0.8f, 2
        );
    }

    private static void renderThrowBlast(PoseStack poseStack, VertexConsumer bandBuf,
                                         EnergyGloveClientState.ThrowBlast blast,
                                         Vec3 camPos, float partialTick, float time) {
        float t = blast.getProgress(partialTick);
        if (t >= 1.0f) {
            return;
        }
        Matrix4f mat = poseStack.last().pose();
        float fade = (1.0f - t) * (1.0f - t);

        for (int k = 0; k < 3; k++) {
            float kt = Mth.clamp((t - k * 0.08f) / 0.84f, 0.0f, 1.0f);
            if (kt <= 0.0f || kt >= 1.0f) {
                continue;
            }
            float ease = 1.0f - (1.0f - kt) * (1.0f - kt);
            float kFade = (1.0f - kt) * (1.0f - kt);

            double distAhead = -0.25 + k * 0.55 + ease * 2.6;
            float rx = (float) (blast.targetX + blast.dirX * distAhead - camPos.x);
            float ry = (float) (blast.targetY + blast.dirY * distAhead - camPos.y);
            float rz = (float) (blast.targetZ + blast.dirZ * distAhead - camPos.z);

            float radius = (0.30f + 0.95f * ease) * (1.0f - k * 0.12f);
            float halfBand = 0.11f * (1.0f - 0.35f * kt);

            float mix = Mth.clamp(kt * 0.85f + k * 0.18f, 0.0f, 1.0f);
            float cr = Mth.lerp(kFade * 0.45f, Mth.lerp(mix, PRI_R, SEC_R), 1.0f);
            float cg = Mth.lerp(kFade * 0.45f, Mth.lerp(mix, PRI_G, SEC_G), 1.0f);
            float cb = Mth.lerp(kFade * 0.45f, Mth.lerp(mix, PRI_B, SEC_B), 1.0f);

            renderPixelOrientedRing(bandBuf, mat, rx, ry, rz,
                    blast.dirX, blast.dirY, blast.dirZ,
                    radius, halfBand, cr, cg, cb,
                    Mth.clamp(0.92f * kFade, 0.0f, 0.98f),
                    time * (k % 2 == 0 ? 1.1f : -1.1f), 3);
        }

        if (t < 0.45f) {
            float lineAlpha = (1.0f - t / 0.45f) * 0.85f;
            float sx = (float) (blast.handX - camPos.x);
            float sy = (float) (blast.handY - camPos.y);
            float sz = (float) (blast.handZ - camPos.z);
            float ex = (float) (blast.targetX + blast.dirX * 1.4 - camPos.x);
            float ey = (float) (blast.targetY + blast.dirY * 1.4 - camPos.y);
            float ez = (float) (blast.targetZ + blast.dirZ * 1.4 - camPos.z);

            float dx = ex - sx;
            float dy = ey - sy;
            float dz = ez - sz;
            float len = Mth.sqrt(dx * dx + dy * dy + dz * dz);
            if (len > 0.05f) {
                float tx = dx / len;
                float ty = dy / len;
                float tz = dz / len;
                float ux = Math.abs(ty) < 0.9f ? -tz : 1.0f;
                float uy = 0.0f;
                float uz = Math.abs(ty) < 0.9f ? tx : 0.0f;
                float uLen = Mth.sqrt(ux * ux + uy * uy + uz * uz);
                ux /= uLen;
                uy /= uLen;
                uz /= uLen;
                float vx = ty * uz - tz * uy;
                float vy = tz * ux - tx * uz;
                float vz = tx * uy - ty * ux;

                float w = 0.09f + 0.08f * fade;
                float uSpan = Math.max(1.0f, len * 0.9f);
                emitTexturedBeamRibbon(bandBuf, mat, sx, sy, sz, ex, ey, ez, ux * w, uy * w, uz * w, 1.0f, 0.88f, 1.0f, lineAlpha, SEC_R, SEC_G, SEC_B, 0.0f, -time * 2.0f, uSpan - time * 2.0f);
                emitTexturedBeamRibbon(bandBuf, mat, sx, sy, sz, ex, ey, ez, vx * w, vy * w, vz * w, 1.0f, 0.88f, 1.0f, lineAlpha, SEC_R, SEC_G, SEC_B, 0.0f, -time * 2.0f, uSpan - time * 2.0f);
            }
        }
    }

    private static void renderPushShockwaveHex(PoseStack poseStack, VertexConsumer hexBuf,
                                               EnergyGloveClientState.PushShockwave wave,
                                               Vec3 camPos, float partialTick, float time, float alphaMult) {
        float t = wave.getProgress(partialTick);
        if (t >= 1.0f) {
            return;
        }
        float ease = 1.0f - (float) Math.pow(1.0f - t, 2.6);
        float radius = 0.65f + 4.85f * ease;
        float lifeFade = (float) Math.pow(1.0f - t, 1.45) * alphaMult;
        float relCamX = (float) (camPos.x - wave.x);
        float relCamY = (float) (camPos.y - wave.y);
        float relCamZ = (float) (camPos.z - wave.z);

        float flash = Math.max(0.0f, 1.0f - t * 2.8f);
        float mix = Mth.clamp(t * 0.9f, 0.0f, 1.0f);
        float r = Mth.lerp(flash * 0.65f, Mth.lerp(mix, PRI_R, SEC_R), 1.0f);
        float g = Mth.lerp(flash * 0.65f, Mth.lerp(mix, PRI_G, SEC_G), 1.0f);
        float b = Mth.lerp(flash * 0.65f, Mth.lerp(mix, PRI_B, SEC_B), 1.0f);

        int uTile = 8;
        float vTile = 5.0f;
        float uScroll = time * 0.12f;
        float vScroll = -t * 0.6f;

        poseStack.pushPose();
        poseStack.translate(wave.x - camPos.x, wave.y - camPos.y, wave.z - camPos.z);
        Matrix4f mat = poseStack.last().pose();

        for (int i = 0; i < SPHERE_LAT; i++) {
            float v0 = ((float) i / SPHERE_LAT) * vTile + vScroll;
            float v1 = ((float) (i + 1) / SPHERE_LAT) * vTile + vScroll;
            for (int j = 0; j < SPHERE_LON; j++) {
                float u0 = ((float) j / SPHERE_LON) * uTile + uScroll;
                float u1 = ((float) (j + 1) / SPHERE_LON) * uTile + uScroll;

                emitShockwaveHexVertex(hexBuf, mat, i, j, radius, relCamX, relCamY, relCamZ, u0, v0, r, g, b, lifeFade);
                emitShockwaveHexVertex(hexBuf, mat, i, j + 1, radius, relCamX, relCamY, relCamZ, u1, v0, r, g, b, lifeFade);
                emitShockwaveHexVertex(hexBuf, mat, i + 1, j + 1, radius, relCamX, relCamY, relCamZ, u1, v1, r, g, b, lifeFade);
                emitShockwaveHexVertex(hexBuf, mat, i + 1, j, radius, relCamX, relCamY, relCamZ, u0, v1, r, g, b, lifeFade);
            }
        }

        poseStack.popPose();
    }

    private static void renderPushGroundRing(PoseStack poseStack, VertexConsumer bandBuf,
                                             EnergyGloveClientState.PushShockwave wave,
                                             Vec3 camPos, float partialTick, float time) {
        float t = wave.getProgress(partialTick);
        if (t >= 1.0f) {
            return;
        }
        float ease = 1.0f - (float) Math.pow(1.0f - t, 2.6);
        float lifeFade = (float) Math.pow(1.0f - t, 1.45);
        float flash = Math.max(0.0f, 1.0f - t * 2.8f);
        float mix = Mth.clamp(t * 0.9f, 0.0f, 1.0f);
        float r = Mth.lerp(flash * 0.65f, Mth.lerp(mix, PRI_R, SEC_R), 1.0f);
        float g = Mth.lerp(flash * 0.65f, Mth.lerp(mix, PRI_G, SEC_G), 1.0f);
        float b = Mth.lerp(flash * 0.65f, Mth.lerp(mix, PRI_B, SEC_B), 1.0f);

        poseStack.pushPose();
        poseStack.translate(wave.x - camPos.x, wave.y - camPos.y, wave.z - camPos.z);
        Matrix4f mat = poseStack.last().pose();

        float groundY = -0.82f;
        float ringR = 0.55f + 5.25f * ease;
        float innerR = Math.max(0.05f, ringR - 0.55f);
        float outerR = ringR + 0.35f;
        float alpha = Mth.clamp(0.92f * lifeFade, 0.0f, 0.96f);
        float uScroll = -time * 0.8f;
        int uTiles = 8;

        for (int s = 0; s < RING_SEGMENTS; s++) {
            float a0 = (float) (2.0 * Math.PI * s / RING_SEGMENTS);
            float a1 = (float) (2.0 * Math.PI * (s + 1) / RING_SEGMENTS);
            float u0 = ((float) s / RING_SEGMENTS) * uTiles + uScroll;
            float u1 = ((float) (s + 1) / RING_SEGMENTS) * uTiles + uScroll;
            float c0 = Mth.cos(a0);
            float s0 = Mth.sin(a0);
            float c1 = Mth.cos(a1);
            float s1 = Mth.sin(a1);

            emitBandVertex(bandBuf, mat, c0 * innerR, groundY, s0 * innerR, r, g, b, alpha, u0, 0.0f);
            emitBandVertex(bandBuf, mat, c1 * innerR, groundY, s1 * innerR, r, g, b, alpha, u1, 0.0f);
            emitBandVertex(bandBuf, mat, c1 * outerR, groundY, s1 * outerR, r, g, b, alpha, u1, 1.0f);
            emitBandVertex(bandBuf, mat, c0 * outerR, groundY, s0 * outerR, r, g, b, alpha, u0, 1.0f);
        }

        poseStack.popPose();
    }

    private static void emitShockwaveHexVertex(VertexConsumer hexBuf, Matrix4f mat,
                                               int i, int j, float radius,
                                               float relCamX, float relCamY, float relCamZ,
                                               float u, float v, float r, float g, float b, float lifeFade) {
        float ux = SX[i][j];
        float uy = SY[i][j];
        float uz = SZ[i][j];
        float x = ux * radius;
        float y = uy * radius;
        float z = uz * radius;

        float vx = relCamX - x;
        float vy = relCamY - y;
        float vz = relCamZ - z;
        float vLen = Mth.sqrt(vx * vx + vy * vy + vz * vz);
        float ndotv = vLen > 1.0e-5f ? Math.abs((ux * vx + uy * vy + uz * vz) / vLen) : 0.0f;
        float fresnel = Mth.clamp(1.0f - ndotv, 0.0f, 1.0f);

        float hexAlpha = Mth.clamp((0.24f + 0.58f * fresnel) * lifeFade, 0.0f, 0.90f);
        hexBuf.addVertex(mat, x, y, z)
                .setColor(r, g, b, hexAlpha)
                .setUv(u, v)
                .setOverlay(OverlayTexture.NO_OVERLAY)
                .setLight(LightTexture.FULL_BRIGHT)
                .setNormal(ux, uy, uz);
    }

    private static void emitTexturedBeamRibbon(VertexConsumer buf, Matrix4f mat,
                                               float x0, float y0, float z0,
                                               float x1, float y1, float z1,
                                               float ox, float oy, float oz,
                                               float r0, float g0, float b0, float a0,
                                               float r1, float g1, float b1, float a1,
                                               float u0, float u1) {
        emitBandVertex(buf, mat, x0 - ox, y0 - oy, z0 - oz, r0, g0, b0, a0, u0, 0.0f);
        emitBandVertex(buf, mat, x0 + ox, y0 + oy, z0 + oz, r0, g0, b0, a0, u0, 1.0f);
        emitBandVertex(buf, mat, x1 + ox, y1 + oy, z1 + oz, r1, g1, b1, a1, u1, 1.0f);
        emitBandVertex(buf, mat, x1 - ox, y1 - oy, z1 - oz, r1, g1, b1, a1, u1, 0.0f);
    }

    private static void renderPixelOrientedRing(VertexConsumer buf, Matrix4f mat,
                                                float cx, float cy, float cz,
                                                float nx, float ny, float nz,
                                                float radius, float halfBand,
                                                float r, float g, float b, float alpha,
                                                float uScroll, int uTiles) {
        float nLen = Mth.sqrt(nx * nx + ny * ny + nz * nz);
        if (nLen < 1.0e-5f) {
            return;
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

            float d0x = tx * c0 + bx * s0;
            float d0y = ty * c0 + by * s0;
            float d0z = tz * c0 + bz * s0;
            float d1x = tx * c1 + bx * s1;
            float d1y = ty * c1 + by * s1;
            float d1z = tz * c1 + bz * s1;

            emitBandVertex(buf, mat, cx + d0x * rIn, cy + d0y * rIn, cz + d0z * rIn, r, g, b, alpha, u0, 0.0f);
            emitBandVertex(buf, mat, cx + d1x * rIn, cy + d1y * rIn, cz + d1z * rIn, r, g, b, alpha, u1, 0.0f);
            emitBandVertex(buf, mat, cx + d1x * rOut, cy + d1y * rOut, cz + d1z * rOut, r, g, b, alpha, u1, 1.0f);
            emitBandVertex(buf, mat, cx + d0x * rOut, cy + d0y * rOut, cz + d0z * rOut, r, g, b, alpha, u0, 1.0f);
        }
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
}
