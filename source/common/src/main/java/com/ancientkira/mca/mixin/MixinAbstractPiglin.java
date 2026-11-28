package com.ancientkira.mca.mixin;

import com.ancientkira.mca.server.OverworldPiglins;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.monster.piglin.AbstractPiglin;
import net.minecraft.world.entity.monster.piglin.Piglin;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(AbstractPiglin.class)
abstract class MixinAbstractPiglin {
    @Shadow protected abstract boolean isImmuneToZombification();
    @Unique private long mca$nextHeatCheck = Long.MIN_VALUE;
    @Unique private boolean mca$warm;

    @Inject(method = "finishConversion", at = @At("HEAD"))
    private void mca$rememberZombifiedType(ServerLevel world, org.spongepowered.asm.mixin.injection.callback.CallbackInfo ci) {
        OverworldPiglins.rememberZombifiedType((AbstractPiglin) (Object) this);
    }

    @Inject(method = "isConverting", at = @At("RETURN"), cancellable = true)
    private void mca$heatPreventsZombification(CallbackInfoReturnable<Boolean> result) {
        AbstractPiglin piglin = (AbstractPiglin) (Object) this;
        if (!result.getReturnValue()) {
            if (!piglin.isNoAi() && !isImmuneToZombification() && OverworldPiglins.rotsInSift(piglin)) {
                result.setReturnValue(true);
            }
            return;
        }
        if (!(piglin.level() instanceof ServerLevel world)) return;
        if (OverworldPiglins.hasAppleImmunity(piglin)) {
            result.setReturnValue(false);
            return;
        }
        if (!OverworldPiglins.resident(piglin)) return;
        if (world.getGameTime() >= mca$nextHeatCheck) {
            mca$warm = OverworldPiglins.warm(world, piglin);
            mca$nextHeatCheck = world.getGameTime() + 40;
        }
        if (mca$warm) result.setReturnValue(false);
    }
}
