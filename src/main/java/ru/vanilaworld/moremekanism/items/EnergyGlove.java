package ru.vanilaworld.moremekanism.items;

import mekanism.api.energy.IEnergyContainer;
import mekanism.common.item.ItemEnergized;
import mekanism.common.util.StorageUtils;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.item.FallingBlockEntity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Rarity;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.InputEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import ru.vanilaworld.moremekanism.glove.EnergyGloveClientState;
import ru.vanilaworld.moremekanism.glove.EnergyGloveMass;
import ru.vanilaworld.moremekanism.glove.EnergyGloveNetwork;
import ru.vanilaworld.moremekanism.glove.SableGloveCompat;

import java.util.List;
import java.util.UUID;

public class EnergyGlove extends ItemEnergized {

    private static final double GRAB_RANGE = 128.0;
    private static final double MIN_DISTANCE = 1.0;
    private static final double MAX_DISTANCE = 125.0;
    private static final double SCROLL_SPEED = 0.5;
    private static final double MOVE_SPEED = 3;

    public EnergyGlove(Properties properties) {
        super(properties.stacksTo(1).rarity(Rarity.EPIC));
    }

    @Override
    public Component getName(ItemStack stack) {
        return Component.translatable("item.moremekanism.energy_glove").withColor(0xf485fc);
    }

    private static Vec3 getEntityCenter(Entity entity) {
        return entity.position().add(0.0, entity.getBbHeight() * 0.5, 0.0);
    }

    public CompoundTag getOrCreateTag(ItemStack stack) {
        CustomData customData = stack.get(DataComponents.CUSTOM_DATA);
        if (customData != null && !customData.isEmpty()) {
            return customData.copyTag();
        }
        return new CompoundTag();
    }

    public void setTag(ItemStack stack, CompoundTag tag) {
        stack.set(DataComponents.CUSTOM_DATA, CustomData.of(tag));
    }

    public void changeDistance(Player player, double delta) {
        ItemStack gloveStack = null;

        if (player.getMainHandItem().getItem() instanceof EnergyGlove) {
            gloveStack = player.getMainHandItem();
        } else if (player.getOffhandItem().getItem() instanceof EnergyGlove) {
            gloveStack = player.getOffhandItem();
        }

        if (gloveStack == null) return;

        CompoundTag tag = getOrCreateTag(gloveStack);
        double current = tag.getDouble("entityDistance");
        if (current == 0) current = 1.0;
        double newDistance = current + (delta * SCROLL_SPEED);
        newDistance = Math.max(MIN_DISTANCE, Math.min(MAX_DISTANCE, newDistance));
        tag.putDouble("entityDistance", newDistance);
        setTag(gloveStack, tag);

        // Отправляем пакет на сервер для синхронизации
        if (player.level().isClientSide()) {
            PacketDistributor.sendToServer(new UpdateDistancePacket(newDistance));
        }
    }

    private Entity getNearestEntityInFront(Player player, double radius) {
        Vec3 eyePosition = player.getEyePosition();
        Vec3 lookVector = player.getLookAngle();

        AABB searchBox = player.getBoundingBox().inflate(radius);
        List<Entity> entities = player.level().getEntitiesOfClass(
                Entity.class,
                searchBox,
                entity -> entity != player && entity.isAlive() && !entity.isSpectator()
        );

        Entity nearestEntity = null;
        double closestDistance = radius;

        for (Entity entity : entities) {
            Vec3 toEntity = entity.getEyePosition().subtract(eyePosition).normalize();
            double dot = lookVector.dot(toEntity);

            if (dot > 0.5) {
                double distance = eyePosition.distanceTo(entity.getEyePosition());
                if (distance < closestDistance) {
                    closestDistance = distance;
                    nearestEntity = entity;
                }
            }
        }
        return nearestEntity;
    }

    @Override
    public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
        ItemStack stack = player.getItemInHand(hand);

        if (level.isClientSide()) {
            return InteractionResultHolder.success(stack);
        }

        CompoundTag tag = getOrCreateTag(stack);

        IEnergyContainer energyContainer = StorageUtils.getEnergyContainer(stack, 0);
        double currentEnergy = energyContainer.getEnergy();

        if (tag.contains("grabbedEntity")) {
            int entityId = tag.getInt("grabbedEntity");
            Entity grabbedEntity = level.getEntity(entityId);

            if (grabbedEntity instanceof ServerPlayer targetPlayer) {
                EnergyGloveNetwork.releaseHeldPlayer(player, targetPlayer);
            } else if (grabbedEntity != null && grabbedEntity.isAlive()) {
                grabbedEntity.setNoGravity(false);
                if (grabbedEntity instanceof ItemEntity itemEntity)
                    itemEntity.setPickUpDelay(2);
            } else {
                EnergyGloveNetwork.releaseHeldPlayer(player, null);
            }
            tag.remove("grabbedEntity");
            setTag(stack, tag);
            EnergyGloveNetwork.syncGrabState(player, -1, null, hand == InteractionHand.MAIN_HAND);
            EnergyGloveNetwork.notifyRelease(player, grabbedEntity);
        } else if (tag.hasUUID(EnergyGloveNetwork.GRABBED_SUBLEVEL_TAG)) {
            UUID subLevelId = tag.getUUID(EnergyGloveNetwork.GRABBED_SUBLEVEL_TAG);
            Vec3 center = SableGloveCompat.getSubLevelWorldCenter(level, subLevelId, 1.0f);
            tag.remove(EnergyGloveNetwork.GRABBED_SUBLEVEL_TAG);
            setTag(stack, tag);
            EnergyGloveNetwork.syncGrabState(player, -1, null, hand == InteractionHand.MAIN_HAND);
            EnergyGloveNetwork.notifyReleaseAt(player, center);
        } else {
            if (currentEnergy < 1)
                return InteractionResultHolder.fail(stack);

            Entity targetEntity = null;
            double entityDist = Double.MAX_VALUE;
            Entity nearbyEntity = getNearestEntityInFront(player, 5.0);

            if (nearbyEntity != null) {
                targetEntity = nearbyEntity;
                entityDist = player.getEyePosition().distanceTo(nearbyEntity.getEyePosition());
            } else {
                EntityHitResult hitResult = getTargetEntity(player, GRAB_RANGE);
                if (hitResult != null) {
                    targetEntity = hitResult.getEntity();
                    entityDist = player.getEyePosition().distanceTo(hitResult.getLocation());
                }
            }

            SableGloveCompat.SubLevelHit subLevelHit = SableGloveCompat.raycastSubLevel(player, GRAB_RANGE);

            // Grab Sable SubLevel if hit and closer than any targeted entity
            if (subLevelHit != null && (targetEntity == null || subLevelHit.distance() < entityDist)) {
                double distToCenter = player.getEyePosition().distanceTo(subLevelHit.centerWorldPos());
                if (EnergyGloveMass.isTooHeavy(subLevelHit.mass(), distToCenter)) {
                    EnergyGloveNetwork.notifyOverload(
                            player,
                            subLevelHit.hitWorldPos(),
                            subLevelHit.mass(),
                            EnergyGloveMass.getEffectiveMaxLiftMass(distToCenter)
                    );
                    return InteractionResultHolder.fail(stack);
                }
                double newDistance = Math.max(MIN_DISTANCE, Math.min(distToCenter, MAX_DISTANCE));
                tag.putDouble("entityDistance", newDistance);
                tag.putUUID(EnergyGloveNetwork.GRABBED_SUBLEVEL_TAG, subLevelHit.subLevelId());
                setTag(stack, tag);
                float loadRatio = EnergyGloveMass.computeLoadRatio(subLevelHit.mass(), distToCenter);
                EnergyGloveNetwork.syncGrabState(player, -1, subLevelHit.subLevelId(), hand == InteractionHand.MAIN_HAND, loadRatio);
                EnergyGloveNetwork.notifyGrabAt(player, subLevelHit.centerWorldPos());
                return InteractionResultHolder.success(stack);
            }

            if (targetEntity != null) {
                double entityMass = EnergyGloveMass.estimateEntityMass(targetEntity);
                Vec3 targetCenter = getEntityCenter(targetEntity);
                double grabDist = player.getEyePosition().distanceTo(targetCenter);
                if (EnergyGloveMass.isTooHeavy(entityMass, grabDist)) {
                    EnergyGloveNetwork.notifyOverload(
                            player,
                            targetCenter,
                            entityMass,
                            EnergyGloveMass.getEffectiveMaxLiftMass(grabDist)
                    );
                    return InteractionResultHolder.fail(stack);
                }

                double newDistance = Math.max(MIN_DISTANCE, Math.min(targetEntity.distanceTo(player), MAX_DISTANCE));
                tag.putDouble("entityDistance", newDistance);
                tag.putInt("grabbedEntity", targetEntity.getId());
                setTag(stack, tag);

                if (targetEntity instanceof ServerPlayer targetPlayer) {
                    if (targetPlayer.isPassenger()) {
                        targetPlayer.stopRiding();
                    }
                    if (targetPlayer.isFallFlying()) {
                        targetPlayer.stopFallFlying();
                    }
                    targetPlayer.setNoGravity(true);
                    targetPlayer.resetFallDistance();
                    Vec3 targetFeetPos = player.getEyePosition()
                            .add(player.getLookAngle().scale(newDistance))
                            .subtract(0.0, targetPlayer.getBbHeight() * 0.5, 0.0);
                    double mobility = EnergyGloveMass.computeMobilityFactor(entityMass, grabDist);
                    double speedMult = EnergyGloveMass.computeHoldSpeedMultiplier(grabDist);
                    double control = EnergyGloveMass.computeHoldControlFactor(grabDist);
                    double playerMaxSpeed = Math.min(2.2, MOVE_SPEED * (0.14 + 0.86 * mobility) * speedMult * 0.60);
                    float smoothing = (float) Mth.clamp((0.30 + 0.35 * mobility) * control, 0.15, 0.75);
                    EnergyGloveNetwork.sendPlayerHoldUpdate(
                            player, targetPlayer,
                            targetFeetPos.x, targetFeetPos.y, targetFeetPos.z,
                            playerMaxSpeed, smoothing
                    );
                } else {
                    targetEntity.setDeltaMovement(Vec3.ZERO);
                    targetEntity.setNoGravity(true);
                    if (targetEntity instanceof net.minecraft.world.entity.projectile.Projectile projectile) {
                        if (projectile instanceof net.minecraft.world.entity.projectile.AbstractArrow arrow)
                            arrow.setNoPhysics(true);
                    } else if (targetEntity instanceof ItemEntity itemEntity) {
                        itemEntity.setPickUpDelay(2);
                    }
                }

                float loadRatio = EnergyGloveMass.computeLoadRatio(entityMass, grabDist);
                EnergyGloveNetwork.syncGrabState(player, targetEntity.getId(), null, hand == InteractionHand.MAIN_HAND, loadRatio);
                EnergyGloveNetwork.notifyGrab(player, targetEntity);
                return InteractionResultHolder.success(stack);
            }

            BlockHitResult blockHit = getTargetBlock(player, GRAB_RANGE);

            if (blockHit != null) {
                BlockPos pos = blockHit.getBlockPos();
                if (!SableGloveCompat.isBlockInSubLevel(level, pos)) {
                    BlockState state = level.getBlockState(pos);

                    if (!state.isAir()) {
                        double blockMass = EnergyGloveMass.estimateBlockMass(level, pos, state);
                        Vec3 blockCenter = Vec3.atCenterOf(pos);
                        double grabDist = player.getEyePosition().distanceTo(blockCenter);
                        if (EnergyGloveMass.isTooHeavy(blockMass, grabDist)) {
                            EnergyGloveNetwork.notifyOverload(
                                    player,
                                    blockCenter,
                                    blockMass,
                                    EnergyGloveMass.getEffectiveMaxLiftMass(grabDist)
                            );
                            return InteractionResultHolder.fail(stack);
                        }

                        level.setBlock(pos, Blocks.AIR.defaultBlockState(), 3);
                        FallingBlockEntity fallingBlock = FallingBlockEntity.fall(level, pos, state);
                        fallingBlock.setNoGravity(true);
                        fallingBlock.dropItem = false;

                        double newDistance = Math.max(MIN_DISTANCE, Math.min(fallingBlock.distanceTo(player), MAX_DISTANCE));

                        tag.putInt("grabbedEntity", fallingBlock.getId());
                        tag.putDouble("entityDistance", newDistance);
                        setTag(stack, tag);
                        float loadRatio = EnergyGloveMass.computeLoadRatio(blockMass, grabDist);
                        EnergyGloveNetwork.syncGrabState(player, fallingBlock.getId(), null, hand == InteractionHand.MAIN_HAND, loadRatio);
                        EnergyGloveNetwork.notifyGrab(player, fallingBlock);
                        return InteractionResultHolder.success(stack);
                    }
                }
            }

            return InteractionResultHolder.fail(stack);
        }

        return InteractionResultHolder.success(stack);
    }

    // Пакет для обновления дистанции
    public static class UpdateDistancePacket implements CustomPacketPayload {
        public static final ResourceLocation ID = ResourceLocation.fromNamespaceAndPath("moremekanism", "update_distance");
        public static final CustomPacketPayload.Type<UpdateDistancePacket> TYPE = new CustomPacketPayload.Type<>(ID);

        private final double distance;

        public UpdateDistancePacket(double distance) {
            this.distance = distance;
        }

        public UpdateDistancePacket(FriendlyByteBuf buf) {
            this.distance = buf.readDouble();
        }

        public void write(FriendlyByteBuf buf) {
            buf.writeDouble(distance);
        }

        @Override
        public CustomPacketPayload.Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }

        public static final StreamCodec<FriendlyByteBuf, UpdateDistancePacket> STREAM_CODEC = new StreamCodec<>() {
            @Override
            public UpdateDistancePacket decode(FriendlyByteBuf buf) {
                return new UpdateDistancePacket(buf);
            }
            @Override
            public void encode(FriendlyByteBuf buf, UpdateDistancePacket packet) {
                packet.write(buf);
            }
        };
    }

    // Пакет для броска захваченной сущности
    public static class ThrowAirPacket implements CustomPacketPayload {
        public static final ResourceLocation ID = ResourceLocation.fromNamespaceAndPath("moremekanism", "throw_air");
        public static final CustomPacketPayload.Type<ThrowAirPacket> TYPE = new CustomPacketPayload.Type<>(ID);

        public static final StreamCodec<FriendlyByteBuf, ThrowAirPacket> STREAM_CODEC = new StreamCodec<>() {
            @Override
            public ThrowAirPacket decode(FriendlyByteBuf buf) {
                return new ThrowAirPacket();
            }
            @Override
            public void encode(FriendlyByteBuf buf, ThrowAirPacket packet) {}
        };

        @Override
        public CustomPacketPayload.Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    // Пакет для отбрасывания всех сущностей вокруг
    public static class PushEntitiesPacket implements CustomPacketPayload {
        public static final ResourceLocation ID = ResourceLocation.fromNamespaceAndPath("moremekanism", "push_entities");
        public static final CustomPacketPayload.Type<PushEntitiesPacket> TYPE = new CustomPacketPayload.Type<>(ID);

        public static final StreamCodec<FriendlyByteBuf, PushEntitiesPacket> STREAM_CODEC = new StreamCodec<>() {
            @Override
            public PushEntitiesPacket decode(FriendlyByteBuf buf) {
                return new PushEntitiesPacket();
            }
            @Override
            public void encode(FriendlyByteBuf buf, PushEntitiesPacket packet) {}
        };

        @Override
        public CustomPacketPayload.Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    // Регистрация пакетов
    @EventBusSubscriber(modid = "moremekanism")
    public static class NetworkRegistration {
        @SubscribeEvent
        public static void register(final RegisterPayloadHandlersEvent event) {
            final var registrar = event.registrar("1");

            // Пакет для обновления дистанции
            registrar.playToServer(
                    UpdateDistancePacket.TYPE,
                    UpdateDistancePacket.STREAM_CODEC,
                    (packet, context) -> context.enqueueWork(() -> {
                        Player player = context.player();
                        if (player == null) return;

                        ItemStack gloveStack = null;
                        if (player.getMainHandItem().getItem() instanceof EnergyGlove) {
                            gloveStack = player.getMainHandItem();
                        } else if (player.getOffhandItem().getItem() instanceof EnergyGlove) {
                            gloveStack = player.getOffhandItem();
                        }

                        if (gloveStack == null) return;

                        EnergyGlove glove = (EnergyGlove) gloveStack.getItem();
                        CompoundTag tag = glove.getOrCreateTag(gloveStack);
                        tag.putDouble("entityDistance", packet.distance);
                        glove.setTag(gloveStack, tag);
                    })
            );

            // Пакет для броска
            registrar.playToServer(
                    ThrowAirPacket.TYPE,
                    ThrowAirPacket.STREAM_CODEC,
                    (packet, context) -> context.enqueueWork(() -> {
                        Player player = context.player();
                        if (player == null) return;

                        ItemStack gloveStack = null;
                        if (player.getMainHandItem().getItem() instanceof EnergyGlove) {
                            gloveStack = player.getMainHandItem();
                        } else if (player.getOffhandItem().getItem() instanceof EnergyGlove) {
                            gloveStack = player.getOffhandItem();
                        }

                        if (gloveStack == null) return;

                        CompoundTag tag = ((EnergyGlove) gloveStack.getItem()).getOrCreateTag(gloveStack);
                        boolean hasEntity = tag.contains("grabbedEntity");
                        boolean hasSubLevel = tag.hasUUID(EnergyGloveNetwork.GRABBED_SUBLEVEL_TAG);
                        if (!hasEntity && !hasSubLevel) return;

                        IEnergyContainer energyContainer = StorageUtils.getEnergyContainer(gloveStack, 0);
                        double currentEnergy = energyContainer.getEnergy();

                        if (currentEnergy < 15000) return;

                        if (hasSubLevel && player.level() instanceof ServerLevel serverLevel) {
                            UUID subLevelId = tag.getUUID(EnergyGloveNetwork.GRABBED_SUBLEVEL_TAG);
                            double subMass = Math.max(0.0, SableGloveCompat.getSubLevelMass(serverLevel, subLevelId));
                            Vec3 preCenter = SableGloveCompat.getSubLevelWorldCenter(serverLevel, subLevelId, 1.0f);
                            double throwDist = preCenter != null
                                    ? player.getEyePosition().distanceTo(preCenter)
                                    : Math.max(MIN_DISTANCE, tag.getDouble("entityDistance"));
                            tag.remove(EnergyGloveNetwork.GRABBED_SUBLEVEL_TAG);
                            ((EnergyGlove) gloveStack.getItem()).setTag(gloveStack, tag);
                            EnergyGloveNetwork.syncGrabState(player, -1, null, player.getMainHandItem().getItem() instanceof EnergyGlove);

                            Vec3 lookVec = player.getLookAngle();
                            Vec3 center = SableGloveCompat.throwSubLevel(serverLevel, subLevelId, lookVec, player.getEyePosition());
                            if (center != null) {
                                long throwCost = EnergyGloveMass.computeThrowEnergyCost(subMass, throwDist);
                                energyContainer.setEnergy(Math.max(0L, Math.round(currentEnergy - throwCost)));
                                EnergyGloveNetwork.notifyThrowAt(player, center, lookVec);
                            }
                            return;
                        }

                        int entityId = tag.getInt("grabbedEntity");
                        Entity entity = player.level().getEntity(entityId);

                        if (entity != null) {
                            double entityMass = EnergyGloveMass.estimateEntityMass(entity);
                            double throwDist = player.getEyePosition().distanceTo(getEntityCenter(entity));
                            long throwCost = EnergyGloveMass.computeThrowEnergyCost(entityMass, throwDist);
                            energyContainer.setEnergy(Math.max(0L, Math.round(currentEnergy - throwCost)));

                            tag.remove("grabbedEntity");
                            ((EnergyGlove) gloveStack.getItem()).setTag(gloveStack, tag);

                            Vec3 lookVec = player.getLookAngle();
                            EnergyGloveNetwork.syncGrabState(player, -1, player.getMainHandItem().getItem() instanceof EnergyGlove);
                            EnergyGloveNetwork.notifyThrow(player, entity, lookVec);
                            double throwStrength = 5.0 * EnergyGloveMass.computeThrowMultiplier(entityMass, throwDist);

                            if (entity instanceof ServerPlayer targetPlayer) {
                                EnergyGloveNetwork.releaseHeldPlayer(player, targetPlayer);
                                double safePlayerThrow = Math.min(4.2, throwStrength * 0.52);
                                targetPlayer.setDeltaMovement(
                                        lookVec.x * safePlayerThrow,
                                        lookVec.y * safePlayerThrow + 0.15,
                                        lookVec.z * safePlayerThrow
                                );
                                targetPlayer.hurtMarked = true;
                                targetPlayer.setNoGravity(false);
                                EnergyGloveNetwork.resetAntiFlyCounters(targetPlayer);
                            } else if (entity instanceof LivingEntity living) {
                                living.setDeltaMovement(
                                        lookVec.x * throwStrength,
                                        lookVec.y * throwStrength,
                                        lookVec.z * throwStrength
                                );
                                living.hurtMarked = true;
                                living.setNoGravity(false);
                            } else if (entity instanceof FallingBlockEntity fallingBlock) {
                                fallingBlock.setNoGravity(false);
                                fallingBlock.setDeltaMovement(
                                        lookVec.x * throwStrength,
                                        lookVec.y * throwStrength,
                                        lookVec.z * throwStrength
                                );
                                fallingBlock.syncPacketPositionCodec(fallingBlock.getX(), fallingBlock.getY(), fallingBlock.getZ());
                            } else if (entity instanceof net.minecraft.world.entity.projectile.Projectile projectile) {
                                projectile.setNoGravity(false);
                                projectile.setDeltaMovement(
                                        lookVec.x * throwStrength,
                                        lookVec.y * throwStrength,
                                        lookVec.z * throwStrength
                                );
                                if (projectile instanceof net.minecraft.world.entity.projectile.AbstractArrow arrow) {
                                    arrow.setNoPhysics(false);
                                }
                                if (!(projectile instanceof net.minecraft.world.entity.projectile.AbstractArrow)) {
                                    projectile.setNoGravity(false);
                                }
                            } else if (entity instanceof ItemEntity itemEntity) {
                                itemEntity.setNoGravity(false);
                                itemEntity.setDeltaMovement(
                                        lookVec.x * throwStrength,
                                        lookVec.y * throwStrength + 0.5,
                                        lookVec.z * throwStrength
                                );
                                itemEntity.setPickUpDelay(20);
                            }
                        }
                    })
            );

            // Пакет для отбрасывания сущностей
            registrar.playToServer(
                    PushEntitiesPacket.TYPE,
                    PushEntitiesPacket.STREAM_CODEC,
                    (packet, context) -> context.enqueueWork(() -> {
                        Player player = context.player();
                        if (player == null) return;

                        ItemStack gloveStack = null;
                        if (player.getMainHandItem().getItem() instanceof EnergyGlove) {
                            gloveStack = player.getMainHandItem();
                        } else if (player.getOffhandItem().getItem() instanceof EnergyGlove) {
                            gloveStack = player.getOffhandItem();
                        }

                        if (gloveStack == null) return;

                        IEnergyContainer energyContainer = StorageUtils.getEnergyContainer(gloveStack, 0);
                        double currentEnergy = energyContainer.getEnergy();

                        if (currentEnergy < 500000) return;

                        energyContainer.setEnergy(Math.max(0L, Math.round(currentEnergy - 1000000)));
                        EnergyGloveNetwork.notifyPush(player);

                        double radius = 5.0;
                        double pushStrength = 4.0;
                        Vec3 playerOrigin = getEntityCenter(player);

                        AABB area = player.getBoundingBox().inflate(radius);
                        List<Entity> entities = player.level().getEntitiesOfClass(
                                Entity.class,
                                area,
                                entity -> entity != player && entity.isAlive() && !(entity instanceof Player)
                        );

                        for (Entity entity : entities) {
                            Vec3 pushVector = getEntityCenter(entity).subtract(playerOrigin);
                            double distance = pushVector.length();
                            if (distance > radius) {
                                continue;
                            }

                            double massMult = EnergyGloveMass.computePushMultiplier(
                                    EnergyGloveMass.estimateEntityMass(entity),
                                    distance
                            );
                            if (massMult <= 0.01) {
                                continue;
                            }

                            if (distance < 0.1) {
                                Vec3 look = player.getLookAngle();
                                pushVector = new Vec3(look.x, 0.0, look.z);
                                if (pushVector.lengthSqr() < 1.0e-4) {
                                    pushVector = new Vec3(0.0, 0.0, 1.0);
                                }
                            }
                            pushVector = pushVector.normalize();

                            double distanceFalloff = EnergyGloveMass.computePushFalloff(distance, radius);
                            double finalStrength = pushStrength * distanceFalloff * massMult;

                            pushVector = new Vec3(pushVector.x, pushVector.y * 0.3 + 0.5, pushVector.z);

                            entity.setDeltaMovement(
                                    pushVector.x * finalStrength,
                                    pushVector.y * finalStrength,
                                    pushVector.z * finalStrength
                            );
                            entity.hurtMarked = true;
                            entity.setNoGravity(false);
                        }

                        if (player.level() instanceof ServerLevel serverLevel) {
                            SableGloveCompat.pushNearbySubLevels(serverLevel, player, radius, pushStrength);
                        }
                    })
            );
        }
    }

    @EventBusSubscriber(modid = "moremekanism", value = net.neoforged.api.distmarker.Dist.CLIENT)
    public static class ClientClickHandler {
        private static boolean wasLeftClicked = false;

        @SubscribeEvent
        public static void onMouseScroll(InputEvent.MouseScrollingEvent event) {
            Minecraft mc = Minecraft.getInstance();
            Player player = mc.player;

            if (player == null) return;

            ItemStack gloveStack = null;
            if (player.getMainHandItem().getItem() instanceof EnergyGlove) {
                gloveStack = player.getMainHandItem();
            } else if (player.getOffhandItem().getItem() instanceof EnergyGlove) {
                gloveStack = player.getOffhandItem();
            }

            if (gloveStack == null) return;

            EnergyGlove glove = (EnergyGlove) gloveStack.getItem();
            CompoundTag tag = glove.getOrCreateTag(gloveStack);
            boolean hasGrabbedEntity = tag.contains("grabbedEntity") || tag.hasUUID(EnergyGloveNetwork.GRABBED_SUBLEVEL_TAG);

            if (hasGrabbedEntity) {
                event.setCanceled(true);
                double delta = event.getScrollDeltaY();

                // Обновляем дистанцию на клиенте
                double current = tag.getDouble("entityDistance");
                if (current == 0) current = 1.0;
                double newDistance = current + (delta * SCROLL_SPEED);
                newDistance = Math.max(MIN_DISTANCE, Math.min(MAX_DISTANCE, newDistance));
                tag.putDouble("entityDistance", newDistance);
                glove.setTag(gloveStack, tag);

                PacketDistributor.sendToServer(new UpdateDistancePacket(newDistance));
                EnergyGloveClientState.onLocalScrollPulse(player.getId(), delta > 0.0 ? 1.0f : -1.0f);
            }
        }

        @SubscribeEvent
        public static void onClientTick(PlayerTickEvent.Pre event) {
            if (!event.getEntity().level().isClientSide()) return;

            Player player = event.getEntity();

            ItemStack gloveStack = null;
            if (player.getMainHandItem().getItem() instanceof EnergyGlove) {
                gloveStack = player.getMainHandItem();
            } else if (player.getOffhandItem().getItem() instanceof EnergyGlove) {
                gloveStack = player.getOffhandItem();
            }
            if (gloveStack == null) return;

            CompoundTag tag = ((EnergyGlove) gloveStack.getItem()).getOrCreateTag(gloveStack);
            boolean hasGrabbedEntity = tag.contains("grabbedEntity") || tag.hasUUID(EnergyGloveNetwork.GRABBED_SUBLEVEL_TAG);

            boolean leftClicked = Minecraft.getInstance().options.keyAttack.isDown();

            if (leftClicked && !wasLeftClicked) {
                if (hasGrabbedEntity) {
                    PacketDistributor.sendToServer(new ThrowAirPacket());
                } else {
                    PacketDistributor.sendToServer(new PushEntitiesPacket());
                }
            }
            wasLeftClicked = leftClicked;
        }
    }

    private EntityHitResult getTargetEntity(Player player, double range) {
        Vec3 eyePosition = player.getEyePosition();
        Vec3 lookVector = player.getLookAngle();
        Vec3 endPoint = eyePosition.add(lookVector.scale(range));

        AABB searchBox = player.getBoundingBox().inflate(range);

        List<Entity> entities = player.level().getEntitiesOfClass(
                Entity.class,
                searchBox,
                entity -> entity != player &&
                        entity.isAlive() &&
                        !entity.isSpectator() &&
                        !(entity instanceof FallingBlockEntity && ((FallingBlockEntity) entity).getBlockState().isAir())
        );

        EntityHitResult closestHit = null;
        double closestDistance = range;

        for (Entity entity : entities) {
            AABB entityBox = entity.getBoundingBox();
            Vec3 hitPos = entityBox.clip(eyePosition, endPoint).orElse(null);

            if (hitPos != null) {
                double distance = eyePosition.distanceTo(hitPos);
                if (distance < closestDistance) {
                    closestDistance = distance;
                    closestHit = new EntityHitResult(entity, hitPos);
                }
            }
        }

        return closestHit;
    }

    private BlockHitResult getTargetBlock(Player player, double range) {
        Vec3 eyePosition = player.getEyePosition();
        Vec3 lookVector = player.getLookAngle();
        Vec3 endPoint = eyePosition.add(lookVector.scale(range));

        return player.level().clip(
                new net.minecraft.world.level.ClipContext(
                        eyePosition,
                        endPoint,
                        net.minecraft.world.level.ClipContext.Block.OUTLINE,
                        net.minecraft.world.level.ClipContext.Fluid.NONE,
                        player
                )
        );
    }

    @EventBusSubscriber(modid = "moremekanism")
    public static class PlayerTickHandler {
        @SubscribeEvent
        public static void onPlayerTick(PlayerTickEvent.Post event) {
            Player player = event.getEntity();
            if (player.level().isClientSide()) return;

            ItemStack gloveStack = null;
            if (player.getMainHandItem().getItem() instanceof EnergyGlove) {
                gloveStack = player.getMainHandItem();
            } else if (player.getOffhandItem().getItem() instanceof EnergyGlove) {
                gloveStack = player.getOffhandItem();
            }

            if (gloveStack == null) return;

            EnergyGlove glove = (EnergyGlove) gloveStack.getItem();
            CompoundTag tag = glove.getOrCreateTag(gloveStack);

            boolean hasEntity = tag.contains("grabbedEntity");
            boolean hasSubLevel = tag.hasUUID(EnergyGloveNetwork.GRABBED_SUBLEVEL_TAG);
            if (!hasEntity && !hasSubLevel) return;

            IEnergyContainer energyContainer = StorageUtils.getEnergyContainer(gloveStack, 0);
            double currentEnergy = energyContainer.getEnergy();

            if (hasSubLevel && player.level() instanceof ServerLevel serverLevel) {
                UUID subLevelId = tag.getUUID(EnergyGloveNetwork.GRABBED_SUBLEVEL_TAG);
                double subMass = SableGloveCompat.getSubLevelMass(serverLevel, subLevelId);
                Vec3 center = SableGloveCompat.getSubLevelWorldCenter(serverLevel, subLevelId, 1.0f);
                double actualDist = center != null
                        ? player.getEyePosition().distanceTo(center)
                        : Math.max(MIN_DISTANCE, tag.getDouble("entityDistance"));

                if (subMass > 0.0 && EnergyGloveMass.isTooHeavyToHold(subMass, actualDist)) {
                    tag.remove(EnergyGloveNetwork.GRABBED_SUBLEVEL_TAG);
                    glove.setTag(gloveStack, tag);
                    EnergyGloveNetwork.syncGrabState(player, -1, null, player.getMainHandItem().getItem() instanceof EnergyGlove);
                    EnergyGloveNetwork.notifyOverload(
                            player,
                            center != null ? center : player.getEyePosition().add(player.getLookAngle().scale(3.0)),
                            subMass,
                            EnergyGloveMass.getEffectiveMaxLiftMass(actualDist)
                    );
                    return;
                }

                if (currentEnergy < 1) {
                    tag.remove(EnergyGloveNetwork.GRABBED_SUBLEVEL_TAG);
                    glove.setTag(gloveStack, tag);
                    EnergyGloveNetwork.syncGrabState(player, -1, null, player.getMainHandItem().getItem() instanceof EnergyGlove);
                    EnergyGloveNetwork.notifyReleaseAt(player, center);
                    return;
                }

                double distance = tag.getDouble("entityDistance");
                if (distance == 0) distance = 4.0;
                Vec3 lookVec = player.getLookAngle();
                Vec3 targetPos = player.getEyePosition().add(lookVec.scale(distance));

                boolean held = SableGloveCompat.tickHoldSubLevel(serverLevel, subLevelId, targetPos, GRAB_RANGE, player.getEyePosition());
                if (!held) {
                    tag.remove(EnergyGloveNetwork.GRABBED_SUBLEVEL_TAG);
                    glove.setTag(gloveStack, tag);
                    EnergyGloveNetwork.syncGrabState(player, -1, null, player.getMainHandItem().getItem() instanceof EnergyGlove);
                    return;
                }

                long holdCost = EnergyGloveMass.computeHoldEnergyCost(Math.max(0.0, subMass), actualDist);
                energyContainer.setEnergy(Math.max(0L, Math.round(currentEnergy - holdCost)));
                return;
            }

            int entityId = tag.getInt("grabbedEntity");
            Entity grabbedEntity = player.level().getEntity(entityId);

            if (grabbedEntity == null || !grabbedEntity.isAlive() || grabbedEntity.isSpectator()
                    || grabbedEntity.level() != player.level()) {
                EnergyGloveNetwork.releaseHeldPlayer(player, grabbedEntity instanceof ServerPlayer sp ? sp : null);
                tag.remove("grabbedEntity");
                glove.setTag(gloveStack, tag);
                EnergyGloveNetwork.syncGrabState(player, -1, player.getMainHandItem().getItem() instanceof EnergyGlove);
                return;
            }

            double entityMass = EnergyGloveMass.estimateEntityMass(grabbedEntity);
            Vec3 entityCenter = getEntityCenter(grabbedEntity);
            double actualDist = player.getEyePosition().distanceTo(entityCenter);
            if (EnergyGloveMass.isTooHeavyToHold(entityMass, actualDist)) {
                if (grabbedEntity instanceof ServerPlayer targetPlayer) {
                    EnergyGloveNetwork.releaseHeldPlayer(player, targetPlayer);
                } else {
                    grabbedEntity.setNoGravity(false);
                }
                tag.remove("grabbedEntity");
                glove.setTag(gloveStack, tag);
                EnergyGloveNetwork.syncGrabState(player, -1, player.getMainHandItem().getItem() instanceof EnergyGlove);
                EnergyGloveNetwork.notifyOverload(
                        player,
                        entityCenter,
                        entityMass,
                        EnergyGloveMass.getEffectiveMaxLiftMass(actualDist)
                );
                return;
            }

            if (currentEnergy < 1 || actualDist > GRAB_RANGE){
                if (grabbedEntity instanceof ServerPlayer targetPlayer) {
                    EnergyGloveNetwork.releaseHeldPlayer(player, targetPlayer);
                } else {
                    grabbedEntity.setNoGravity(false);
                }

                if (grabbedEntity instanceof ItemEntity itemEntity)
                    itemEntity.setPickUpDelay(10);

                tag.remove("grabbedEntity");
                glove.setTag(gloveStack, tag);
                EnergyGloveNetwork.syncGrabState(player, -1, player.getMainHandItem().getItem() instanceof EnergyGlove);
                EnergyGloveNetwork.notifyRelease(player, grabbedEntity);
                return;
            }

            long holdCost = EnergyGloveMass.computeHoldEnergyCost(entityMass, actualDist);
            energyContainer.setEnergy(Math.max(0L, Math.round(currentEnergy - holdCost)));

            double distance = tag.getDouble("entityDistance");
            if (distance == 0) distance = 1.0;

            Vec3 lookVec = player.getLookAngle();
            Vec3 targetPos = player.getEyePosition().add(lookVec.scale(distance));

            double mobility = EnergyGloveMass.computeMobilityFactor(entityMass, actualDist);
            float load = EnergyGloveMass.computeLoadRatio(entityMass, actualDist);
            double speedMult = EnergyGloveMass.computeHoldSpeedMultiplier(actualDist);
            double control = EnergyGloveMass.computeHoldControlFactor(actualDist);
            double maxSpeed = MOVE_SPEED * (0.14 + 0.86 * mobility) * speedMult;

            if (grabbedEntity instanceof ServerPlayer targetPlayer) {
                if (targetPlayer.isPassenger()) {
                    targetPlayer.stopRiding();
                }
                if (targetPlayer.isFallFlying()) {
                    targetPlayer.stopFallFlying();
                }
                targetPlayer.resetFallDistance();
                targetPlayer.setNoGravity(true);

                Vec3 targetFeetPos = targetPos.subtract(0.0, targetPlayer.getBbHeight() * 0.5, 0.0);
                double playerMaxSpeed = Math.min(2.2, maxSpeed * 0.60);
                float smoothing = (float) Mth.clamp((0.30 + 0.35 * mobility) * control, 0.15, 0.75);

                if (targetPlayer.connection != null) {
                    EnergyGloveNetwork.sendPlayerHoldUpdate(
                            player, targetPlayer,
                            targetFeetPos.x, targetFeetPos.y, targetFeetPos.z,
                            playerMaxSpeed, smoothing
                    );
                } else {
                    Vec3 moveVector = targetFeetPos.subtract(targetPlayer.position());
                    if (moveVector.length() > playerMaxSpeed) {
                        moveVector = moveVector.normalize().scale(playerMaxSpeed);
                    }
                    targetPlayer.setDeltaMovement(targetPlayer.getDeltaMovement().lerp(moveVector, smoothing));
                    targetPlayer.hurtMarked = true;
                }
                return;
            }

            Vec3 currentPos = grabbedEntity.position();
            Vec3 moveVector = targetPos.subtract(currentPos);

            if (moveVector.length() > maxSpeed)
                moveVector = moveVector.normalize().scale(maxSpeed);

            double lerpFactor = Mth.clamp((0.20 + 0.80 * mobility) * control, 0.12, 0.96);
            Vec3 nextVel = grabbedEntity.getDeltaMovement().lerp(moveVector, lerpFactor);
            if (load > 0.78f) {
                nextVel = nextVel.add(0.0, -(load - 0.78) * 0.18, 0.0);
            }

            grabbedEntity.hurtMarked = true;
            grabbedEntity.setDeltaMovement(nextVel);

            float yaw = player.getYRot();
            grabbedEntity.setYRot(yaw);

            if (grabbedEntity instanceof ItemEntity itemEntity) itemEntity.setPickUpDelay(2);

            grabbedEntity.resetFallDistance();
            grabbedEntity.setNoGravity(true);
        }
    }
}