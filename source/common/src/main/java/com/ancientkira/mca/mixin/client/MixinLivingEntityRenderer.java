package com.ancientkira.mca.mixin.client;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import com.ancientkira.mca.client.gui.PreviewEntityAnimation;
import com.ancientkira.mca.client.render.JockeySaddleLayer;
import com.ancientkira.mca.client.render.JockeySaddleState;
import com.ancientkira.mca.client.render.VillagerStateHolder;
import com.ancientkira.mca.server.VillagerMounts;
import net.minecraft.client.model.EntityModel;
import net.minecraft.client.renderer.entity.ChickenRenderer;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.entity.HoglinRenderer;
import net.minecraft.client.renderer.entity.LivingEntityRenderer;
import net.minecraft.client.renderer.entity.RenderLayerParent;
import net.minecraft.client.renderer.entity.SpiderRenderer;
import net.minecraft.client.renderer.entity.layers.RenderLayer;
import net.minecraft.client.renderer.entity.state.LivingEntityRenderState;
import net.minecraft.client.renderer.item.ItemModelResolver;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.jetbrains.annotations.Nullable;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(LivingEntityRenderer.class)
public abstract class MixinLivingEntityRenderer<T extends LivingEntity, S extends LivingEntityRenderState, M extends EntityModel<? super S>> {
    @Shadow @Final
    protected ItemModelResolver itemModelResolver;

    @Shadow
    protected abstract boolean addLayer(RenderLayer<S, M> layer);

    @Inject(method = "<init>", at = @At("TAIL"))
    @SuppressWarnings({"unchecked", "rawtypes"})
    private void mca$addJockeySaddleLayer(EntityRendererProvider.Context context, M model, float shadowRadius, CallbackInfo ci) {
        RenderLayerParent parent = (RenderLayerParent) (Object) this;
        if ((Object) this instanceof HoglinRenderer) {
            this.addLayer(new JockeySaddleLayer(parent, JockeySaddleLayer.MountShape.HOGLIN));
        } else if ((Object) this instanceof SpiderRenderer<?>) {
            this.addLayer(new JockeySaddleLayer(parent, JockeySaddleLayer.MountShape.SPIDER));
        } else if ((Object) this instanceof ChickenRenderer) {
            this.addLayer(new JockeySaddleLayer(parent, JockeySaddleLayer.MountShape.CHICKEN));
        }
    }
    @ModifyReturnValue(method = "getModelTint", at = @At("RETURN"))
    private int mca$greyRaiderGolem(int tint, LivingEntityRenderState state) {
        if (state instanceof com.ancientkira.mca.entity.RaiderGolemAppearance raider && raider.mca$isGreyRaider()) {
            int red = ((tint >>> 16) & 255) * 153 / 255;
            int green = ((tint >>> 8) & 255) * 153 / 255;
            int blue = (tint & 255) * 153 / 255;
            return (tint & 0xFF000000) | red << 16 | green << 8 | blue;
        }
        return tint;
    }

    @Inject(method = "extractRenderState", at = @At("TAIL"))
    private void mca$capturePreviewAnimationState(
            LivingEntity entity,
            LivingEntityRenderState state,
            float partialTicks,
            CallbackInfo ci
    ) {
        VillagerStateHolder.require(state).mca$setPreviewEntityAnimationState(PreviewEntityAnimation.getActiveState(entity));
        if (state instanceof JockeySaddleState saddleState) {
            if (VillagerMounts.isJockeyMount(entity) && VillagerMounts.saddled(entity)) {
                this.itemModelResolver.updateForLiving(saddleState.mca$getJockeySaddleItem(), new ItemStack(Items.SADDLE), ItemDisplayContext.FIXED, entity);
            } else {
                saddleState.mca$getJockeySaddleItem().clear();
            }
        }
    }

    @ModifyReturnValue(
            method = "getRenderType(Lnet/minecraft/client/renderer/entity/state/LivingEntityRenderState;ZZZ)Lnet/minecraft/client/renderer/rendertype/RenderType;",
            at = @At("RETURN")
    )
    private @Nullable RenderType mca$hideVanillaPlayerModel(
            @Nullable RenderType original,
            LivingEntityRenderState state,
            boolean showBody,
            boolean translucent,
            boolean showOutline
    ) {
        return state instanceof VillagerStateHolder holder && holder.mca$isVillagerRendererActive()
                ? null
                : original;
    }
}
