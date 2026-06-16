package ru.vanilaworld.moremekanism.registration;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.model.geom.ModelLayerLocation;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.LivingEntityRenderer;
import net.minecraft.client.renderer.entity.RenderLayerParent;
import net.minecraft.client.renderer.entity.layers.RenderLayer;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.EntityRenderersEvent;
import ru.vanilaworld.moremekanism.Moremekanism;
import ru.vanilaworld.moremekanism.armor.AntigravityJetpack;
import ru.vanilaworld.moremekanism.models.AntigravityJetpackModel;

@EventBusSubscriber(modid = Moremekanism.MODID, value = Dist.CLIENT)
public class Models {

    public static final ModelLayerLocation ANTIGRAVITY_JETPACK_LAYER =
            new ModelLayerLocation(
                    ResourceLocation.fromNamespaceAndPath(Moremekanism.MODID, "antigravity_jetpack"),
                    "main"
            );

    @SubscribeEvent
    public static void registerLayerDefinitions(EntityRenderersEvent.RegisterLayerDefinitions event) {
        event.registerLayerDefinition(
                ANTIGRAVITY_JETPACK_LAYER,
                AntigravityJetpackModel::createBodyLayer
        );
    }

    @SubscribeEvent
    @SuppressWarnings({"rawtypes", "unchecked"})
    public static void addLayers(EntityRenderersEvent.AddLayers event) {
        // Добавляем слой ко всем скинам игроков
        event.getSkins().forEach(skin -> {
            EntityRenderer renderer = event.getSkin(skin);
            if (renderer != null && renderer instanceof LivingEntityRenderer livingRenderer) {
                livingRenderer.addLayer(new JetpackLayer(livingRenderer));
            }
        });
    }

    // Слой для отображения джетпака
    @SuppressWarnings({"rawtypes"})
    public static class JetpackLayer extends RenderLayer {

        private final AntigravityJetpackModel model;
        private final ResourceLocation TEXTURE = ResourceLocation.fromNamespaceAndPath(
                Moremekanism.MODID,
                "textures/models/armor/antigravity_jetpack_layer_2.png"
        );

        public JetpackLayer(RenderLayerParent renderer) {
            super(renderer);
            var root = AntigravityJetpackModel.createBodyLayer().bakeRoot();
            this.model = new AntigravityJetpackModel<>(root);
        }

        @Override
        public void render(PoseStack poseStack, MultiBufferSource bufferSource,
                           int packedLight, Entity livingEntity, float limbSwing,
                           float limbSwingAmount, float partialTick, float ageInTicks,
                           float netHeadYaw, float headPitch) {

            if (!(livingEntity instanceof Player player)) return;

            var chestplate = player.getInventory().getArmor(EquipmentSlot.CHEST.getIndex());
            if (!(chestplate.getItem() instanceof AntigravityJetpack)) return;

            model.copyPropertiesTo(getParentModel());

            model.head.visible = false;
            model.hat.visible = false;
            model.body.visible = true;
            model.rightArm.visible = false;
            model.leftArm.visible = false;
            model.rightLeg.visible = false;
            model.leftLeg.visible = false;

            model.setupAnim((LivingEntity) livingEntity, limbSwing, limbSwingAmount, ageInTicks, netHeadYaw, headPitch);

            VertexConsumer vertexConsumer = bufferSource.getBuffer(RenderType.entityCutoutNoCull(TEXTURE));
            model.render(poseStack, vertexConsumer, packedLight, OverlayTexture.NO_OVERLAY);
        }
    }
}