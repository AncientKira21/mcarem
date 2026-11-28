package com.ancientkira.mca.entity.ai.brain.tasks;

import com.ancientkira.mca.entity.VillagerEntityMCA;
import com.ancientkira.mca.entity.ai.brain.VillagerTasksMCA;
import com.ancientkira.mca.server.ClericAid;
import com.ancientkira.mca.server.FamilyDefense;
import com.ancientkira.mca.server.MedicalInsurance;
import com.ancientkira.mca.server.OverworldPiglins;
import com.ancientkira.mca.util.InventoryUtils;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.ai.behavior.Behavior;
import net.minecraft.world.entity.ai.behavior.EntityTracker;
import net.minecraft.world.entity.ai.memory.MemoryModuleType;
import net.minecraft.world.entity.ai.memory.WalkTarget;
import net.minecraft.world.entity.monster.piglin.Piglin;
import net.minecraft.world.entity.npc.villager.VillagerProfession;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

import java.util.Comparator;
import java.util.Map;

public final class ProtectPiglinTask extends Behavior<VillagerEntityMCA> {
    private static final int RANGE = 16;
    private Piglin patient;
    private WalkTarget approach;
    private long nextSearch;

    public ProtectPiglinTask() {
        super(Map.of(), 120);
    }

    @Override
    protected boolean checkExtraStartConditions(ServerLevel world, VillagerEntityMCA cleric) {
        if (world.getGameTime() < nextSearch) return false;
        nextSearch = world.getGameTime() + 40;
        if (!OverworldPiglins.usesVillageRules(world) || !available(cleric) || apple(cleric).isEmpty()) return false;
        patient = world.getEntitiesOfClass(Piglin.class, cleric.getBoundingBox().inflate(RANGE),
                        piglin -> eligible(world, cleric, piglin))
                .stream().sorted(Comparator.comparingDouble(cleric::distanceToSqr)).limit(4)
                .filter(piglin -> {
                    if (inReach(cleric, piglin)) return true;
                    var path = cleric.getNavigation().createPath(piglin, 1);
                    return path != null && path.canReach();
                }).findFirst().orElse(null);
        return patient != null;
    }

    @Override
    protected void start(ServerLevel world, VillagerEntityMCA cleric, long time) {
        approach = new WalkTarget(new EntityTracker(patient, false), 0.65F, 1);
        tick(world, cleric, time);
    }

    @Override
    protected boolean canStillUse(ServerLevel world, VillagerEntityMCA cleric, long time) {
        return patient != null && eligible(world, cleric, patient) && available(cleric) && !apple(cleric).isEmpty();
    }

    @Override
    protected void tick(ServerLevel world, VillagerEntityMCA cleric, long time) {
        if (!inReach(cleric, patient)) {
            cleric.getBrain().setMemory(MemoryModuleType.WALK_TARGET, approach);
            return;
        }
        ItemStack apple = apple(cleric);
        if (!apple.isEmpty() && OverworldPiglins.feedGoldenApple(world, patient)) {
            apple.shrink(1);
            cleric.getLookControl().setLookAt(patient, 30, 30);
            cleric.swing(cleric.getDominantHand());
        }
        patient = null;
    }

    @Override
    protected void stop(ServerLevel world, VillagerEntityMCA cleric, long time) {
        if (cleric.getBrain().getMemoryInternal(MemoryModuleType.WALK_TARGET).orElse(null) == approach) {
            cleric.getBrain().eraseMemory(MemoryModuleType.WALK_TARGET);
            cleric.getNavigation().stop();
        }
        nextSearch = time + 40;
        approach = null;
        patient = null;
    }

    private static boolean available(VillagerEntityMCA cleric) {
        return cleric.getVillagerData().profession().is(VillagerProfession.CLERIC)
                && cleric.isAlive() && !cleric.isBaby() && !cleric.isSleeping() && !cleric.isNoAi()
                && !cleric.isKidnapped() && !cleric.isPassenger() && !cleric.isTrading()
                && !cleric.getVillagerBrain().isPanicking() && !VillagerTasksMCA.hasMovementOrder(cleric)
                && cleric.getInteractions().getInteractingPlayer().isEmpty()
                && !ClericAid.isHelping(cleric) && !MedicalInsurance.isHelping(cleric)
                && FamilyDefense.target(cleric).isEmpty();
    }

    private static boolean eligible(ServerLevel world, VillagerEntityMCA cleric, Piglin piglin) {
        return piglin.isAlive() && piglin.level() == world && cleric.distanceToSqr(piglin) <= RANGE * RANGE
                && !OverworldPiglins.hasAppleImmunity(piglin)
                && !piglin.getBrain().hasMemoryValue(MemoryModuleType.ATTACK_TARGET);
    }

    private static boolean inReach(VillagerEntityMCA cleric, Piglin piglin) {
        return cleric.distanceToSqr(piglin) <= 6.25 && cleric.hasLineOfSight(piglin);
    }

    private static ItemStack apple(VillagerEntityMCA cleric) {
        return InventoryUtils.stream(cleric.getInventory()).filter(stack -> stack.is(Items.GOLDEN_APPLE))
                .findFirst().orElse(ItemStack.EMPTY);
    }
}
