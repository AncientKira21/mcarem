package com.ancientkira.mca.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.ancientkira.mca.entity.VillagerEntityMCA;
import com.ancientkira.mca.registry.ProfessionsMCA;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.projectile.arrow.AbstractArrow;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(AbstractArrow.class)
abstract class MixinAbstractArrow {
    @org.spongepowered.asm.mixin.injection.Inject(
            method = "canHitEntity(Lnet/minecraft/world/entity/Entity;)Z",
            at = @At("HEAD"),
            cancellable = true
    )
    private void mca$preventVillagerFriendlyFire(Entity target,
            org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable<Boolean> cir) {
        AbstractArrow arrow = (AbstractArrow) (Object) this;
        if (arrow.getOwner() instanceof VillagerEntityMCA shooter && mca$isProtectedAlly(shooter, target)) {
            cir.setReturnValue(false);
        }
    }

    @WrapOperation(
            method = "onHitEntity",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/world/entity/Entity;hurtOrSimulate(Lnet/minecraft/world/damagesource/DamageSource;F)Z"
            )
    )
    @SuppressWarnings("deprecation")
    private boolean mca$allowMcaArcherArrowsThroughHurtCooldown(Entity target, DamageSource source, float damage, Operation<Boolean> original) {
        VillagerEntityMCA archer = mca$getMcaArcherOwner();
        if (!(target instanceof LivingEntity livingTarget) || archer == null) {
            return original.call(target, source, damage);
        }
        if (mca$isProtectedAlly(archer, target)) return false;

        if (target.level().isClientSide()) {
            return true;
        }

        livingTarget.invulnerableTime = 0;
        boolean hurt = original.call(target, source, damage);
        if (hurt) {
            archer.onRangedAttackLanded(target);
        }
        return hurt;
    }

    @Unique
    private static boolean mca$isProtectedAlly(VillagerEntityMCA shooter, Entity target) {
        if (target == null || target == shooter || target == shooter.getTarget() || target == shooter.getVehicle()) {
            return target == shooter.getVehicle();
        }
        boolean shooterRaider = ProfessionsMCA.isRaider(shooter.getProfession()) || shooter.isHostile();
        if (target instanceof VillagerEntityMCA person) {
            boolean targetRaider = ProfessionsMCA.isRaider(person.getProfession()) || person.isHostile();
            if (shooterRaider) {
                return targetRaider && !com.ancientkira.mca.server.VillageWarfare.isEnemy(shooter, person);
            }
            return !targetRaider && !com.ancientkira.mca.server.VillageWarfare.isEnemy(shooter, person);
        }
        if (shooterRaider) {
            return false;
        }
        if (target instanceof net.minecraft.world.entity.npc.villager.Villager
                || target instanceof net.minecraft.world.entity.player.Player
                || com.ancientkira.mca.server.VillagerMounts.isTamedJockeyMount(target)) {
            return true;
        }
        if (target instanceof net.minecraft.world.entity.animal.golem.IronGolem golem) {
            return !com.ancientkira.mca.server.GolemAllies.enemy(golem, shooter);
        }
        return false;
    }

    @Unique
    private VillagerEntityMCA mca$getMcaArcherOwner() {
        Entity owner = ((AbstractArrow) (Object) this).getOwner();
        if (owner instanceof VillagerEntityMCA villager && villager.getProfession() == ProfessionsMCA.ARCHER) {
            return villager;
        }
        return null;
    }
}
