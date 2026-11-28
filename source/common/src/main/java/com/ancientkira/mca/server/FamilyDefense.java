package com.ancientkira.mca.server;

import com.ancientkira.mca.entity.VillagerEntityMCA;
import com.ancientkira.mca.entity.ai.MemoryModuleTypeMCA;
import com.ancientkira.mca.entity.ai.brain.sensor.GuardEnemiesSensor;
import com.ancientkira.mca.entity.ai.relationship.AgeState;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.monster.Enemy;

import java.util.Optional;

public final class FamilyDefense {
    private static final int RANGE = 24;

    private FamilyDefense() {
    }

    public static Optional<LivingEntity> target(VillagerEntityMCA person) {
        return person.getBrain().getMemoryInternal(MemoryModuleTypeMCA.FAMILY_DEFENSE_TARGET)
                .filter(attacker -> available(person) && attacker.level() == person.level()
                        && attacker.isAlive() && person.distanceToSqr(attacker) <= RANGE * RANGE
                        && person.canAttack(attacker) && !GolemPolice.prisoner(attacker)
                        && com.ancientkira.mca.entity.ai.GuardPerception.canLocate(person, attacker));
    }

    public static void onPlayerHurt(ServerLevel world, ServerPlayer player, LivingEntity attacker) {
        if (!hostile(attacker) || !attacker.isAlive() || player.isSpectator()) return;
        for (VillagerEntityMCA person : world.getEntitiesOfClass(VillagerEntityMCA.class,
                player.getBoundingBox().inflate(RANGE), FamilyDefense::available)) {
            if (target(person).filter(attacker::equals).isPresent()) {
                person.getBrain().setMemoryWithExpiry(MemoryModuleTypeMCA.FAMILY_DEFENSE_TARGET, attacker, 200);
                continue;
            }
            var family = person.getRelationships().getFamilyEntry();
            if (!(family.partner().equals(player.getUUID()) || family.isParent(player.getUUID())
                    || person.isGuard() && family.isFamilyMember(player.getUUID()))) continue;
            if (!GuardEnemiesSensor.isGuardEnemy(attacker, person) || !person.canAttack(attacker)
                    || person.distanceToSqr(attacker) > RANGE * RANGE) continue;
            var path = person.getNavigation().createPath(attacker, 1);
            if ((path == null || !path.canReach()) && !(person.getSensing().hasLineOfSight(attacker)
                    && (person.distanceToSqr(attacker) <= 4
                    || com.ancientkira.mca.entity.ai.RangedWeaponHelper.isHoldingSupportedWeapon(person) && person.distanceToSqr(attacker) <= 225))) continue;
            person.getBrain().setMemoryWithExpiry(MemoryModuleTypeMCA.FAMILY_DEFENSE_TARGET, attacker, 200);
        }
    }

    public static void onThreatKilled(ServerLevel world, ServerPlayer player, LivingEntity attacker) {
        if (!hostile(attacker) || !attacker.isDeadOrDying()) return;
        for (VillagerEntityMCA saved : world.getEntitiesOfClass(VillagerEntityMCA.class,
                attacker.getBoundingBox().inflate(RANGE), person -> person.isAlive() && !person.isHostile()
                        && !RaiderSocial.isFamily(person, attacker)
                        && (attacker instanceof Mob mob && mob.getTarget() == person
                        || person.getLastHurtByMob() == attacker
                        && person.tickCount - person.getLastHurtByMobTimestamp() <= 200))) {
            boolean family = RaiderSocial.isFamily(saved, player);
            saved.getVillagerBrain().rewardHearts(player, family ? 10 : 5);
            saved.sendChatMessage(player, family ? "villager.rescue.family" : "villager.rescue.thanks");
        }
    }

    private static boolean available(VillagerEntityMCA person) {
        return person.isAlive() && !person.isNoAi() && !person.isSleeping() && !person.isKidnapped()
                && !person.isPassenger() && person.getAgeState() != AgeState.BABY
                && person.getAgeState() != AgeState.TODDLER
                && !person.isHostile() && !VillageWarfare.knockedOut(person)
                && !VillageWarfare.isFunFighting(person)
                && person.getHealth() >= person.getMaxHealth() * 0.25F;
    }

    private static boolean hostile(LivingEntity entity) {
        return !OverworldPiglins.resident(entity)
                && (entity instanceof Enemy || entity instanceof VillagerEntityMCA person && person.isHostile());
    }
}
