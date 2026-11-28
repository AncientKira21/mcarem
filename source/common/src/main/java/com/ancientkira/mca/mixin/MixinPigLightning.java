package com.ancientkira.mca.mixin;

import com.ancientkira.mca.server.OverworldPiglins;
import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.animal.pig.Pig;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(Pig.class)
abstract class MixinPigLightning {
    @ModifyExpressionValue(method = "thunderHit", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/entity/animal/pig/Pig;convertTo(Lnet/minecraft/world/entity/EntityType;Lnet/minecraft/world/entity/ConversionParams;Lnet/minecraft/world/entity/ConversionParams$AfterConversion;)Lnet/minecraft/world/entity/Mob;"))
    private Mob mca$recordPigOrigin(Mob converted) {
        if (converted != null) OverworldPiglins.rememberLightningPig(converted);
        return converted;
    }
}
