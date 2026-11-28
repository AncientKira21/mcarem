package com.ancientkira.mca.server;

import com.ancientkira.mca.entity.VillagerEntityMCA;
import com.ancientkira.mca.entity.ai.MoveState;
import com.ancientkira.mca.entity.ai.Traits;
import com.ancientkira.mca.entity.ai.relationship.AgeState;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.memory.MemoryModuleType;
import net.minecraft.world.entity.animal.chicken.Chicken;
import net.minecraft.world.entity.animal.equine.Horse;
import net.minecraft.world.entity.monster.spider.Spider;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.Vec3;

import java.util.Comparator;

public final class VillagerMounts {
    public static final String TAMED_TAG = "mca_tamed_mount";
    public static final String SADDLED_TAG = "mca_saddled_mount";
    private static final String OWNER_PREFIX = "mca_mount_owner:";

    private VillagerMounts() {}

    public static boolean isJockeyMount(Entity entity) {
        return entity instanceof Chicken
                || entity instanceof Spider
                || entity instanceof net.minecraft.world.entity.monster.hoglin.Hoglin;
    }

    public static net.minecraft.world.entity.EntityReference<LivingEntity> getJockeyOwnerReference(Mob mob) {
        if (!isJockeyMount(mob)) return null;
        for (String tag : mob.entityTags()) {
            if (tag.startsWith(OWNER_PREFIX)) {
                try {
                    java.util.UUID id = java.util.UUID.fromString(tag.substring(OWNER_PREFIX.length()));
                    return net.minecraft.world.entity.EntityReference.of(id);
                } catch (IllegalArgumentException ignored) {
                }
            }
        }
        return null;
    }

    public static boolean isTamedJockeyMount(Entity entity) {
        return isJockeyMount(entity) && (entity.entityTags().contains(TAMED_TAG) || saddled(entity));
    }

    public static boolean saddled(Entity entity) {
        if (!(entity instanceof Mob mob)) return false;
        if (mob.isSaddled()) return true;
        return isJockeyMount(mob) && (mob.getItemBySlot(EquipmentSlot.SADDLE).is(Items.SADDLE)
                || mob.entityTags().contains(SADDLED_TAG));
    }

    public static boolean isSmallRider(VillagerEntityMCA villager) {
        AgeState age = villager.getAgeState();
        return age == AgeState.BABY
                || age == AgeState.TODDLER
                || age == AgeState.CHILD
                || villager.getTraits().hasTrait(Traits.DWARFISM)
                || villager.getRawVerticalScaleFactor() <= 0.78F;
    }

    public static boolean canVillagerRideMount(VillagerEntityMCA villager, Entity mount) {
        if (mount instanceof Chicken) {
            return isSmallRider(villager) && saddled(mount);
        }
        if (mount instanceof Spider || mount instanceof net.minecraft.world.entity.monster.hoglin.Hoglin) {
            return !isSmallRider(villager) && saddled(mount);
        }
        return saddled(mount) || mount instanceof net.minecraft.world.entity.vehicle.boat.AbstractBoat;
    }

    public static Entity pickPreferredMount(VillagerEntityMCA villager, Player player) {
        boolean small = isSmallRider(villager);
        if (small) {
            Entity playerVehicle = player.getVehicle();
            if (playerVehicle instanceof Chicken && saddled(playerVehicle) && playerVehicle.getPassengers().size() < 2) {
                return playerVehicle;
            }
            var chicken = villager.level().getEntities(player, player.getBoundingBox().inflate(12),
                            e -> e instanceof Chicken && saddled(e) && e.getPassengers().size() < 2)
                    .stream()
                    .min(Comparator.comparingDouble(a -> a.distanceToSqr(villager)))
                    .orElse(null);
            if (chicken != null) {
                return chicken;
            }
        }
        Entity playerVehicle = player.getVehicle();
        if (playerVehicle != null && canVillagerRideMount(villager, playerVehicle)
                && playerVehicle.getPassengers().size() < 2) {
            return playerVehicle;
        }
        LivingEntity enemy = HorseHelp.threat(villager);
        return villager.level().getEntities(player, player.getBoundingBox().inflate(12),
                        e -> canVillagerRideMount(villager, e) && e.getPassengers().size() < 2)
                .stream()
                .min(Comparator.comparingDouble(e -> mountFitnessScore(villager, e, enemy)))
                .orElse(null);
    }

    private static double mountFitnessScore(VillagerEntityMCA villager, Entity mount, LivingEntity enemy) {
        double dist = Math.sqrt(mount.distanceToSqr(villager));
        if (isSmallRider(villager)) {
            if (mount instanceof Chicken) return dist - 20.0D;
        } else {
            boolean fastEnemy = HorseHelp.tooFast(villager, enemy);
            boolean elevatedEnemy = enemy != null && Math.abs(enemy.getY() - villager.getY()) > 1.8D;
            boolean heavyEnemy = enemy != null && (enemy.getMaxHealth() >= 25.0F || enemy.getArmorValue() > 4);
            if (mount instanceof Horse) {
                return dist - (fastEnemy ? 16.0D : 4.0D);
            }
            if (mount instanceof Spider) {
                return dist - (elevatedEnemy ? 16.0D : 5.0D);
            }
            if (mount instanceof net.minecraft.world.entity.monster.hoglin.Hoglin) {
                return dist - (heavyEnemy || !fastEnemy ? 8.0D : 4.0D);
            }
        }
        return dist;
    }

    public static boolean isTamingItem(Mob mob, ItemStack stack) {
        if (stack.isEmpty()) return false;
        if (mob instanceof Chicken) {
            return stack.is(ItemTags.CHICKEN_FOOD)
                    || stack.is(Items.WHEAT_SEEDS)
                    || stack.is(Items.MELON_SEEDS)
                    || stack.is(Items.PUMPKIN_SEEDS)
                    || stack.is(Items.BEETROOT_SEEDS);
        }
        if (mob instanceof Spider) {
            return stack.is(Items.ROTTEN_FLESH)
                    || stack.is(Items.STRING)
                    || stack.is(Items.MUTTON)
                    || stack.is(Items.BEEF)
                    || stack.is(Items.PORKCHOP)
                    || stack.is(Items.CHICKEN)
                    || stack.is(Items.RABBIT);
        }
        if (mob instanceof net.minecraft.world.entity.monster.hoglin.Hoglin) {
            return stack.is(Items.CRIMSON_FUNGUS)
                    || stack.is(Items.CRIMSON_ROOTS)
                    || stack.is(Items.NETHER_WART)
                    || stack.is(Items.APPLE)
                    || stack.is(Items.CARROT)
                    || stack.is(Items.GOLDEN_CARROT);
        }
        return false;
    }

    public static boolean interactJockeyMount(Mob mob, Player player, InteractionHand hand) {
        if (!isJockeyMount(mob) || !mob.isAlive() || mob.isBaby()) return false;
        ItemStack stack = player.getItemInHand(hand);

        // Taming with food
        if (!isTamedJockeyMount(mob) && isTamingItem(mob, stack)) {
            if (!mob.level().isClientSide()) {
                if (!player.getAbilities().instabuild) {
                    stack.shrink(1);
                }
                if (mob.level() instanceof ServerLevel sl) {
                    if (mob.getRandom().nextInt(3) == 0) {
                        tameJockeyMount(mob, player);
                        sl.sendParticles(ParticleTypes.HEART, mob.getX(), mob.getY() + mob.getBbHeight() * 0.7, mob.getZ(),
                                7, 0.35, 0.35, 0.35, 0.02);
                        sl.playSound(null, mob.blockPosition(), SoundEvents.EXPERIENCE_ORB_PICKUP, SoundSource.NEUTRAL, 0.6F, 1.2F);
                    } else {
                        sl.sendParticles(ParticleTypes.SMOKE, mob.getX(), mob.getY() + mob.getBbHeight() * 0.7, mob.getZ(),
                                5, 0.25, 0.25, 0.25, 0.02);
                    }
                }
            }
            return true;
        }

        // Healing a tamed mount with its taming food
        if (isTamedJockeyMount(mob) && isTamingItem(mob, stack)) {
            if (!mob.level().isClientSide() && mob.getHealth() < mob.getMaxHealth()) {
                if (!player.getAbilities().instabuild) {
                    stack.shrink(1);
                }
                mob.heal(4.0F);
                if (mob.level() instanceof ServerLevel sl) {
                    sl.sendParticles(ParticleTypes.HEART, mob.getX(), mob.getY() + mob.getBbHeight() * 0.7, mob.getZ(),
                            4, 0.25, 0.25, 0.25, 0.02);
                }
            }
            return true;
        }

        // Putting a saddle on a Chicken, Spider, or Hoglin
        if (stack.is(Items.SADDLE) && !saddled(mob)) {
            if (mob instanceof Chicken || isTamedJockeyMount(mob)) {
                if (!mob.level().isClientSide()) {
                    tameJockeyMount(mob, player);
                    ItemStack saddleStack = player.getAbilities().instabuild ? new ItemStack(Items.SADDLE) : stack.split(1);
                    mob.setItemSlot(EquipmentSlot.SADDLE, saddleStack);
                    mob.setDropChance(EquipmentSlot.SADDLE, 1.0F);
                    mob.addTag(SADDLED_TAG);
                    mob.level().playSound(null, mob.blockPosition(), SoundEvents.HORSE_SADDLE.value(), SoundSource.NEUTRAL, 0.5F, 1.0F);
                    if (mob.level() instanceof ServerLevel sl) {
                        sl.sendParticles(ParticleTypes.HAPPY_VILLAGER, mob.getX(), mob.getY() + mob.getBbHeight() * 0.7, mob.getZ(),
                                6, 0.3, 0.3, 0.3, 0.02);
                    }
                }
                return true;
            } else {
                if (mob.level() instanceof ServerLevel sl) {
                    sl.sendParticles(ParticleTypes.SMOKE, mob.getX(), mob.getY() + mob.getBbHeight() * 0.7, mob.getZ(),
                            4, 0.2, 0.2, 0.2, 0.02);
                }
                return true;
            }
        }

        // Mounting a saddled Chicken, Spider, or Hoglin
        if (saddled(mob) && !player.isShiftKeyDown() && stack.isEmpty() && mob.getPassengers().size() < 2) {
            if (!mob.level().isClientSide()) {
                mob.setTarget(null);
                player.startRiding(mob, false, true);
            }
            return true;
        }

        return false;
    }

    public static void tameJockeyMount(Mob mob, Entity owner) {
        mob.addTag(TAMED_TAG);
        if (owner != null) {
            for (String existing : java.util.List.copyOf(mob.entityTags())) {
                if (existing.startsWith(OWNER_PREFIX)) mob.removeTag(existing);
            }
            mob.addTag(OWNER_PREFIX + owner.getUUID());
        }
        mob.setTarget(null);
        mob.setLastHurtByMob(null);
        mob.setAggressive(false);
        if (mob.getBrain().hasMemoryValue(MemoryModuleType.ATTACK_TARGET)) {
            mob.getBrain().eraseMemory(MemoryModuleType.ATTACK_TARGET);
        }
        if (mob.getBrain().hasMemoryValue(MemoryModuleType.ANGRY_AT)) {
            mob.getBrain().eraseMemory(MemoryModuleType.ANGRY_AT);
        }
        if (mob.level() instanceof ServerLevel sl) {
            for (VillagerEntityMCA nearby : sl.getEntitiesOfClass(VillagerEntityMCA.class, mob.getBoundingBox().inflate(24.0D))) {
                if (nearby.getTarget() == mob) nearby.setTarget(null);
                if (nearby.getBrain().getMemoryInternal(MemoryModuleType.ATTACK_TARGET).filter(t -> t == mob).isPresent()) {
                    nearby.getBrain().eraseMemory(MemoryModuleType.ATTACK_TARGET);
                }
                if (nearby.getBrain().getMemoryInternal(com.ancientkira.mca.entity.ai.MemoryModuleTypeMCA.NEAREST_GUARD_ENEMY).filter(t -> t == mob).isPresent()) {
                    nearby.getBrain().eraseMemory(com.ancientkira.mca.entity.ai.MemoryModuleTypeMCA.NEAREST_GUARD_ENEMY);
                }
            }
        }
        if (mob instanceof net.minecraft.world.entity.monster.hoglin.Hoglin hoglin) {
            hoglin.setImmuneToZombification(true);
        }
        mob.setPersistenceRequired();
    }

    public static boolean hasVillager(Entity mount) {
        return mount.getPassengers().stream().anyMatch(VillagerEntityMCA.class::isInstance);
    }

    public static boolean sharesSeat(Entity mount, Entity passenger) {
        return saddled(mount) && (passenger instanceof VillagerEntityMCA || hasVillager(mount) || isJockeyMount(mount))
                && (passenger instanceof VillagerEntityMCA || passenger instanceof Player);
    }

    public static Vec3 getJockeyRiddenInput(Player player) {
        float strafe = player.xxa * 0.5F;
        float forward = player.zza;
        if (forward <= 0.0F) {
            forward *= 0.25F;
        }
        return new Vec3(strafe, 0.0D, forward);
    }

    public static float getJockeyRiddenSpeed(Mob mount) {
        if (mount instanceof Spider) return 0.32F;
        if (mount instanceof net.minecraft.world.entity.monster.hoglin.Hoglin) return 0.34F;
        return 0.24F;
    }

    public static void tickJockeyRidden(Mob mount, Player player) {
        mount.setYRot(player.getYRot());
        mount.yRotO = mount.getYRot();
        mount.setXRot(player.getXRot() * 0.5F);
        mount.yBodyRot = mount.getYRot();
        mount.yHeadRot = mount.yBodyRot;
    }

    public static void tickRiddenEffects(Mob mount) {
        if (!saddled(mount) || !mount.isVehicle()) return;

        LivingEntity controller = mount.getControllingPassenger();
        if (controller instanceof Player player && isJockeyMount(mount)) {
            tickJockeyRidden(mount, player);
        }

        // Spider Jockey Bonus: Wall climbing while ridden!
        if (mount instanceof Spider spider) {
            if (spider.horizontalCollision) {
                Vec3 delta = spider.getDeltaMovement();
                spider.setDeltaMovement(delta.x, Math.max(delta.y, 0.22D), delta.z);
                spider.fallDistance = 0.0F;
                for (Entity passenger : spider.getPassengers()) {
                    passenger.fallDistance = 0.0F;
                }
            }
        }

        // Chicken Jockey Bonus: Feather gliding / slow fall & zero fall damage!
        if (mount instanceof Chicken chicken) {
            chicken.fallDistance = 0.0F;
            for (Entity passenger : chicken.getPassengers()) {
                passenger.fallDistance = 0.0F;
            }
            Vec3 delta = chicken.getDeltaMovement();
            if (!chicken.onGround() && delta.y < 0.0D) {
                chicken.setDeltaMovement(delta.x, Math.max(delta.y * 0.6D, -0.18D), delta.z);
            }
        }

        // Hoglin Bonus: War-mount ramming charge + Fire Resistance for riders!
        if (mount instanceof net.minecraft.world.entity.monster.hoglin.Hoglin hoglin && hoglin.level() instanceof ServerLevel serverWorld) {
            for (Entity passenger : hoglin.getPassengers()) {
                if (passenger instanceof LivingEntity rider) {
                    rider.addEffect(new net.minecraft.world.effect.MobEffectInstance(
                            net.minecraft.world.effect.MobEffects.FIRE_RESISTANCE, 60, 0, true, false));
                }
            }
            if (hoglin.getDeltaMovement().horizontalDistanceSqr() > 0.015D) {
                for (LivingEntity target : serverWorld.getEntitiesOfClass(LivingEntity.class, hoglin.getBoundingBox().inflate(0.6D),
                        e -> e != hoglin && e instanceof net.minecraft.world.entity.monster.Enemy && e.isAlive()
                                && !isTamedJockeyMount(e) && !hoglin.hasPassenger(e))) {
                    target.hurtServer(serverWorld, hoglin.damageSources().mobAttack(hoglin), 6.0F);
                    double dx = target.getX() - hoglin.getX();
                    double dz = target.getZ() - hoglin.getZ();
                    double dist = Math.max(0.01D, Math.hypot(dx, dz));
                    target.push((dx / dist) * 0.9D, 0.35D, (dz / dist) * 0.9D);
                }
            }
        }
    }

    public static void tick(Mob mount) {
        if ((mount instanceof Spider || mount instanceof net.minecraft.world.entity.monster.hoglin.Hoglin)
                && isTamedJockeyMount(mount)) {
            if (mount instanceof net.minecraft.world.entity.monster.hoglin.Hoglin hoglin) {
                hoglin.setImmuneToZombification(true);
                if (!mount.level().isClientSide() && mount.tickCount % 600 == 0 && mount.getRandom().nextInt(3) == 0) {
                    ItemStack truffle = switch (mount.getRandom().nextInt(4)) {
                        case 0 -> new ItemStack(Items.CRIMSON_FUNGUS);
                        case 1 -> new ItemStack(Items.WARPED_FUNGUS);
                        case 2 -> new ItemStack(Items.GLOWSTONE_DUST);
                        default -> new ItemStack(Items.GOLD_NUGGET);
                    };
                    if (mount.level() instanceof ServerLevel sl) {
                        mount.spawnAtLocation(sl, truffle);
                    }
                }
            }
            var attackMemory = mount.getBrain().getMemoryInternal(MemoryModuleType.ATTACK_TARGET);
            LivingEntity brainTarget = attackMemory == null ? null : attackMemory.orElse(null);
            if (brainTarget instanceof Player
                    || brainTarget instanceof VillagerEntityMCA
                    || brainTarget instanceof net.minecraft.world.entity.npc.villager.Villager
                    || brainTarget instanceof net.minecraft.world.entity.animal.golem.IronGolem
                    || isTamedJockeyMount(brainTarget)
                    || (brainTarget != null && mount.hasPassenger(brainTarget))) {
                if (mount.getBrain().hasMemoryValue(MemoryModuleType.ATTACK_TARGET)) {
                    mount.getBrain().eraseMemory(MemoryModuleType.ATTACK_TARGET);
                }
                if (mount.getBrain().hasMemoryValue(MemoryModuleType.ANGRY_AT)) {
                    mount.getBrain().eraseMemory(MemoryModuleType.ANGRY_AT);
                }
            }
            if (mount.getTarget() instanceof Player
                    || mount.getTarget() instanceof VillagerEntityMCA
                    || mount.getTarget() instanceof net.minecraft.world.entity.npc.villager.Villager
                    || mount.getTarget() instanceof net.minecraft.world.entity.animal.golem.IronGolem
                    || isTamedJockeyMount(mount.getTarget())
                    || (mount.getTarget() != null && mount.hasPassenger(mount.getTarget()))) {
                mount.setTarget(null);
                mount.setLastHurtByMob(null);
                mount.setAggressive(false);
            } else if (mount.level() instanceof ServerLevel sl && mount.isVehicle() && mount.getTarget() != null) {
                LivingEntity mountTarget = mount.getTarget();
                if (!mountTarget.isAlive() || mount.distanceToSqr(mountTarget) > 400.0D) {
                    mount.setTarget(null);
                } else if (mount.tickCount % 15 == 0 && mount.distanceToSqr(mountTarget) <= 16.0D) {
                    performMountStrike(sl, mount, mountTarget);
                }
            }
        }
        if (mount.level().isClientSide() || !saddled(mount)
                || !(mount.getControllingPassenger() instanceof VillagerEntityMCA rider)) return;
        if (rider.getVillagerBrain().getMoveState() == MoveState.STAY) {
            mount.getNavigation().stop();
            mount.setSpeed(0);
            mount.setXxa(0);
            mount.setZza(0);
            return;
        }
        var destination = rider.getBrain().getMemoryInternal(MemoryModuleType.WALK_TARGET);
        if (destination.isEmpty()) return;
        var target = destination.get().getTarget().currentBlockPosition();
        if (mount.blockPosition().distSqr(target) <= Math.max(1, destination.get().getCloseEnoughDist() * destination.get().getCloseEnoughDist())) {
            mount.getNavigation().stop();
            return;
        }
        if (mount.tickCount % 10 != 0 && !mount.getNavigation().isDone()) return;
        if (mount instanceof net.minecraft.world.entity.animal.camel.Camel camel && camel.isCamelSitting()) camel.standUp();
        // A villager's walking modifier would otherwise slow the mount below its own riding speed.
        float speed = destination.get().getSpeedModifier();
        if (mount instanceof Horse || mount instanceof Spider || mount instanceof Chicken
                || mount instanceof net.minecraft.world.entity.monster.hoglin.Hoglin) {
            speed = Math.max(1.15F, speed);
        }
        mount.getNavigation().moveTo(target.getX() + 0.5, target.getY(), target.getZ() + 0.5, speed);
    }

    public static void onRiderAttacked(ServerLevel level, LivingEntity rider, LivingEntity victim) {
        if (rider == victim || !victim.isAlive() || isTamedJockeyMount(victim)) return;
        if (!(rider.getVehicle() instanceof Mob mount) || !saddled(mount)) return;
        if (!(mount instanceof net.minecraft.world.entity.monster.hoglin.Hoglin || mount instanceof Spider)) return;
        if (victim == mount) return;
        if (rider instanceof Player && (victim instanceof VillagerEntityMCA || victim instanceof net.minecraft.world.entity.npc.villager.Villager)
                && !(victim instanceof VillagerEntityMCA person && person.isHostile())) {
            // Allow player PvP/villager hits only if victim is hostile, otherwise don't sick mount on friendly villagers
            if (victim instanceof VillagerEntityMCA p && !com.ancientkira.mca.registry.ProfessionsMCA.isRaider(p.getProfession())) {
                return;
            }
        }

        mount.setTarget(victim);
        if (mount instanceof net.minecraft.world.entity.monster.hoglin.Hoglin) {
            mount.getBrain().setMemory(MemoryModuleType.ATTACK_TARGET, victim);
        }

        if (mount.distanceToSqr(victim) <= 20.25D) {
            performMountStrike(level, mount, victim);
        }
    }

    private static void performMountStrike(ServerLevel level, Mob mount, LivingEntity victim) {
        boolean isHoglin = mount instanceof net.minecraft.world.entity.monster.hoglin.Hoglin;
        float damage = isHoglin ? 8.0F : 3.0F;
        if (isHoglin) {
            level.broadcastEntityEvent(mount, (byte) 4);
        }
        if (victim.hurtServer(level, mount.damageSources().mobAttack(mount), damage)) {
            if (isHoglin) {
                double dx = victim.getX() - mount.getX();
                double dz = victim.getZ() - mount.getZ();
                double dist = Math.max(0.01D, Math.hypot(dx, dz));
                victim.push((dx / dist) * 0.65D, 0.4D, (dz / dist) * 0.65D);
                level.playSound(null, mount.blockPosition(), SoundEvents.HOGLIN_ATTACK, SoundSource.NEUTRAL, 0.9F, 1.0F);
            } else {
                level.playSound(null, mount.blockPosition(), SoundEvents.SPIDER_AMBIENT, SoundSource.NEUTRAL, 0.8F, 1.15F);
            }
        }
    }

    public static boolean tryAutoJockeyMount(VillagerEntityMCA person, ServerLevel level) {
        return tryAutoJockeyMount(person, level, HorseHelp.threat(person));
    }

    public static boolean tryAutoJockeyMount(VillagerEntityMCA person, ServerLevel level, LivingEntity enemy) {
        if (person.isPassenger() || !person.isAlive() || person.isSleeping() || person.isNoAi() || person.isKidnapped()) {
            return false;
        }
        boolean small = isSmallRider(person);
        if (small) {
            var chicken = level.getEntitiesOfClass(Chicken.class, person.getBoundingBox().inflate(10),
                            c -> c.isAlive() && !c.isBaby() && !c.isVehicle() && !c.isLeashed() && saddled(c))
                    .stream().min(Comparator.comparingDouble(person::distanceToSqr)).orElse(null);
            if (chicken != null) {
                if (person.distanceToSqr(chicken) <= 4.0D) {
                    person.startRiding(chicken, false, true);
                } else {
                    person.getBrain().setMemory(MemoryModuleType.WALK_TARGET,
                            new net.minecraft.world.entity.ai.memory.WalkTarget(new net.minecraft.world.entity.ai.behavior.EntityTracker(chicken, false), 0.8F, 1));
                }
                return true;
            }
            return false;
        } else {
            // If a fast enemy demands a Horse and a Horse is nearby, let HorseHelp pick the Horse
            if (HorseHelp.tooFast(person, enemy)) {
                boolean horseNearby = !level.getEntitiesOfClass(Horse.class, person.getBoundingBox().inflate(16),
                        h -> h.isAlive() && !h.isBaby() && !h.isVehicle() && !h.isLeashed() && saddled(h)).isEmpty();
                if (horseNearby) return false;
            }
            Mob best = level.getEntitiesOfClass(Mob.class, person.getBoundingBox().inflate(12),
                            m -> (m instanceof Spider || m instanceof net.minecraft.world.entity.monster.hoglin.Hoglin)
                                    && m.isAlive() && !m.isBaby() && !m.isVehicle() && !m.isLeashed() && saddled(m))
                    .stream().min(Comparator.comparingDouble(m -> mountFitnessScore(person, m, enemy))).orElse(null);
            if (best != null) {
                if (person.distanceToSqr(best) <= 4.0D) {
                    person.startRiding(best, false, true);
                } else {
                    person.getBrain().setMemory(MemoryModuleType.WALK_TARGET,
                            new net.minecraft.world.entity.ai.memory.WalkTarget(new net.minecraft.world.entity.ai.behavior.EntityTracker(best, false), 0.8F, 1));
                }
                return true;
            }
            return false;
        }
    }
}
