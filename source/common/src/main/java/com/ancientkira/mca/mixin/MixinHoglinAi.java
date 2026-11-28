package com.ancientkira.mca.mixin;

import com.ancientkira.mca.entity.VillagerEntityMCA;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.memory.MemoryModuleType;
import net.minecraft.world.entity.monster.hoglin.Hoglin;
import net.minecraft.world.entity.monster.hoglin.HoglinAi;
import net.minecraft.world.entity.npc.villager.Villager;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.Optional;

@Mixin(HoglinAi.class)
abstract class MixinHoglinAi {
    @Shadow
    protected static boolean isPacified(Hoglin hoglin) {
        throw new AssertionError();
    }

    @Shadow
    private static boolean isBreeding(Hoglin hoglin) {
        throw new AssertionError();
    }

    @Inject(method = "setAttackTarget", at = @At("HEAD"), cancellable = true)
    private static void mca$protectAlliesFromHoglin(Hoglin hoglin, LivingEntity target,
            org.spongepowered.asm.mixin.injection.callback.CallbackInfo ci) {
        if (target != null && (com.ancientkira.mca.server.VillagerMounts.isTamedJockeyMount(hoglin) || hoglin.isVehicle())
                && (hoglin.hasPassenger(target)
                        || target instanceof net.minecraft.world.entity.player.Player
                        || target instanceof VillagerEntityMCA
                        || target instanceof Villager
                        || target instanceof net.minecraft.world.entity.animal.golem.IronGolem
                        || com.ancientkira.mca.server.VillagerMounts.isTamedJockeyMount(target))) {
            ci.cancel();
        }
    }

    @Inject(method = "wasHurtBy", at = @At("HEAD"), cancellable = true)
    private static void mca$ignoreFriendlyHurtBy(ServerLevel level, Hoglin hoglin, LivingEntity attacker,
            org.spongepowered.asm.mixin.injection.callback.CallbackInfo ci) {
        if (attacker != null && (com.ancientkira.mca.server.VillagerMounts.isTamedJockeyMount(hoglin) || hoglin.isVehicle())
                && (hoglin.hasPassenger(attacker)
                        || attacker instanceof net.minecraft.world.entity.player.Player
                        || attacker instanceof VillagerEntityMCA
                        || attacker instanceof Villager
                        || attacker instanceof net.minecraft.world.entity.animal.golem.IronGolem
                        || com.ancientkira.mca.server.VillagerMounts.isTamedJockeyMount(attacker))) {
            ci.cancel();
        }
    }

    @Inject(method = "findNearestValidAttackTarget", at = @At("RETURN"), cancellable = true)
    private static void mca$findVillagerTarget(ServerLevel level, Hoglin hoglin,
            CallbackInfoReturnable<Optional<? extends LivingEntity>> result) {
        if (com.ancientkira.mca.server.VillagerMounts.isTamedJockeyMount(hoglin)) {
            result.setReturnValue(Optional.empty());
            return;
        }
        if (result.getReturnValue().isPresent() || hoglin.isBaby() || isPacified(hoglin) || isBreeding(hoglin)) return;

        hoglin.getBrain().getMemory(MemoryModuleType.NEAREST_VISIBLE_LIVING_ENTITIES)
                .flatMap(visible -> visible.findClosest(target -> target instanceof Villager
                        && !(target instanceof VillagerEntityMCA person && person.isHostile())
                        && hoglin.canAttack(target)))
                .ifPresent(target -> result.setReturnValue(Optional.of(target)));
    }
}
