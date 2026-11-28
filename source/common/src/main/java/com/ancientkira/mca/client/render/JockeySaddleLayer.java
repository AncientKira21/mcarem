package com.ancientkira.mca.client.render;

import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.model.EntityModel;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.model.geom.PartPose;
import net.minecraft.client.model.geom.builders.CubeListBuilder;
import net.minecraft.client.model.geom.builders.LayerDefinition;
import net.minecraft.client.model.geom.builders.MeshDefinition;
import net.minecraft.client.model.geom.builders.PartDefinition;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.entity.RenderLayerParent;
import net.minecraft.client.renderer.entity.layers.RenderLayer;
import net.minecraft.client.renderer.entity.state.LivingEntityRenderState;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.Identifier;

/**
 * Renders a fitted 3D leather saddle model (seat, pommel, cantle, and side flaps)
 * on saddled Hoglins, Spiders, and Chickens.
 */
public class JockeySaddleLayer<S extends LivingEntityRenderState, M extends EntityModel<? super S>> extends RenderLayer<S, M> {
    public enum MountShape {
        HOGLIN,
        SPIDER,
        CHICKEN
    }

    private static final Identifier SADDLE_TEXTURE = Identifier.withDefaultNamespace("textures/entity/equipment/horse_saddle/saddle.png");
    private final ModelPart saddleModel;

    public JockeySaddleLayer(RenderLayerParent<S, M> parent, MountShape shape) {
        super(parent);
        this.saddleModel = buildSaddleModel(shape);
    }

    private static ModelPart buildSaddleModel(MountShape shape) {
        MeshDefinition mesh = new MeshDefinition();
        PartDefinition root = mesh.getRoot();
        CubeListBuilder cubes = CubeListBuilder.create().texOffs(26, 0);

        switch (shape) {
            case HOGLIN -> cubes
                    .addBox(-8.3F, -0.8F, -4.0F, 16.6F, 1.4F, 11.0F)
                    .addBox(-7.0F, -1.8F, -4.0F, 14.0F, 1.1F, 2.0F)
                    .addBox(-7.0F, -1.8F, 5.0F, 14.0F, 1.1F, 2.0F)
                    .addBox(-8.9F, 0.4F, -2.5F, 0.9F, 6.0F, 7.5F)
                    .addBox(8.0F, 0.4F, -2.5F, 0.9F, 6.0F, 7.5F);
            case SPIDER -> cubes
                    .addBox(-5.2F, 10.6F, 1.5F, 10.4F, 1.2F, 7.5F)
                    .addBox(-4.2F, 9.8F, 1.5F, 8.4F, 0.9F, 1.5F)
                    .addBox(-4.2F, 9.8F, 7.5F, 8.4F, 0.9F, 1.5F)
                    .addBox(-5.6F, 11.4F, 2.5F, 0.8F, 3.8F, 5.0F)
                    .addBox(4.8F, 11.4F, 2.5F, 0.8F, 3.8F, 5.0F);
            case CHICKEN -> cubes
                    .addBox(-3.3F, 12.6F, -2.8F, 6.6F, 0.8F, 5.6F)
                    .addBox(-2.8F, 12.0F, -2.8F, 5.6F, 0.7F, 1.1F)
                    .addBox(-2.8F, 12.0F, 1.7F, 5.6F, 0.7F, 1.1F)
                    .addBox(-3.7F, 13.2F, -1.8F, 0.6F, 2.6F, 3.6F)
                    .addBox(3.1F, 13.2F, -1.8F, 0.6F, 2.6F, 3.6F);
        }

        root.addOrReplaceChild("saddle", cubes, PartPose.ZERO);
        return LayerDefinition.create(mesh, 64, 64).bakeRoot();
    }

    @Override
    public void submit(PoseStack poseStack, SubmitNodeCollector submitNodeCollector, int packedLight, S state, float yRot, float xRot) {
        if (state.isBaby || !(state instanceof JockeySaddleState saddleHolder)) {
            return;
        }
        if (saddleHolder.mca$getJockeySaddleItem().isEmpty()) {
            return;
        }
        submitNodeCollector.submitModelPart(
                saddleModel,
                poseStack,
                RenderTypes.entityCutout(SADDLE_TEXTURE),
                packedLight,
                OverlayTexture.NO_OVERLAY,
                null
        );
    }
}
