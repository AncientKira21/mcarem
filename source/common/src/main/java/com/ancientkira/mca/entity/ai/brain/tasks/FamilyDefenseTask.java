package com.ancientkira.mca.entity.ai.brain.tasks;

import com.ancientkira.mca.entity.VillagerEntityMCA;
import com.ancientkira.mca.entity.ai.MeleeAttack;
import com.ancientkira.mca.server.FamilyDefense;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.behavior.Behavior;
import net.minecraft.world.entity.ai.behavior.BehaviorUtils;
import net.minecraft.world.entity.ai.behavior.EntityTracker;
import net.minecraft.world.entity.ai.memory.MemoryModuleType;
import net.minecraft.world.entity.ai.memory.WalkTarget;

import java.util.Map;

public final class FamilyDefenseTask extends Behavior<VillagerEntityMCA> {
    private WalkTarget route;

    public FamilyDefenseTask() {
        super(Map.of(), 200);
    }

    @Override
    protected boolean checkExtraStartConditions(ServerLevel world, VillagerEntityMCA person) {
        return !person.isGuard() && FamilyDefense.target(person).isPresent();
    }

    @Override
    protected boolean canStillUse(ServerLevel world, VillagerEntityMCA person, long time) {
        return checkExtraStartConditions(world, person);
    }

    @Override
    protected void tick(ServerLevel world, VillagerEntityMCA person, long time) {
        LivingEntity attacker = FamilyDefense.target(person).orElse(null);
        if (attacker == null) return;
        if (!MeleeAttack.canHit(person, attacker)) {
            route = new WalkTarget(new EntityTracker(attacker, false), 0.7F, 0);
            person.getBrain().setMemory(MemoryModuleType.WALK_TARGET, route);
            return;
        }
        stop(world, person, time);
        BehaviorUtils.lookAtEntity(person, attacker);
        if (person.getBrain().hasMemoryValue(MemoryModuleType.ATTACK_COOLING_DOWN)) return;
        person.swing(person.getDominantHand());
        person.doHurtTarget(world, attacker);
        person.getBrain().setMemoryWithExpiry(MemoryModuleType.ATTACK_COOLING_DOWN, true, 20);
    }

    @Override
    protected void stop(ServerLevel world, VillagerEntityMCA person, long time) {
        if (route != null && person.getBrain().getMemoryInternal(MemoryModuleType.WALK_TARGET).orElse(null) == route) {
            person.getBrain().eraseMemory(MemoryModuleType.WALK_TARGET);
            person.getNavigation().stop();
        }
        route = null;
    }
}
