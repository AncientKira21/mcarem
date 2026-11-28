package com.ancientkira.mca.mixin;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import com.ancientkira.mca.entity.PlayerDimensions;
import com.ancientkira.mca.entity.VillagerEntityMCA;
import net.minecraft.world.entity.EntityDimensions;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import com.llamalad7.mixinextras.sugar.Local;
import net.minecraft.world.damagesource.DamageSource;

@Mixin(LivingEntity.class)
abstract class MixinLivingEntity implements com.ancientkira.mca.entity.RevivalState {
    @org.spongepowered.asm.mixin.Shadow
    public abstract void jumpFromGround();
    @org.spongepowered.asm.mixin.injection.Inject(method="startSleeping", at=@At("HEAD"), cancellable=true)
    private void mca$respectPlayerHomeBed(net.minecraft.core.BlockPos pos,
            org.spongepowered.asm.mixin.injection.callback.CallbackInfo callback) {
        LivingEntity entity = (LivingEntity)(Object)this;
        if (entity instanceof Mob && entity.level() instanceof net.minecraft.server.level.ServerLevel world
                && com.ancientkira.mca.server.world.data.PlayerBedClaims.reserved(world, pos)) callback.cancel();
    }

    @org.spongepowered.asm.mixin.injection.Inject(method="dropCustomDeathLoot",at=@At("TAIL"))
    private void mca$sickenedFlesh(net.minecraft.server.level.ServerLevel level, DamageSource source, boolean playerKilled,
            org.spongepowered.asm.mixin.injection.callback.CallbackInfo ci) {
        com.ancientkira.mca.compat.SickenedCompat.dropFlesh((LivingEntity)(Object)this,level);
    }

    @org.spongepowered.asm.mixin.injection.Inject(method="hurtServer(Lnet/minecraft/server/level/ServerLevel;Lnet/minecraft/world/damagesource/DamageSource;F)Z",at=@At("RETURN"))
    private void mca$sickenedExposure(net.minecraft.server.level.ServerLevel level, DamageSource source, float amount,
            org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable<Boolean> cir) {
        if (!cir.getReturnValue()) return;
        LivingEntity victim = (LivingEntity)(Object)this;
        if (source.getEntity() instanceof VillagerEntityMCA archer
                && source.getDirectEntity() instanceof net.minecraft.world.entity.projectile.Projectile projectile) {
            archer.apologizeForStrayShot(projectile, victim);
        }
        com.ancientkira.mca.compat.SickenedCompat.onHurt(victim, source);
        if (source.getEntity() instanceof LivingEntity attacker) {
            com.ancientkira.mca.server.VillagerMounts.onRiderAttacked(level, attacker, victim);
            com.ancientkira.mca.server.OverworldPiglins.onHurt(level, victim, attacker);
            if (victim instanceof net.minecraft.server.level.ServerPlayer player && player.isAlive()) {
                com.ancientkira.mca.server.FamilyDefense.onPlayerHurt(level, player, attacker);
            }
        }
    }

    @org.spongepowered.asm.mixin.injection.Inject(method="die", at=@At("TAIL"))
    private void mca$rewardVillagerRescue(DamageSource source, org.spongepowered.asm.mixin.injection.callback.CallbackInfo ci) {
        LivingEntity entity = (LivingEntity)(Object)this;
        if (entity.level() instanceof net.minecraft.server.level.ServerLevel world && entity.isDeadOrDying()) {
            if (entity instanceof net.minecraft.world.entity.monster.piglin.AbstractPiglin piglin) {
                com.ancientkira.mca.server.OverworldPiglins.recordDeath(world, piglin);
            } else if (entity instanceof net.minecraft.world.entity.animal.golem.IronGolem
                    || (entity instanceof net.minecraft.world.entity.npc.villager.Villager && !(entity instanceof VillagerEntityMCA))) {
                var node = com.ancientkira.mca.server.world.data.FamilyTree.get(world).getOrCreate(entity);
                node.setRevivalData(entity);
                node.setDeceased(true);
            }
            com.ancientkira.mca.server.AdoptionEffects.recordParentDeath(world, entity, source);
            if (source.getEntity() instanceof net.minecraft.server.level.ServerPlayer player) {
                com.ancientkira.mca.server.FamilyDefense.onThreatKilled(world, player, entity);
            }
            if (source.getEntity() instanceof net.minecraft.world.entity.monster.piglin.AbstractPiglin piglin
                    && com.ancientkira.mca.server.OverworldPiglins.resident(piglin)) {
                com.ancientkira.mca.server.OverworldPiglins.sayGuardStuff(piglin, "villager.kill");
            }
        }
    }

    @org.spongepowered.asm.mixin.injection.Inject(method="die",at=@At("TAIL"))
    private void mca$releaseOwnedHorse(DamageSource source, org.spongepowered.asm.mixin.injection.callback.CallbackInfo ci) {
        if ((Object)this instanceof net.minecraft.world.entity.animal.equine.Horse horse && !horse.isAlive())
            com.ancientkira.mca.server.HorseHelp.horseDied(horse);
    }

    @org.spongepowered.asm.mixin.injection.Inject(method="tick()V",at=@At("HEAD"))
    private void mca$expireVillageMovement(org.spongepowered.asm.mixin.injection.callback.CallbackInfo ci) {
        com.ancientkira.mca.server.UnderwaterVillageSupport.tickMovement((LivingEntity)(Object)this);
    }

    @com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation(method="travelInWater",
            at=@At(value="INVOKE",target="Lnet/minecraft/world/entity/LivingEntity;getAttributeValue(Lnet/minecraft/core/Holder;)D"))
    private double mca$keepLandMovementWhileSwimming(LivingEntity entity,
            net.minecraft.core.Holder<net.minecraft.world.entity.ai.attributes.Attribute> attribute,
            com.llamalad7.mixinextras.injector.wrapoperation.Operation<Double> original) {
        double value=original.call(entity,attribute);
        if(attribute==net.minecraft.world.entity.ai.attributes.Attributes.WATER_MOVEMENT_EFFICIENCY) {
            var instance=entity.getAttribute(attribute);
            if(instance!=null && instance.hasModifier(com.ancientkira.mca.server.UnderwaterVillageSupport.WATER_MOVEMENT))
                return entity.onGround()?1.0:2.0; // Native swimming halves this value away from the floor.
        }
        return value;
    }

    @org.spongepowered.asm.mixin.injection.Inject(method={"canBeSeenAsEnemy", "isPushable"},at=@At("HEAD"),cancellable=true)
    private void mca$hideFirstJoinFromEnemies(org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable<Boolean> info) {
        if ((Object)this instanceof net.minecraft.server.level.ServerPlayer player
                && com.ancientkira.mca.server.FirstJoinSetup.active(player)) info.setReturnValue(false);
    }

    @Override public void mca$resetDeathState() {
        dead = false;
        LivingEntity living=(LivingEntity)(Object)this;
        living.deathTime = 0;
        living.hurtTime = 0;
        living.hurtDuration = 0;
        if(living.getPose()==Pose.DYING)living.setPose(Pose.STANDING);
    }
    @org.spongepowered.asm.mixin.Shadow protected boolean dead;
    @org.spongepowered.asm.mixin.injection.Inject(method="handleEntityEvent(B)V",at=@At("HEAD"),cancellable=true)
    private void mca$clearClientDeathAfterRevival(byte event,org.spongepowered.asm.mixin.injection.callback.CallbackInfo callback) {
        if (event == 2 && (Object) this instanceof Player player && player.level().isClientSide()) {
            com.ancientkira.mca.ClientProxy.playPlayerHurt(player.getUUID(), player);
        }
        if(event!=com.ancientkira.mca.entity.Status.MCA_VILLAGER_REVIVED)return;
        LivingEntity living=(LivingEntity)(Object)this;
        mca$resetDeathState();
        // Explicit revival precedes the next normal health-metadata update.
        if(living.level().isClientSide() && living.getHealth()<=0)living.setHealth(living.getMaxHealth());
        callback.cancel();
    }

    @org.spongepowered.asm.mixin.injection.Inject(method="hurtServer(Lnet/minecraft/server/level/ServerLevel;Lnet/minecraft/world/damagesource/DamageSource;F)Z",at=@At("HEAD"),cancellable=true)
    private void mca$ravagerFriendlyFire(net.minecraft.server.level.ServerLevel world,DamageSource source,float amount,
            org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable<Boolean> result) {
        if (source.is(net.minecraft.tags.DamageTypeTags.BYPASSES_INVULNERABILITY)) return;
        LivingEntity victim = (LivingEntity) (Object) this;
        if (source.getEntity() instanceof VillagerEntityMCA guard && guard.protectsOutlawRelative(victim)) {
            if (source.getDirectEntity() instanceof net.minecraft.world.entity.projectile.Projectile projectile) {
                guard.apologizeForStrayShot(projectile, victim);
            }
            result.setReturnValue(false);
            return;
        }
        if (source.getEntity() instanceof LivingEntity attacker
                && com.ancientkira.mca.server.OverworldPiglins.blocksAttack(attacker, victim)) {
            result.setReturnValue(false);
            return;
        }
        // Includes reflected enchantment damage: passive babies cannot retaliate indirectly either.
        if (source.getEntity() instanceof com.ancientkira.mca.entity.ZombieVillagerEntityMCA zombie
                && zombie.isPassiveBaby()) {
            result.setReturnValue(false);
            return;
        }
        if (com.ancientkira.mca.server.UnderwaterVillageSupport.shouldCancelDrowning((LivingEntity)(Object)this, source)) {
            result.setReturnValue(false);
            return;
        }
        if((Object)this instanceof net.minecraft.world.entity.animal.golem.IronGolem golem
                && com.ancientkira.mca.server.GolemAllies.raider(golem)
                && source.getEntity() instanceof net.minecraft.world.entity.monster.Ravager)result.setReturnValue(false);
    }


    private boolean mca$usesDeathStateGuard() {
        return (Object)this instanceof com.ancientkira.mca.entity.VillagerLike<?>
                || (Object)this instanceof net.minecraft.world.entity.animal.golem.IronGolem;
    }

    // Health can be restored by healing/return hooks before the death animation finishes.
    // A committed death must still exclude the entity from targeting and further damage.
    @ModifyReturnValue(method="isAlive()Z", at=@At("RETURN"))
    private boolean mca$excludeCommittedDeaths(boolean alive) {
        return alive && !(mca$usesDeathStateGuard() && dead);
    }

    @ModifyReturnValue(method="isDeadOrDying()Z", at=@At("RETURN"))
    private boolean mca$rejectDamageAfterDeath(boolean dying) {
        return dying || mca$usesDeathStateGuard() && dead;
    }

    @org.spongepowered.asm.mixin.injection.Inject(method="die",at=@org.spongepowered.asm.mixin.injection.At("HEAD"),cancellable=true)
    private void mca$funGolemDeath(net.minecraft.world.damagesource.DamageSource source,org.spongepowered.asm.mixin.injection.callback.CallbackInfo ci) {
        if (source.is(net.minecraft.tags.DamageTypeTags.BYPASSES_INVULNERABILITY)) {
            if ((Object) this instanceof net.minecraft.world.entity.animal.golem.IronGolem golem) {
                com.ancientkira.mca.server.VillageWarfare.recordGolemDeath(golem);
            }
            return;
        }
        if (com.ancientkira.mca.server.OverworldPiglins.onLethalZombieHit((LivingEntity) (Object) this, source)) {
            ci.cancel();
            return;
        }
        com.ancientkira.mca.server.AnvilSquashAdvancement.checkKill((LivingEntity) (Object) this, source);
        if((Object)this instanceof net.minecraft.world.entity.animal.golem.IronGolem golem) {
            if(com.ancientkira.mca.server.VillageWarfare.simulateGolemDeath(golem))ci.cancel();
            else com.ancientkira.mca.server.VillageWarfare.recordGolemDeath(golem);
        }
    }

    @ModifyArg(method = "actuallyHurt", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/entity/LivingEntity;setHealth(F)V"), index = 0)
    private float mca$captureInsteadOfKilling(float remainingHealth, @Local(argsOnly = true) DamageSource source) {
        if ((Object) this instanceof VillagerEntityMCA victim
                && remainingHealth < victim.getHealth() && remainingHealth <= victim.getMaxHealth() * 0.25F
                && com.ancientkira.mca.server.RaiderSocial.tryKidnapFromAttack(source.getEntity(), victim)) {
            // Armor, shields and absorption have already reduced the damage at this point.
            return Math.max(1.0F, remainingHealth);
        }
        return remainingHealth;
    }

    @ModifyReturnValue(method = "getDimensions", at = @At("RETURN"))
    private EntityDimensions mca$scalePlayerDimensions(EntityDimensions original, Pose pose) {
        if (pose == Pose.SLEEPING || !((Object) this instanceof Player player)) {
            return original;
        }

        return PlayerDimensions.getScale(player)
                .map(scale -> {
                    EntityDimensions scaled = original.scale(scale.width(), scale.height());
                    return scaled;
                })
                .orElse(original);
    }

    @ModifyReturnValue(method = "isImmobile()Z", at = @At("RETURN"))
    private boolean mca$allowMcaControlledMovement(boolean original) {
        if ((Object) this instanceof Mob mob && (mob.getControllingPassenger() instanceof VillagerEntityMCA
                || (com.ancientkira.mca.server.VillagerMounts.isJockeyMount(mob) && mob.getControllingPassenger() instanceof Player))) {
            return false;
        }
        return original;
    }

    @org.spongepowered.asm.mixin.injection.Inject(method = "completeUsingItem", at = @At("HEAD"))
    private void mca$checkCookedBabyEaten(org.spongepowered.asm.mixin.injection.callback.CallbackInfo ci) {
        if ((Object) this instanceof net.minecraft.server.level.ServerPlayer player
                && com.ancientkira.mca.server.BabyTragedy.isCookedBabySteak(player.getUseItem())) {
            com.ancientkira.mca.server.BabyTragedy.onCookedBabyEaten(player);
        }
    }

    @ModifyReturnValue(method = "getRiddenInput(Lnet/minecraft/world/entity/player/Player;Lnet/minecraft/world/phys/Vec3;)Lnet/minecraft/world/phys/Vec3;", at = @At("RETURN"))
    private net.minecraft.world.phys.Vec3 mca$jockeyRiddenInput(net.minecraft.world.phys.Vec3 original,
            Player player, net.minecraft.world.phys.Vec3 travelVector) {
        if ((Object) this instanceof Mob mob
                && com.ancientkira.mca.server.VillagerMounts.isJockeyMount(mob)
                && com.ancientkira.mca.server.VillagerMounts.saddled(mob)) {
            return com.ancientkira.mca.server.VillagerMounts.getJockeyRiddenInput(player);
        }
        return original;
    }

    @ModifyReturnValue(method = "getRiddenSpeed(Lnet/minecraft/world/entity/player/Player;)F", at = @At("RETURN"))
    private float mca$jockeyRiddenSpeed(float original, Player player) {
        if ((Object) this instanceof Mob mob
                && com.ancientkira.mca.server.VillagerMounts.isJockeyMount(mob)
                && com.ancientkira.mca.server.VillagerMounts.saddled(mob)) {
            return com.ancientkira.mca.server.VillagerMounts.getJockeyRiddenSpeed(mob);
        }
        return original;
    }

    @org.spongepowered.asm.mixin.injection.Inject(method = "tickRidden(Lnet/minecraft/world/entity/player/Player;Lnet/minecraft/world/phys/Vec3;)V", at = @At("TAIL"))
    private void mca$jockeyTickRidden(Player player, net.minecraft.world.phys.Vec3 travelVector,
            org.spongepowered.asm.mixin.injection.callback.CallbackInfo ci) {
        if ((Object) this instanceof Mob mob
                && com.ancientkira.mca.server.VillagerMounts.isJockeyMount(mob)
                && com.ancientkira.mca.server.VillagerMounts.saddled(mob)) {
            com.ancientkira.mca.server.VillagerMounts.tickJockeyRidden(mob, player);
            if (((LivingEntityAccessor) player).mca$isJumping() && mob.onGround()) {
                this.jumpFromGround();
            }
        }
    }
}
