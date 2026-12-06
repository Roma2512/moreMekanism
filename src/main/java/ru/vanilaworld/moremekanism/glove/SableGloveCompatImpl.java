package ru.vanilaworld.moremekanism.glove;

import dev.ryanhcode.sable.api.physics.handle.RigidBodyHandle;
import dev.ryanhcode.sable.api.physics.mass.MassData;
import dev.ryanhcode.sable.api.sublevel.ServerSubLevelContainer;
import dev.ryanhcode.sable.api.sublevel.SubLevelContainer;
import dev.ryanhcode.sable.companion.ClientSubLevelAccess;
import dev.ryanhcode.sable.companion.SableCompanion;
import dev.ryanhcode.sable.companion.SubLevelAccess;
import dev.ryanhcode.sable.companion.math.BoundingBox3d;
import dev.ryanhcode.sable.companion.math.BoundingBox3dc;
import dev.ryanhcode.sable.companion.math.BoundingBox3ic;
import dev.ryanhcode.sable.companion.math.Pose3dc;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import dev.ryanhcode.sable.sublevel.SubLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3d;
import org.joml.Vector3dc;

import java.util.UUID;

/**
 * Direct Sable 2.x SubLevel integration with mass-based lift resistance, anti prop-surfing,
 * and accurate large-contraption LMB push/throw handling.
 * Only ever classloaded when {@code sable} is present.
 */
final class SableGloveCompatImpl {

    private static final double HOLD_MAX_SPEED = 24.0;
    private static final double HOLD_SPRING_GAIN = 7.0;
    private static final double THROW_SPEED = 36.0;

    private SableGloveCompatImpl() {
    }

    static boolean isBlockInSubLevel(Level level, BlockPos pos) {
        return SableCompanion.INSTANCE.getContaining(level, pos) != null;
    }

    @Nullable
    static SableGloveCompat.SubLevelHit raycastSubLevel(Player player, double maxRange) {
        Level level = player.level();
        Vec3 eyePos = player.getEyePosition();
        Vec3 look = player.getLookAngle();
        Vec3 endPos = eyePos.add(look.scale(maxRange));

        SableGloveCompat.SubLevelHit bestHit = null;
        double closestDist = maxRange;

        // 1. Exact block raycast via Level.clip (Sable hooks Level.clip for SubLevel blocks)
        BlockHitResult blockHit = level.clip(new ClipContext(
                eyePos, endPos, ClipContext.Block.OUTLINE, ClipContext.Fluid.NONE, player
        ));
        if (blockHit.getType() == HitResult.Type.BLOCK) {
            SubLevelAccess access = SableCompanion.INSTANCE.getContaining(level, blockHit.getBlockPos());
            if (access != null) {
                Vec3 hitWorld = access.logicalPose().transformPosition(blockHit.getLocation());
                double dist = eyePos.distanceTo(hitWorld);
                if (dist < closestDist) {
                    Vec3 center = computeAccessWorldCenter(access, 1.0f);
                    double mass = readAccessMass(access);
                    closestDist = dist;
                    bestHit = new SableGloveCompat.SubLevelHit(access.getUniqueId(), hitWorld, center, dist, mass);
                }
            }
        }

        // 2. Fallback: bounding-box raycast over all SubLevels intersecting the ray AABB
        SubLevelContainer container = SubLevelContainer.getContainer(level);
        if (container != null) {
            AABB rayBounds = new AABB(eyePos, endPos).inflate(1.0);
            for (SubLevel subLevel : container.queryIntersecting(new BoundingBox3d(rayBounds))) {
                if (subLevel == null || subLevel.isRemoved()) {
                    continue;
                }
                BoundingBox3dc bb = subLevel.boundingBox();
                if (bb == null) {
                    continue;
                }
                AABB worldBox = bb.toMojang();
                Vec3 hit = worldBox.clip(eyePos, endPos).orElse(null);
                if (hit != null) {
                    double dist = eyePos.distanceTo(hit);
                    if (dist < closestDist) {
                        Vec3 center = computeSubLevelWorldCenter(subLevel, 1.0f);
                        double mass = readAccessMass(subLevel);
                        closestDist = dist;
                        bestHit = new SableGloveCompat.SubLevelHit(subLevel.getUniqueId(), hit, center, dist, mass);
                    }
                }
            }
        }

        return bestHit;
    }

    @Nullable
    static Vec3 getSubLevelWorldCenter(Level level, UUID subLevelId, float partialTick) {
        SubLevelContainer container = SubLevelContainer.getContainer(level);
        if (container == null) {
            return null;
        }
        SubLevel subLevel = container.getSubLevel(subLevelId);
        if (subLevel == null || subLevel.isRemoved()) {
            return null;
        }
        return computeSubLevelWorldCenter(subLevel, partialTick);
    }

    static double getSubLevelMass(ServerLevel level, UUID subLevelId) {
        ServerSubLevel subLevel = getServerSubLevel(level, subLevelId);
        if (subLevel == null || subLevel.isRemoved()) {
            return -1.0;
        }
        return readAccessMass(subLevel);
    }

    static boolean tickHoldSubLevel(ServerLevel level, UUID subLevelId, Vec3 targetWorldPos,
                                    double maxRange, Vec3 playerEyePos) {
        ServerSubLevel subLevel = getServerSubLevel(level, subLevelId);
        if (subLevel == null || subLevel.isRemoved()) {
            return false;
        }

        double mass = readAccessMass(subLevel);
        Vec3 currentCenter = computeSubLevelWorldCenter(subLevel, 1.0f);
        double actualDist = currentCenter.distanceTo(playerEyePos);
        if (actualDist > maxRange) {
            return false;
        }
        if (EnergyGloveMass.isTooHeavyToHold(mass, actualDist)) {
            return false;
        }

        RigidBodyHandle handle = RigidBodyHandle.of(subLevel);
        if (handle == null || !handle.isValid()) {
            return false;
        }

        float load = EnergyGloveMass.computeLoadRatio(mass, actualDist);
        double mobility = EnergyGloveMass.computeMobilityFactor(mass, actualDist);
        double speedMult = EnergyGloveMass.computeHoldSpeedMultiplier(actualDist);
        double control = EnergyGloveMass.computeHoldControlFactor(actualDist);

        // Close range delivers crisp, high-power pulls; heavier or more distant SubLevels lag & weaken
        double maxSpeed = (2.2 + (HOLD_MAX_SPEED - 2.2) * mobility) * speedMult;
        double springGain = (1.25 + (HOLD_SPRING_GAIN - 1.25) * mobility) * speedMult;
        double responsiveness = Mth.clamp((0.22 + 0.63 * mobility) * control, 0.12, 0.90);
        double angularDamp = -Mth.clamp((0.12 + 0.33 * mobility) * control, 0.08, 0.55);

        Vector3d error = new Vector3d(
                targetWorldPos.x - currentCenter.x,
                targetWorldPos.y - currentCenter.y,
                targetWorldPos.z - currentCenter.z
        );

        Vector3d desiredVel = new Vector3d(error).mul(springGain);
        double speed = desiredVel.length();
        if (speed > maxSpeed) {
            desiredVel.mul(maxSpeed / speed);
        }

        // Gravity compensation weakens slightly near absolute mass limit so colossal objects visibly sag
        double gravityComp = 0.52;
        if (load > 0.78f) {
            gravityComp *= Math.max(0.15, 1.0 - (load - 0.78) * 3.0);
        }
        desiredVel.y += gravityComp;

        Vector3d curLin = handle.getLinearVelocity(new Vector3d());
        Vector3d curAng = handle.getAngularVelocity(new Vector3d());

        Vector3d linDelta = desiredVel.sub(curLin).mul(responsiveness);
        Vector3d angDelta = curAng.mul(angularDamp);

        handle.addLinearAndAngularVelocity(linDelta, angDelta);
        return true;
    }

    @Nullable
    static Vec3 throwSubLevel(ServerLevel level, UUID subLevelId, Vec3 lookVec, Vec3 playerEyePos) {
        ServerSubLevel subLevel = getServerSubLevel(level, subLevelId);
        if (subLevel == null || subLevel.isRemoved()) {
            return null;
        }

        double mass = readAccessMass(subLevel);
        Vec3 center = computeSubLevelWorldCenter(subLevel, 1.0f);
        double actualDist = center.distanceTo(playerEyePos);
        if (EnergyGloveMass.isTooHeavyToHold(mass, actualDist)) {
            return null;
        }

        RigidBodyHandle handle = RigidBodyHandle.of(subLevel);
        if (handle == null || !handle.isValid()) {
            return null;
        }

        double throwMult = EnergyGloveMass.computeThrowMultiplier(mass, actualDist);

        Vector3d curLin = handle.getLinearVelocity(new Vector3d());
        Vector3d throwVel = new Vector3d(lookVec.x, lookVec.y, lookVec.z).normalize().mul(THROW_SPEED * throwMult);
        Vector3d linDelta = throwVel.sub(curLin);

        handle.addLinearAndAngularVelocity(linDelta, new Vector3d());
        return center;
    }

    static void pushNearbySubLevels(ServerLevel level, Player player, double radius, double pushStrength) {
        ServerSubLevelContainer container = SubLevelContainer.getContainer(level);
        if (container == null) {
            return;
        }

        AABB area = player.getBoundingBox().inflate(radius + 1.0);
        SubLevelAccess standingOn = SableCompanion.INSTANCE.getTrackingOrVehicleSubLevel(player);
        Vec3 playerOrigin = player.position().add(0.0, player.getBbHeight() * 0.5, 0.0);

        for (SubLevel subLevel : container.queryIntersecting(new BoundingBox3d(area))) {
            if (!(subLevel instanceof ServerSubLevel serverSub) || serverSub.isRemoved()) {
                continue;
            }
            if (standingOn != null && standingOn.getUniqueId().equals(serverSub.getUniqueId())) {
                continue;
            }

            double mass = readAccessMass(serverSub);
            if (mass >= EnergyGloveMass.getEffectiveMaxLiftMass(0.0)) {
                continue;
            }

            // Find the closest actual solid block of the SubLevel within push radius
            // (prevents phantom pushes on empty corners of large/rotated AABBs and gives accurate push direction)
            Vec3 closestBlockWorld = findClosestSolidBlockWorldPos(level, serverSub, playerOrigin, radius);
            if (closestBlockWorld == null) {
                continue;
            }
            double realDist = playerOrigin.distanceTo(closestBlockWorld);
            if (realDist > radius) {
                continue;
            }

            double massMult = EnergyGloveMass.computePushMultiplier(mass, realDist);
            if (massMult <= 0.005) {
                continue;
            }

            RigidBodyHandle handle = RigidBodyHandle.of(serverSub);
            if (handle == null || !handle.isValid()) {
                continue;
            }

            Vec3 pushVec = closestBlockWorld.subtract(playerOrigin);
            double horizSq = pushVec.x * pushVec.x + pushVec.z * pushVec.z;
            if (pushVec.lengthSqr() < 0.04 || horizSq < 0.01) {
                Vec3 look = player.getLookAngle();
                pushVec = new Vec3(look.x, look.y * 0.25, look.z);
                if (pushVec.lengthSqr() < 1.0e-4) {
                    pushVec = new Vec3(0.0, 0.0, 1.0);
                }
            }
            pushVec = pushVec.normalize();

            float load = EnergyGloveMass.computeLoadRatio(mass, realDist);
            double distanceFalloff = EnergyGloveMass.computePushFalloff(realDist, radius);
            double finalSpeed = pushStrength * 3.4 * distanceFalloff * massMult;
            // Heavy contraptions do not launch skyward; vertical lift fades out smoothly with mass
            double verticalLift = 0.36 * (1.0 - load) * (1.0 - load);

            Vector3d velDelta = new Vector3d(
                    pushVec.x * finalSpeed,
                    (pushVec.y * 0.25 + verticalLift) * finalSpeed,
                    pushVec.z * finalSpeed
            );
            handle.addLinearAndAngularVelocity(velDelta, new Vector3d());
        }
    }

    @Nullable
    private static Vec3 findClosestSolidBlockWorldPos(ServerLevel level, ServerSubLevel serverSub, Vec3 worldOrigin, double maxRadius) {
        Pose3dc pose = serverSub.logicalPose();
        if (pose == null) {
            return null;
        }
        Vec3 localOrigin = pose.transformPositionInverse(worldOrigin);
        int r = (int) Math.ceil(maxRadius) + 1;

        int bx0 = (int) Math.floor(localOrigin.x) - r;
        int by0 = (int) Math.floor(localOrigin.y) - r;
        int bz0 = (int) Math.floor(localOrigin.z) - r;
        int bx1 = (int) Math.floor(localOrigin.x) + r;
        int by1 = (int) Math.floor(localOrigin.y) + r;
        int bz1 = (int) Math.floor(localOrigin.z) + r;

        if (serverSub.getPlot() != null && serverSub.getPlot().getBoundingBox() != null) {
            BoundingBox3ic plotBB = serverSub.getPlot().getBoundingBox();
            bx0 = Math.max(bx0, plotBB.minX());
            by0 = Math.max(by0, plotBB.minY());
            bz0 = Math.max(bz0, plotBB.minZ());
            bx1 = Math.min(bx1, plotBB.maxX());
            by1 = Math.min(by1, plotBB.maxY());
            bz1 = Math.min(bz1, plotBB.maxZ());
        }
        if (bx0 > bx1 || by0 > by1 || bz0 > bz1) {
            return null;
        }

        double maxDistSq = (maxRadius + 0.87) * (maxRadius + 0.87);
        double bestDistSq = maxDistSq;
        double bestLX = 0.0;
        double bestLY = 0.0;
        double bestLZ = 0.0;
        boolean found = false;

        BlockPos.MutableBlockPos mpos = new BlockPos.MutableBlockPos();
        for (int x = bx0; x <= bx1; x++) {
            double dx = (x + 0.5) - localOrigin.x;
            double dx2 = dx * dx;
            if (dx2 > bestDistSq) continue;
            for (int y = by0; y <= by1; y++) {
                double dy = (y + 0.5) - localOrigin.y;
                double dxy2 = dx2 + dy * dy;
                if (dxy2 > bestDistSq) continue;
                for (int z = bz0; z <= bz1; z++) {
                    double dz = (z + 0.5) - localOrigin.z;
                    double d2 = dxy2 + dz * dz;
                    if (d2 >= bestDistSq) continue;

                    mpos.set(x, y, z);
                    BlockState st = level.getBlockState(mpos);
                    if (!st.isAir() && !st.getCollisionShape(level, mpos).isEmpty()) {
                        bestDistSq = d2;
                        bestLX = x + 0.5;
                        bestLY = y + 0.5;
                        bestLZ = z + 0.5;
                        found = true;
                    }
                }
            }
        }

        if (!found) {
            return null;
        }
        return pose.transformPosition(new Vec3(bestLX, bestLY, bestLZ));
    }

    private static double readAccessMass(SubLevelAccess access) {
        if (access instanceof ServerSubLevel serverSub) {
            MassData mass = serverSub.getMassTracker();
            if (mass != null && !mass.isInvalid()) {
                return Math.max(0.5, mass.getMass());
            }
        }
        BoundingBox3dc bb = access.boundingBox();
        return bb != null ? Math.max(1.0, bb.volume() * 0.5) : 1.0;
    }

    @Nullable
    private static ServerSubLevel getServerSubLevel(ServerLevel level, UUID id) {
        ServerSubLevelContainer container = SubLevelContainer.getContainer(level);
        if (container == null) {
            return null;
        }
        SubLevel sub = container.getSubLevel(id);
        return (sub instanceof ServerSubLevel serverSub) ? serverSub : null;
    }

    private static Vec3 computeSubLevelWorldCenter(SubLevel subLevel, float partialTick) {
        if (subLevel instanceof ServerSubLevel serverSub) {
            MassData mass = serverSub.getMassTracker();
            if (mass != null && !mass.isInvalid()) {
                Vector3dc com = mass.getCenterOfMass();
                Vector3d world = serverSub.logicalPose().transformPosition(new Vector3d(com));
                return new Vec3(world.x, world.y, world.z);
            }
        }

        if (subLevel instanceof ClientSubLevelAccess clientAccess) {
            Pose3dc pose = clientAccess.renderPose(partialTick);
            if (pose != null && subLevel.getPlot() != null) {
                BoundingBox3ic localBounds = subLevel.getPlot().getBoundingBox();
                if (localBounds != null) {
                    Vector3d localCenter = new Vector3d(
                            (localBounds.minX() + localBounds.maxX()) * 0.5,
                            (localBounds.minY() + localBounds.maxY()) * 0.5,
                            (localBounds.minZ() + localBounds.maxZ()) * 0.5
                    );
                    Vector3d world = pose.transformPosition(localCenter);
                    return new Vec3(world.x, world.y, world.z);
                }
            }
        }

        return computeAccessWorldCenter(subLevel, partialTick);
    }

    private static Vec3 computeAccessWorldCenter(SubLevelAccess access, float partialTick) {
        BoundingBox3dc bb = access.boundingBox();
        if (bb != null) {
            Vector3d c = bb.center();
            return new Vec3(c.x, c.y, c.z);
        }
        Pose3dc pose = (access instanceof ClientSubLevelAccess client)
                ? client.renderPose(partialTick)
                : access.logicalPose();
        Vector3dc pos = pose.position();
        return new Vec3(pos.x(), pos.y(), pos.z());
    }
}
