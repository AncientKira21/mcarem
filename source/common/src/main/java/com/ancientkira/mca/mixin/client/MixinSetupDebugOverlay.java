package com.ancientkira.mca.mixin.client;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.DebugScreenOverlay;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(DebugScreenOverlay.class)
public class MixinSetupDebugOverlay {
    @Inject(method="extractRenderState",at=@At("HEAD"),cancellable=true)
    private void mca$hideDebugOverlayDuringSetup(CallbackInfo callback) {
        if (com.ancientkira.mca.MCAClient.getDestinyManager().isSettingUp()
                || Minecraft.getInstance().screen instanceof com.ancientkira.mca.client.gui.DestinyScreen) callback.cancel();
    }
}
