package com.ancientkira.mca.entity.ai.brain.tasks;

import com.ancientkira.mca.compat.HostileGolemCompat;
import com.ancientkira.mca.entity.VillagerEntityMCA;
import com.ancientkira.mca.entity.ai.Chore;
import com.ancientkira.mca.entity.ai.MoveState;
import com.ancientkira.mca.server.ClericAid;
import com.ancientkira.mca.server.GolemAllies;
import com.ancientkira.mca.server.VillageWarfare;
import com.ancientkira.mca.util.InventoryUtils;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.entity.ai.behavior.Behavior;
import net.minecraft.world.entity.ai.behavior.EntityTracker;
import net.minecraft.world.entity.ai.memory.MemoryModuleType;
import net.minecraft.world.entity.ai.memory.WalkTarget;
import net.minecraft.world.entity.animal.golem.IronGolem;
import net.minecraft.world.entity.npc.villager.VillagerProfession;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

import java.util.Comparator;
import java.util.Map;

public final class RepairGolemTask extends Behavior<VillagerEntityMCA> {
    private IronGolem patient;
    private WalkTarget approach;
    private long nextAttempt;

    public RepairGolemTask() {
        super(Map.of(), 160);
    }

    @Override
    protected boolean checkExtraStartConditions(ServerLevel world, VillagerEntityMCA villager) {
        if (world.getGameTime() < nextAttempt || !available(villager)) return false;

        boolean armorer = isArmorer(villager);
        nextAttempt = world.getGameTime() + (armorer ? 40 : 100);
        if (!armorer && iron(villager).isEmpty()) return false;

        int range = armorer ? 24 : 8;
        patient = world.getEntitiesOfClass(IronGolem.class, villager.getBoundingBox().inflate(range),
                        golem -> villager.distanceToSqr(golem) <= range * range && canRepair(villager, golem))
                .stream()
                .sorted(Comparator.comparingDouble(villager::distanceToSqr))
                .limit(4)
                .filter(golem -> {
                    if (inReach(villager, golem)) return true;
                    var path = villager.getNavigation().createPath(golem, 2);
                    return path != null && path.canReach();
                })
                .findFirst().orElse(null);
        return patient != null;
    }

    @Override
    protected void start(ServerLevel world, VillagerEntityMCA villager, long time) {
        approach = new WalkTarget(new EntityTracker(patient, false), 0.55F, 2);
        tick(world, villager, time);
    }

    @Override
    protected boolean canStillUse(ServerLevel world, VillagerEntityMCA villager, long time) {
        return patient != null && available(villager) && canRepair(villager, patient)
                && villager.distanceToSqr(patient) <= 24 * 24
                && (isArmorer(villager) || !iron(villager).isEmpty());
    }

    @Override
    protected void tick(ServerLevel world, VillagerEntityMCA villager, long time) {
        if (!inReach(villager, patient)) {
            villager.getBrain().setMemory(MemoryModuleType.WALK_TARGET, approach);
            return;
        }

        ItemStack ingot = iron(villager);
        if (!ingot.isEmpty()) {
            ingot.shrink(1);
            patient.heal(25.0F);
        } else if (isArmorer(villager)) {
            patient.heal(10.0F);
        } else {
            patient = null;
            return;
        }
        patient.playSound(SoundEvents.IRON_GOLEM_REPAIR, 1.0F, 1.0F);
        villager.swing(villager.getDominantHand());
        nextAttempt = time + (isArmorer(villager) ? 600 : 1200);
        patient = null;
    }

    @Override
    protected void stop(ServerLevel world, VillagerEntityMCA villager, long time) {
        if (villager.getBrain().getMemoryInternal(MemoryModuleType.WALK_TARGET).orElse(null) == approach) {
            villager.getBrain().eraseMemory(MemoryModuleType.WALK_TARGET);
            villager.getNavigation().stop();
        }
        approach = null;
        patient = null;
    }

    private static boolean available(VillagerEntityMCA villager) {
        return villager.isAlive() && !villager.isBaby() && !villager.isSleeping()
                && !villager.isKidnapped() && !villager.isNoAi() && !villager.isHostile()
                && !villager.isPassenger() && !villager.isTrading()
                && villager.getInteractions().getInteractingPlayer().isEmpty()
                && villager.getVillagerBrain().getMoveState() == MoveState.MOVE
                && villager.getVillagerBrain().getCurrentJob() == Chore.NONE
                && !villager.getVillagerBrain().isPanicking()
                && !villager.getBrain().hasMemoryValue(MemoryModuleType.ATTACK_TARGET)
                && !VillageWarfare.knockedOut(villager) && !ClericAid.isHelping(villager);
    }

    private static boolean canRepair(VillagerEntityMCA villager, IronGolem golem) {
        return golem.isAlive() && golem.level() == villager.level()
                && golem.getHealth() < golem.getMaxHealth()
                && (golem.getTarget() == null || !golem.getTarget().isAlive())
                && !VillageWarfare.knockedOut(golem) && !HostileGolemCompat.hostile(golem)
                && !GolemAllies.enemy(golem, villager);
    }

    private static boolean inReach(VillagerEntityMCA villager, IronGolem golem) {
        return villager.distanceToSqr(golem) <= 9 && villager.hasLineOfSight(golem);
    }

    private static boolean isArmorer(VillagerEntityMCA villager) {
        return villager.getVillagerData().profession().is(VillagerProfession.ARMORER);
    }

    private static ItemStack iron(VillagerEntityMCA villager) {
        return InventoryUtils.stream(villager.getInventory()).filter(stack -> stack.is(Items.IRON_INGOT))
                .findFirst().orElse(ItemStack.EMPTY);
    }
}
