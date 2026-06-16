package ru.vanilaworld.moremekanism.models;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.model.geom.ModelLayerLocation;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.model.geom.PartPose;
import net.minecraft.client.model.geom.builders.*;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.LivingEntity;

public class AntigravityJetpackModel<T extends LivingEntity> extends HumanoidModel<T> {
	public static final ModelLayerLocation LAYER_LOCATION =
			new ModelLayerLocation(ResourceLocation.fromNamespaceAndPath("moremekanism", "antigravity_jetpack"), "main");

	private final ModelPart jetpackBody;

	public AntigravityJetpackModel(ModelPart root) {
		super(root);
		this.jetpackBody = root.getChild("body");
	}

	public static LayerDefinition createBodyLayer() {
		MeshDefinition meshdefinition = HumanoidModel.createMesh(new CubeDeformation(0.0F), 0.0F);
		PartDefinition partdefinition = meshdefinition.getRoot();

		PartDefinition body = partdefinition.getChild("body");

		PartDefinition jetpackGroup = body.addOrReplaceChild("jetpack_group",
				CubeListBuilder.create(),
				PartPose.offsetAndRotation(-4.0F, 23.0F, 3.0F, 0.0F, 1.5708F, 0.0F)); // Поворот

		jetpackGroup.addOrReplaceChild("jetpack_main",
				CubeListBuilder.create()
						.texOffs(0, 0)
						.addBox(-1.0F, -10.0F, -1.0F, 2.0F, 10.0F, 2.0F, new CubeDeformation(0.0F))
						.texOffs(8, 0)
						.addBox(-1.0F, -8.0F, -3.0F, 2.0F, 6.0F, 2.0F, new CubeDeformation(0.0F))
						.texOffs(8, 8)
						.addBox(-1.0F, -8.0F, 1.0F, 2.0F, 6.0F, 2.0F, new CubeDeformation(0.0F)),
				PartPose.offset(0.0F, -12.0F, 4.0F));

		jetpackGroup.addOrReplaceChild("jetpack_r1",
				CubeListBuilder.create()
						.texOffs(8, 16)
						.addBox(-1.0F, -3.0F, 0.0F, 2.0F, 3.0F, 2.0F, new CubeDeformation(0.0F)),
				PartPose.offsetAndRotation(0.0F, -13.3F, 3.48F, -0.7854F, 0.0F, 0.0F));

		jetpackGroup.addOrReplaceChild("jetpack_r2",
				CubeListBuilder.create()
						.texOffs(16, 5)
						.addBox(-1.0F, -2.9F, 0.05F, 2.0F, 3.0F, 2.0F, new CubeDeformation(0.0F)),
				PartPose.offsetAndRotation(0.0F, -11.9F, 3.0F, 0.7854F, 0.0F, 0.0F));

		jetpackGroup.addOrReplaceChild("jetpack_r3",
				CubeListBuilder.create()
						.texOffs(16, 0)
						.addBox(-1.0F, -4.0F, -1.0F, 2.0F, 3.0F, 2.0F, new CubeDeformation(0.0F)),
				PartPose.offsetAndRotation(0.0F, -18.6F, 7.08F, 0.7854F, 0.0F, 0.0F));

		jetpackGroup.addOrReplaceChild("jetpack_r4",
				CubeListBuilder.create()
						.texOffs(0, 12)
						.addBox(-1.0F, -4.0F, -1.0F, 2.0F, 3.0F, 2.0F, new CubeDeformation(0.0F)),
				PartPose.offsetAndRotation(0.0F, -18.6F, 1.0F, -0.7854F, 0.0F, 0.0F));

		return LayerDefinition.create(meshdefinition, 32, 32);
	}

	// Упрощенный метод render
	public void render(PoseStack poseStack, VertexConsumer buffer, int packedLight, int packedOverlay) {
		if (jetpackBody != null) {
			jetpackBody.render(poseStack, buffer, packedLight, packedOverlay);

		}
	}
}