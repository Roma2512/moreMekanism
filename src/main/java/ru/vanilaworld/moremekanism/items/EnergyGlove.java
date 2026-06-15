package ru.vanilaworld.moremekanism.items;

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
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.item.FallingBlockEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Rarity;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.event.InputEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.network.PacketDistributor;

import java.util.List;
import java.util.WeakHashMap;

public class EnergyGlove extends Item {

    private static final double GRAB_RANGE = 80.0;
    private static final double MIN_DISTANCE = 1.0;
    private static final double MAX_DISTANCE = 80.0;
    private static final double SCROLL_SPEED = 0.5;
    private static final double MOVE_SPEED = 3;
    private static double entity_distance = 1f;

    public EnergyGlove(Properties properties) {
        super(properties.stacksTo(1).rarity(Rarity.EPIC));
    }

    private CompoundTag getOrCreateTag(ItemStack stack) {
        CustomData customData = stack.get(DataComponents.CUSTOM_DATA);
        if (customData != null) {
            return customData.copyTag();
        }
        return new CompoundTag();
    }

    private void setTag(ItemStack stack, CompoundTag tag) {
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

        double current = entity_distance;
        double newDistance = current + (delta * SCROLL_SPEED);
        entity_distance = Math.max(MIN_DISTANCE, Math.min(MAX_DISTANCE, newDistance));
    }

    @Override
    public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
        ItemStack stack = player.getItemInHand(hand);

        if (level.isClientSide()) {
            return InteractionResultHolder.success(stack);
        }

        CompoundTag tag = getOrCreateTag(stack);

        if (tag.contains("grabbedEntity")) {
            int entityId = tag.getInt("grabbedEntity");
            Entity grabbedEntity = level.getEntity(entityId);

            if (grabbedEntity != null && grabbedEntity.isAlive()) {
                // Для живых сущностей отключаем невесомость
                if (grabbedEntity instanceof LivingEntity living) {
                    living.setNoGravity(false);
                }
                // Для падающих блоков
                else if (grabbedEntity instanceof FallingBlockEntity) {
                    grabbedEntity.setNoGravity(false);
                }
            }
            tag.remove("grabbedEntity");
            setTag(stack, tag);
        } else {
            // Сначала проверяем сущность (приоритет)
            EntityHitResult hitResult = getTargetEntity(player, GRAB_RANGE);

            if (hitResult != null && hitResult.getEntity() instanceof LivingEntity target) {
                entity_distance = target.distanceTo(player);
                tag.putInt("grabbedEntity", target.getId());
                setTag(stack, tag);
                return InteractionResultHolder.success(stack);
            }

            // Если сущности нет, проверяем блок
            BlockHitResult blockHit = getTargetBlock(player, GRAB_RANGE);

            if (blockHit != null) {
                BlockPos pos = blockHit.getBlockPos();
                BlockState state = level.getBlockState(pos);

                if (!state.isAir() && state.getBlock() != Blocks.BEDROCK) {
                    // Удаляем блок из мира
                    level.setBlock(pos, Blocks.AIR.defaultBlockState(), 3);

                    // Создаем падающий блок
                    FallingBlockEntity fallingBlock = FallingBlockEntity.fall(level, pos, state);
                    fallingBlock.setNoGravity(true);
                    fallingBlock.dropItem = false;
                    // Убрано fallingBlock.cancelDrop = true;

                    // Захватываем падающий блок как сущность
                    entity_distance = fallingBlock.distanceTo(player);
                    tag.putInt("grabbedEntity", fallingBlock.getId());
                    setTag(stack, tag);

                    return InteractionResultHolder.success(stack);
                }
            }

            return InteractionResultHolder.fail(stack);
        }

        return InteractionResultHolder.success(stack);
    }

    // Пакет для клика по воздуху
    public static class ThrowAirPacket implements CustomPacketPayload {
        public static final ResourceLocation ID = ResourceLocation.fromNamespaceAndPath("moremekanism", "throw_air");
        public static final CustomPacketPayload.Type<ThrowAirPacket> TYPE = new CustomPacketPayload.Type<>(ID);

        // Исправленный StreamCodec
        public static final StreamCodec<FriendlyByteBuf, ThrowAirPacket> STREAM_CODEC = new StreamCodec<>() {
            @Override
            public ThrowAirPacket decode(FriendlyByteBuf buf) {
                return new ThrowAirPacket();
            }

            @Override
            public void encode(FriendlyByteBuf buf, ThrowAirPacket packet) {
                // Ничего не кодируем, так как пакет пустой
            }
        };

        @Override
        public CustomPacketPayload.Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    // Регистрация пакета для обработки на сервере
    @EventBusSubscriber(modid = "moremekanism")
    public static class NetworkRegistration {
        @SubscribeEvent
        public static void register(final net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent event) {
            final var registrar = event.registrar("1");
            registrar.playToServer(
                    ThrowAirPacket.TYPE,
                    ThrowAirPacket.STREAM_CODEC,
                    (packet, context) -> context.enqueueWork(() -> {
                        Player player = context.player();
                        if (player == null) return;

                        // Ищем перчатку в руках
                        ItemStack gloveStack = null;
                        if (player.getMainHandItem().getItem() instanceof EnergyGlove) {
                            gloveStack = player.getMainHandItem();
                        } else if (player.getOffhandItem().getItem() instanceof EnergyGlove) {
                            gloveStack = player.getOffhandItem();
                        }

                        if (gloveStack == null) return;

                        // Проверяем есть ли захваченная сущность
                        CompoundTag tag = ((EnergyGlove) gloveStack.getItem()).getOrCreateTag(gloveStack);
                        if (!tag.contains("grabbedEntity")) return;

                        int entityId = tag.getInt("grabbedEntity");
                        Entity entity = player.level().getEntity(entityId);

                        if (entity != null) {
                            // Удаляем тег ДО изменения сущности
                            tag.remove("grabbedEntity");
                            ((EnergyGlove) gloveStack.getItem()).setTag(gloveStack, tag);

                            // Бросаем сущность
                            Vec3 lookVec = player.getLookAngle();
                            double throwStrength = 5;

                            if (entity instanceof LivingEntity living) {
                                living.setDeltaMovement(
                                        lookVec.x * throwStrength,
                                        lookVec.y * throwStrength + 0.5,
                                        lookVec.z * throwStrength
                                );
                                living.hurtMarked = true;
                                living.setNoGravity(false);
                            } else if (entity instanceof FallingBlockEntity fallingBlock) {
                                fallingBlock.setNoGravity(false);
                                fallingBlock.setDeltaMovement(
                                        lookVec.x * throwStrength,
                                        lookVec.y * throwStrength + 0.5,
                                        lookVec.z * throwStrength
                                );
                                // Принудительно обновляем позицию на сервере
                                fallingBlock.syncPacketPositionCodec(fallingBlock.getX(), fallingBlock.getY(), fallingBlock.getZ());
                            }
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

            // Проверяем наличие перчатки в руках
            ItemStack gloveStack = null;
            if (player.getMainHandItem().getItem() instanceof EnergyGlove) {
                gloveStack = player.getMainHandItem();
            } else if (player.getOffhandItem().getItem() instanceof EnergyGlove) {
                gloveStack = player.getOffhandItem();
            }

            if (gloveStack == null) return;

            // Проверяем есть ли захваченная сущность
            CompoundTag tag = ((EnergyGlove) gloveStack.getItem()).getOrCreateTag(gloveStack);
            boolean hasGrabbedEntity = tag.contains("grabbedEntity");

            // Отменяем скролл ТОЛЬКО если есть захваченная сущность
            if (hasGrabbedEntity) {
                event.setCanceled(true);
                double delta = event.getScrollDeltaY();
                ((EnergyGlove) gloveStack.getItem()).changeDistance(player, delta);
            }
        }

        @SubscribeEvent
        public static void onClientTick(PlayerTickEvent.Pre event) {
            // Только на клиенте
            if (!event.getEntity().level().isClientSide()) return;

            Player player = event.getEntity();

            // Проверяем есть ли перчатка в руках
            ItemStack gloveStack = null;
            if (player.getMainHandItem().getItem() instanceof EnergyGlove) {
                gloveStack = player.getMainHandItem();
            } else if (player.getOffhandItem().getItem() instanceof EnergyGlove) {
                gloveStack = player.getOffhandItem();
            }
            if (gloveStack == null) return;

            // Проверяем есть ли захваченная сущность
            CompoundTag tag = ((EnergyGlove) gloveStack.getItem()).getOrCreateTag(gloveStack);
            if (!tag.contains("grabbedEntity")) return;

            // Получаем состояние ЛКМ
            boolean leftClicked = Minecraft.getInstance().options.keyAttack.isDown();

            // Если кликнули (было не нажато, стало нажато)
            if (leftClicked && !wasLeftClicked) {
                // Отправляем пакет на сервер
                PacketDistributor.sendToServer(new ThrowAirPacket());
            }

            wasLeftClicked = leftClicked;
        }
    }

    private EntityHitResult getTargetEntity(Player player, double range) {
        Vec3 eyePosition = player.getEyePosition();
        Vec3 lookVector = player.getLookAngle();
        Vec3 endPoint = eyePosition.add(lookVector.scale(range));

        AABB searchBox = player.getBoundingBox().inflate(range);

        List<LivingEntity> entities = player.level().getEntitiesOfClass(
                LivingEntity.class,
                searchBox,
                entity -> entity != player && entity.isAlive()
        );

        EntityHitResult closestHit = null;
        double closestDistance = range;

        for (LivingEntity entity : entities) {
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
    public Component getName(ItemStack stack) {
        return Component.translatable("item.moremekanism.energy_glove").withColor(0xf485fc);
    }

    @Override
    public boolean isFoil(ItemStack stack) {
        CompoundTag tag = getOrCreateTag(stack);
        return tag.contains("grabbedEntity");
    }

    // Обработчик тиков игрока
    @EventBusSubscriber(modid = "moremekanism")
    public static class PlayerTickHandler {
        private static final WeakHashMap<Player, Integer> lastTick = new WeakHashMap<>();

        @SubscribeEvent
        public static void onPlayerTick(PlayerTickEvent.Post event) {
            Player player = event.getEntity();

            if (player.level().isClientSide()) return;

            // Ищем перчатку в руках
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

            int entityId = tag.getInt("grabbedEntity");
            Entity grabbedEntity = player.level().getEntity(entityId);

            if (grabbedEntity == null || !grabbedEntity.isAlive()) {
                tag.remove("grabbedEntity");
                glove.setTag(gloveStack, tag);
                return;
            }

            double distance = entity_distance;

            Vec3 lookVec = player.getLookAngle();
            Vec3 targetPos = player.getEyePosition().add(lookVec.scale(distance));

            Vec3 currentPos = grabbedEntity.position();
            Vec3 moveVector = targetPos.subtract(currentPos);

            // Для падающих блоков - только изменение позиции, без скорости
            if (grabbedEntity instanceof FallingBlockEntity) {
                if (moveVector.length() > MOVE_SPEED) {
                    moveVector = moveVector.normalize().scale(MOVE_SPEED);
                }
                grabbedEntity.setDeltaMovement(moveVector);
                grabbedEntity.hurtMarked = true;

                float yaw = player.getYRot();
                grabbedEntity.setYRot(yaw);
            }
            // Для живых сущностей - используем скорость
            else if (grabbedEntity instanceof LivingEntity living) {
                if (moveVector.length() > MOVE_SPEED) {
                    moveVector = moveVector.normalize().scale(MOVE_SPEED);
                }
                living.setDeltaMovement(moveVector);
                living.hurtMarked = true;

                float yaw = player.getYRot();
                living.setYRot(yaw);
            }

            // Отключаем гравитацию для всех захваченных сущностей
            grabbedEntity.setNoGravity(true);
        }
    }
}