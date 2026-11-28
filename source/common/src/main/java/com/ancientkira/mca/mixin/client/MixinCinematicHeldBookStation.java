package com.ancientkira.mca.mixin.client;

import com.ancientkira.mca.client.compat.CinematicHeldBookCompat;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Pseudo
@Mixin(targets = "dev.dyslexic.cinematic.client.HeldBookStation", remap = false)
public abstract class MixinCinematicHeldBookStation {

    @Inject(method = "click", at = @At("HEAD"), cancellable = true, remap = false)
    private void mca$onHeldBookClick(int button, boolean state, CallbackInfo ci) {
        if (CinematicHeldBookCompat.handleClick(this, button, state)) {
            ci.cancel();
        }
    }

    @Inject(method = "keyPressed", at = @At("HEAD"), cancellable = true, remap = false)
    private void mca$onHeldBookKeyPressed(int key, CallbackInfoReturnable<Boolean> cir) {
        if (CinematicHeldBookCompat.handleKeyPressed(this, key)) {
            cir.setReturnValue(true);
        }
    }
}
