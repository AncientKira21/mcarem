package com.ancientkira.mca.entity.ai.brain.sensor;

import com.google.common.collect.ImmutableSet;
import com.ancientkira.mca.Config;
import com.ancientkira.mca.entity.VillagerEntityMCA;
import com.ancientkira.mca.entity.ZombieVillagerEntityMCA;
import com.ancientkira.mca.entity.ai.relationship.Gender;
import com.ancientkira.mca.entity.ai.MemoryModuleTypeMCA;
import com.ancientkira.mca.util.RegistryHelper;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.TagKey;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.memory.MemoryModuleType;
import net.minecraft.world.entity.ai.memory.NearestVisibleLivingEntities;
import net.minecraft.world.entity.ai.sensing.NearestLivingEntitySensor;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.entity.OwnableEntity;

import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * Sensor to detect nearby enemies for guards or combat-active villagers.
 * <p>
 * The shared nearby-entity scan also supplies other villager behaviors. Non-guard villagers skip only
 * guard-target prioritization unless they are following a player or already fighting.
 */
public class GuardEnemiesSensor extends NearestLivingEntitySensor<LivingEntity> {
    private static final double GUARD_ENEMY_RANGE = 48.0;
    private static final double GUARD_ENEMY_RANGE_SQR = GUARD_ENEMY_RANGE * GUARD_ENEMY_RANGE;

    @Override
    public Set<MemoryModuleType<?>> requires() {
        return ImmutableSet.of(
                MemoryModuleType.NEAREST_HOSTILE,
                MemoryModuleType.NEAREST_LIVING_ENTITIES,
                MemoryModuleType.NEAREST_VISIBLE_LIVING_ENTITIES,
                MemoryModuleType.ATTACK_TARGET,
                MemoryModuleTypeMCA.NEAREST_GUARD_ENEMY,
                MemoryModuleTypeMCA.PLAYER_FOLLOWING
        );
    }

    @Override
    protected void doTick(ServerLevel world, LivingEntity entity) {
        super.doTick(world, entity);

        if (!(entity instanceof VillagerEntityMCA villager)) {
            return;
        }

        // One sensor owns civilian danger memory so separate sensors cannot erase each other's threats.
        if (!villager.isHostile()) {
            Optional<LivingEntity> danger = getVisibleMobs(villager).flatMap(visible -> visible
                    .find(target -> com.ancientkira.mca.entity.ai.CivilianThreats.threatens(villager, target))
                    .min((a, b) -> compareDistances(villager, a, b)));
            villager.getBrain().setMemory(MemoryModuleType.NEAREST_HOSTILE, danger);
        } else {
            villager.getBrain().eraseMemory(MemoryModuleType.NEAREST_HOSTILE);
        }

        // Performance optimization: only scan if the villager is a guard,
        // is following a player, or has an active attack target.
        // Otherwise, skip the expensive scan and clear any remaining guard enemy memory.
        boolean shouldScan = villager.isGuard()
                || villager.getBrain().getMemoryInternal(MemoryModuleTypeMCA.PLAYER_FOLLOWING).isPresent()
                || villager.getBrain().getMemoryInternal(MemoryModuleType.ATTACK_TARGET).isPresent();

        if (!shouldScan) {
            villager.getBrain().eraseMemory(MemoryModuleTypeMCA.NEAREST_GUARD_ENEMY);
            return;
        }

        villager.getBrain().setMemory(MemoryModuleTypeMCA.NEAREST_GUARD_ENEMY, this.getNearestHostile(villager));
    }

    private Optional<LivingEntity> getNearestHostile(LivingEntity entity) {
        LivingEntity followedPlayer = entity.getBrain().getMemoryInternal(MemoryModuleTypeMCA.PLAYER_FOLLOWING)
                .map(player -> (LivingEntity) player)
                .orElse(null);

        return getVisibleMobs(entity).flatMap((list) -> list.find(e -> isGuardEnemy(e, entity, followedPlayer))
                .filter(e -> isWithinGuardRange(e, entity, followedPlayer))
                .min((a, b) -> this.compareEntities(entity, followedPlayer, a, b)));
    }

    private boolean isWithinGuardRange(LivingEntity hostile, LivingEntity guard, LivingEntity followedPlayer) {
        return hostile.distanceToSqr(guard) <= GUARD_ENEMY_RANGE_SQR
                || followedPlayer != null && hostile.distanceToSqr(followedPlayer) <= GUARD_ENEMY_RANGE_SQR;
    }

    private Optional<NearestVisibleLivingEntities> getVisibleMobs(LivingEntity entity) {
        return entity.getBrain().getMemoryInternal(MemoryModuleType.NEAREST_VISIBLE_LIVING_ENTITIES);
    }

    private int compareEntities(LivingEntity guard, LivingEntity followedPlayer, LivingEntity hostile1, LivingEntity hostile2) {
        boolean hostile1TargetsFollowed = isTargeting(hostile1, followedPlayer);
        boolean hostile2TargetsFollowed = isTargeting(hostile2, followedPlayer);
        if (hostile1TargetsFollowed != hostile2TargetsFollowed) {
            return hostile1TargetsFollowed ? -1 : 1;
        }

        int i = getPriority(hostile2, guard, followedPlayer) - getPriority(hostile1, guard, followedPlayer);
        return i == 0 ? compareDistances(guard, hostile1, hostile2) : i;
    }

    private boolean isTargeting(LivingEntity hostile, LivingEntity target) {
        return target != null && hostile instanceof Mob mob && mob.getTarget() == target;
    }

    private int compareDistances(LivingEntity entity, LivingEntity hostile1, LivingEntity hostile2) {
        return Double.compare(hostile1.distanceToSqr(entity), hostile2.distanceToSqr(entity));
    }

    public static boolean isGuardEnemy(LivingEntity entity, LivingEntity guard) {
        return entity.isAlive()
               && !entity.isRemoved()
               && (guard == null || entity.level() == guard.level())
               && getPriority(entity, guard, null) >= 0;
    }

    private static boolean isGuardEnemy(LivingEntity entity, LivingEntity guard, LivingEntity followedPlayer) {
        return getPriority(entity, guard, followedPlayer) >= 0;
    }

    private static int getPriority(LivingEntity entity, LivingEntity guard, LivingEntity followedPlayer) {
        if (com.ancientkira.mca.server.VillagerMounts.isTamedJockeyMount(entity)) return -1;
        if (guard != null && entity == guard.getVehicle()) return -1;
        if (entity.isVehicle() && entity.getPassengers().stream()
                .anyMatch(p -> p instanceof VillagerEntityMCA || p instanceof net.minecraft.world.entity.player.Player)) {
            return -1;
        }
        if (guard instanceof VillagerEntityMCA relative && com.ancientkira.mca.server.RaiderSocial.isFamily(relative, entity)) return -1;
        if (entity.isSleeping() && (entity instanceof net.minecraft.world.entity.monster.zombie.Zombie || entity instanceof ZombieVillagerEntityMCA || entity instanceof net.minecraft.world.entity.monster.zombie.ZombifiedPiglin)) return -1;
        if (entity instanceof ZombieVillagerEntityMCA z && com.ancientkira.mca.server.InfirmaryCare.isZombiePatient(z)) return -1;
        if (entity instanceof net.minecraft.world.entity.monster.zombie.ZombifiedPiglin zp && com.ancientkira.mca.server.InfirmaryCare.isZombifiedPiglinPatient(zp)) return -1;
        if (guard instanceof VillagerEntityMCA person && !com.ancientkira.mca.entity.ai.GuardPerception.canLocate(person,entity)) return -1;
        if (com.ancientkira.mca.server.GolemPolice.prisoner(entity)) return -1;
        if (entity.getType() == EntityType.DROWNED) return 8;
        if (entity instanceof net.minecraft.world.entity.animal.golem.IronGolem golem && guard instanceof VillagerEntityMCA defender) {
            return com.ancientkira.mca.server.GolemAllies.enemyOfGuard(golem, defender) ? 12 : -1;
        } else if (entity instanceof VillagerEntityMCA villager) {
            return guard instanceof VillagerEntityMCA defender
                    && com.ancientkira.mca.server.VillageWarfare.isEnemy(defender, villager) ? 12 : villager.isHostile() ? 10 : -1;
        } else if (com.ancientkira.mca.server.NeutralMobRules.passiveUntilProvoked(entity)) {
            return com.ancientkira.mca.server.NeutralMobRules.threatensVillager(entity)
                    || entity instanceof Mob neutral && (guard != null && neutral.getTarget() == guard
                        || followedPlayer != null && neutral.getTarget() == followedPlayer) ? 9 : -1;
        } else if (entity instanceof net.minecraft.world.entity.monster.piglin.AbstractPiglin piglin) {
            if (com.ancientkira.mca.server.OverworldPiglins.resident(piglin)) return -1;
            if (piglin.isBaby()) return -1;
            if (com.ancientkira.mca.server.NeutralMobRules.threatensVillager(piglin)
                    || guard != null && piglin.getTarget() == guard || followedPlayer != null && piglin.getTarget() == followedPlayer) return 9;
            return guard != null && !(piglin instanceof net.minecraft.world.entity.monster.piglin.PiglinBrute)
                    && com.ancientkira.mca.server.NeutralMobRules.wearingGold(guard) ? -1 : 3;
        } else if (guard != null && entity instanceof Mob mob && (mob.getTarget() == guard || followedPlayer != null && mob.getTarget() == followedPlayer)) {
            //priority is irrelevant if this entity is currently an active threat
            return 9;
        } else if (entity instanceof OwnableEntity ownable && ownable.getOwnerReference() != null) {
            return -1;
        } else {
            Identifier id = BuiltInRegistries.ENTITY_TYPE.getKey(entity.getType());
            if (Config.getInstance().guardsTargetEntities.containsKey(id.toString())) {
                return Config.getInstance().guardsTargetEntities.get(id.toString());
            } else {
                if (entity instanceof ZombieVillagerEntityMCA zombie) {
                    String legacyId = zombie.getGenetics().getGender() == Gender.FEMALE
                            ? "mca:female_zombie_villager" : "mca:male_zombie_villager";
                    Integer legacyPriority = Config.getInstance().guardsTargetEntities.get(legacyId);
                    if (legacyPriority != null) {
                        return legacyPriority;
                    }
                }
                Optional<Integer> tagPriority = getTagPriority(entity.getType());
                if (tagPriority.isPresent()) {
                    return tagPriority.get();
                }
            }

            if (Config.getInstance().guardsTargetMonsters && entity instanceof Enemy) {
                return 3;
            } else {
                return -1;
            }
        }
    }

    private static Optional<Integer> getTagPriority(EntityType<?> type) {
        for (Map.Entry<String, Integer> entry : Config.getInstance().guardsTargetEntities.entrySet()) {
            String key = entry.getKey();
            if (key.startsWith("#")) {
                Identifier id = Identifier.tryParse(key.substring(1));
                if (id != null && BuiltInRegistries.ENTITY_TYPE.wrapAsHolder(type).is(TagKey.create(Registries.ENTITY_TYPE, id))) {
                    return Optional.of(entry.getValue());
                }
            }
        }
        return Optional.empty();
    }
}
