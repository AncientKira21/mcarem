package com.ancientkira.mca.mixin;

import com.ancientkira.mca.server.OverworldPiglins;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.behavior.BehaviorUtils;
import net.minecraft.world.entity.ai.memory.MemoryModuleType;
import net.minecraft.world.entity.monster.piglin.AbstractPiglin;
import net.minecraft.world.entity.monster.piglin.PiglinBruteAi;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.Optional;

@Mixin(PiglinBruteAi.class)
abstract class MixinPiglinBruteAi {
    @Inject(method = "findNearestValidAttackTarget", at = @At("HEAD"), cancellable = true)
    private static void mca$defendOverworldVillage(ServerLevel world, AbstractPiglin piglin,
            CallbackInfoReturnable<Optional<? extends LivingEntity>> result) {
        if (!OverworldPiglins.resident(piglin)) {
            OverworldPiglins.visibleRival(piglin).ifPresent(rival -> result.setReturnValue(Optional.of(rival)));
            return;
        }
        if (piglin.isBaby()) {
            result.setReturnValue(Optional.empty());
            return;
        }
        var anger = BehaviorUtils.getLivingEntityFromUUIDMemory(piglin, MemoryModuleType.ANGRY_AT)
                .filter(target -> target instanceof Player && !OverworldPiglins.blocksAttack(piglin, target)
                        && piglin.canAttack(target)
                        || OverworldPiglins.guardEnemy(piglin, target));
        result.setReturnValue(anger.or(() -> piglin.getBrain()
                .getMemoryInternal(MemoryModuleType.NEAREST_VISIBLE_LIVING_ENTITIES)
                .flatMap(visible -> visible.findClosest(target -> OverworldPiglins.guardEnemy(piglin, target)))));
    }

    @Inject(method = "isNearestValidAttackTarget", at = @At("HEAD"), cancellable = true)
    private static void mca$isValidAttackTarget(ServerLevel world, AbstractPiglin piglin, LivingEntity target,
            CallbackInfoReturnable<Boolean> result) {
        if (OverworldPiglins.rival(piglin, target)) {
            result.setReturnValue(!piglin.isBaby() && target.isAlive() && piglin.canAttack(target));
            return;
        }
        if (!OverworldPiglins.resident(piglin)) return;
        if (piglin.isBaby() || target == null || !target.isAlive() || !piglin.canAttack(target)) {
            result.setReturnValue(false);
            return;
        }
        if (OverworldPiglins.blocksAttack(piglin, target)) {
            result.setReturnValue(false);
            return;
        }
        if (OverworldPiglins.guardEnemy(piglin, target)) {
            result.setReturnValue(true);
            return;
        }
        if (target instanceof Player player) {
            result.setReturnValue(!OverworldPiglins.blocksAttack(piglin, player));
            return;
        }
    }
}
