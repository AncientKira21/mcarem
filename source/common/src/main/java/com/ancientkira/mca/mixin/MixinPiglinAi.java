package com.ancientkira.mca.mixin;

import com.ancientkira.mca.server.OverworldPiglins;
import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.behavior.BehaviorUtils;
import net.minecraft.world.entity.ai.memory.MemoryModuleType;
import net.minecraft.world.entity.monster.piglin.AbstractPiglin;
import net.minecraft.world.entity.monster.piglin.Piglin;
import net.minecraft.world.entity.monster.piglin.PiglinAi;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.Optional;
import java.util.stream.Stream;

@Mixin(PiglinAi.class)
abstract class MixinPiglinAi {
    @ModifyExpressionValue(method = "angerNearbyPiglins",
            at = @At(value = "INVOKE", target = "Ljava/util/List;stream()Ljava/util/stream/Stream;"))
    private static Stream<Piglin> mca$keepVillagePiglinsCalm(Stream<Piglin> piglins) {
        return piglins.filter(piglin -> !OverworldPiglins.resident(piglin));
    }

    @Inject(method = {"maybeRetaliate", "broadcastAngerTarget"}, at = @At("HEAD"), cancellable = true)
    private static void mca$useVillageWarnings(ServerLevel world, AbstractPiglin piglin,
            LivingEntity attacker, CallbackInfo result) {
        if (OverworldPiglins.resident(piglin) && attacker instanceof Player) result.cancel();
    }

    @Inject(method = "findNearestValidAttackTarget", at = @At("HEAD"), cancellable = true)
    private static void mca$defendOverworldVillage(ServerLevel world, Piglin piglin,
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
    private static void mca$isValidAttackTarget(ServerLevel world, Piglin piglin, LivingEntity target,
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
