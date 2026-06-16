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

import java.util.List;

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
                entity -> entity != player && entity.isAlive()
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

            if (grabbedEntity != null && grabbedEntity.isAlive()) {
                grabbedEntity.setNoGravity(false);
                if (grabbedEntity instanceof ItemEntity itemEntity)
                    itemEntity.setPickUpDelay(2);

            }
            tag.remove("grabbedEntity");
            setTag(stack, tag);
        } else {
            if (currentEnergy < 1)
                return InteractionResultHolder.fail(stack);

            Entity targetEntity = null;
            Entity nearbyEntity = getNearestEntityInFront(player, 5.0);

            if (nearbyEntity != null) {
                targetEntity = nearbyEntity;
            } else {
                EntityHitResult hitResult = getTargetEntity(player, GRAB_RANGE);
                if (hitResult != null) {
                    targetEntity = hitResult.getEntity();
                }
            }

            if (targetEntity != null) {
                targetEntity.setDeltaMovement(Vec3.ZERO);
                targetEntity.setNoGravity(true);
                if (targetEntity instanceof net.minecraft.world.entity.projectile.Projectile projectile) {
                    if (projectile instanceof net.minecraft.world.entity.projectile.AbstractArrow arrow)
                        arrow.setNoPhysics(true);
                } else if (targetEntity instanceof ItemEntity itemEntity) {
                    itemEntity.setPickUpDelay(2);
                }
                double newDistance = Math.max(MIN_DISTANCE, Math.min(targetEntity.distanceTo(player), MAX_DISTANCE));
                tag.putDouble("entityDistance", newDistance);
                setTag(stack, tag);

                tag.putInt("grabbedEntity", targetEntity.getId());
                setTag(stack, tag);
                return InteractionResultHolder.success(stack);
            }

            BlockHitResult blockHit = getTargetBlock(player, GRAB_RANGE);

            if (blockHit != null) {
                BlockPos pos = blockHit.getBlockPos();
                BlockState state = level.getBlockState(pos);

                if (!state.isAir() && state.getBlock() != Blocks.BEDROCK) {
                    level.setBlock(pos, Blocks.AIR.defaultBlockState(), 3);
                    FallingBlockEntity fallingBlock = FallingBlockEntity.fall(level, pos, state);
                    fallingBlock.setNoGravity(true);
                    fallingBlock.dropItem = false;

                    double newDistance = Math.max(MIN_DISTANCE, Math.min(fallingBlock.distanceTo(player), MAX_DISTANCE));

                    tag.putInt("grabbedEntity", fallingBlock.getId());
                    tag.putDouble("entityDistance", newDistance);
                    setTag(stack, tag);
                    return InteractionResultHolder.success(stack);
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
                        if (!tag.contains("grabbedEntity")) return;

                        IEnergyContainer energyContainer = StorageUtils.getEnergyContainer(gloveStack, 0);
                        double currentEnergy = energyContainer.getEnergy();

                        if (currentEnergy < 15000) return;

                        int entityId = tag.getInt("grabbedEntity");
                        Entity entity = player.level().getEntity(entityId);

                        if (entity != null) {
                            energyContainer.setEnergy(Math.round(currentEnergy - 250000));

                            tag.remove("grabbedEntity");
                            ((EnergyGlove) gloveStack.getItem()).setTag(gloveStack, tag);

                            Vec3 lookVec = player.getLookAngle();
                            double throwStrength = 5;

                            if (entity instanceof LivingEntity living) {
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

                        energyContainer.setEnergy(Math.round(currentEnergy - 1000000));

                        double radius = 5.0;
                        double pushStrength = 4.0;

                        AABB area = player.getBoundingBox().inflate(radius);
                        List<Entity> entities = player.level().getEntitiesOfClass(
                                Entity.class,
                                area,
                                entity -> entity != player && entity.isAlive() && !(entity instanceof Player)
                        );

                        for (Entity entity : entities) {
                            Vec3 pushVector = entity.position().subtract(player.position());
                            double distance = pushVector.length();
                            if (distance < 0.1) distance = 1.0;
                            pushVector = pushVector.normalize();

                            double strengthMultiplier = 1.5 - Math.min(1.0, distance / radius);
                            double finalStrength = pushStrength * (0.5 + strengthMultiplier);

                            pushVector = new Vec3(pushVector.x, pushVector.y * 0.3 + 0.5, pushVector.z);

                            entity.setDeltaMovement(
                                    pushVector.x * finalStrength,
                                    pushVector.y * finalStrength,
                                    pushVector.z * finalStrength
                            );
                            entity.setNoGravity(false);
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
            boolean hasGrabbedEntity = tag.contains("grabbedEntity");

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
            boolean hasGrabbedEntity = tag.contains("grabbedEntity");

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
                        !(entity instanceof Player) &&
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

    @Override
    public boolean isFoil(ItemStack stack) {
        CompoundTag tag = getOrCreateTag(stack);
        return tag.contains("grabbedEntity");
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

            if (!tag.contains("grabbedEntity")) return;

            IEnergyContainer energyContainer = StorageUtils.getEnergyContainer(gloveStack, 0);
            double currentEnergy = energyContainer.getEnergy();

            int entityId = tag.getInt("grabbedEntity");
            Entity grabbedEntity = player.level().getEntity(entityId);

            if (grabbedEntity == null || !grabbedEntity.isAlive()) {
                tag.remove("grabbedEntity");
                glove.setTag(gloveStack, tag);
                return;
            }

            if (currentEnergy < 1 || grabbedEntity.distanceTo(player) > GRAB_RANGE){
                grabbedEntity.setNoGravity(false);

                if (grabbedEntity instanceof ItemEntity itemEntity)
                    itemEntity.setPickUpDelay(10);

                tag.remove("grabbedEntity");
                glove.setTag(gloveStack, tag);
                return;
            }

            energyContainer.setEnergy(Math.round(currentEnergy - 10000));

            double distance = tag.getDouble("entityDistance");
            if (distance == 0) distance = 1.0;

            Vec3 lookVec = player.getLookAngle();
            Vec3 targetPos = player.getEyePosition().add(lookVec.scale(distance));

            Vec3 currentPos = grabbedEntity.position();
            Vec3 moveVector = targetPos.subtract(currentPos);

            if (moveVector.length() > MOVE_SPEED)
                moveVector = moveVector.normalize().scale(MOVE_SPEED);

            grabbedEntity.hurtMarked = true;
            grabbedEntity.setDeltaMovement(moveVector);

            float yaw = player.getYRot();
            grabbedEntity.setYRot(yaw);

            if (grabbedEntity instanceof ItemEntity itemEntity) itemEntity.setPickUpDelay(2);

            grabbedEntity.resetFallDistance();
            grabbedEntity.setNoGravity(true);
        }
    }
}