package com.ancientkira.mca.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.core.Holder;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.commands.SummonCommand;
import net.minecraft.world.entity.EntityType;
import com.ancientkira.mca.server.OverworldPiglins;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(SummonCommand.class)
public class MixinSummonCommand {
    @WrapOperation(
            method = "createEntity",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/EntityType;isAllowedInPeaceful()Z")
    )
    private static boolean mca$allowOverworldSummonInPeaceful(
            EntityType<?> instance,
            Operation<Boolean> original,
            CommandSourceStack source,
            Holder.Reference<EntityType<?>> type,
            Vec3 pos,
            CompoundTag tag,
            boolean initialize) {
        if ((instance == EntityType.PIGLIN || instance == EntityType.PIGLIN_BRUTE) && OverworldPiglins.usesVillageRules(source.getLevel())) {
            return true;
        }
        return original.call(instance);
    }
}
