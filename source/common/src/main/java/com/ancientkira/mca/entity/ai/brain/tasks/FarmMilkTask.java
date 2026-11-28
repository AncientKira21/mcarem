package com.ancientkira.mca.entity.ai.brain.tasks;

import com.ancientkira.mca.entity.VillagerEntityMCA;
import com.ancientkira.mca.entity.ai.Chore;
import com.ancientkira.mca.entity.ai.MoveState;
import com.ancientkira.mca.util.InventoryUtils;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.behavior.Behavior;
import net.minecraft.world.entity.ai.behavior.EntityTracker;
import net.minecraft.world.entity.ai.memory.MemoryModuleType;
import net.minecraft.world.entity.ai.memory.WalkTarget;
import net.minecraft.world.entity.animal.cow.Cow;
import net.minecraft.world.entity.npc.villager.VillagerProfession;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

import java.util.Comparator;
import java.util.Map;

public final class FarmMilkTask extends Behavior<VillagerEntityMCA> {
    private VillagerEntityMCA patient;
    private Cow cow;
    private WalkTarget approach;
    private long nextSearch;

    public FarmMilkTask() { super(Map.of(), 300); }

    private static boolean available(VillagerEntityMCA farmer) {
        return farmer.isAlive() && !farmer.isBaby() && !farmer.isSleeping() && !farmer.isKidnapped()
                && !farmer.isTrading() && !farmer.isUsingItem()
                && farmer.getInteractions().getInteractingPlayer().isEmpty()
                && farmer.getVillagerData().profession().is(VillagerProfession.FARMER)
                && farmer.getVillagerBrain().getMoveState() == MoveState.MOVE
                && farmer.getVillagerBrain().getCurrentJob() == Chore.NONE
                && !farmer.getVillagerBrain().isPanicking()
                && !farmer.getBrain().hasMemoryValue(MemoryModuleType.ATTACK_TARGET);
    }

    private static int milkSlot(VillagerEntityMCA person) {
        return InventoryUtils.getFirstSlotContainingItem(person.getInventory(), stack -> stack.is(Items.MILK_BUCKET));
    }

    private static int bucketSlot(VillagerEntityMCA person) {
        return InventoryUtils.getFirstSlotContainingItem(person.getInventory(), stack -> stack.is(Items.BUCKET));
    }

    @Override
    protected boolean checkExtraStartConditions(ServerLevel world, VillagerEntityMCA farmer) {
        if (world.getGameTime() < nextSearch || !available(farmer)) return false;
        nextSearch = world.getGameTime() + 100;
        int milk = milkSlot(farmer);
        if (milk < 0 && bucketSlot(farmer) < 0) return false;
        patient = world.getEntitiesOfClass(VillagerEntityMCA.class, farmer.getBoundingBox().inflate(16),
                        other -> other != farmer && needsDelivery(other))
                .stream().sorted(Comparator.comparingDouble(farmer::distanceToSqr))
                .limit(4).filter(other -> reachable(farmer, other)).findFirst().orElse(null);
        if (patient == null) return false;
        if (milk >= 0) return true;
        cow = world.getEntitiesOfClass(Cow.class, farmer.getBoundingBox().inflate(16), c -> c.isAlive() && !c.isBaby())
                .stream().sorted(Comparator.comparingDouble(farmer::distanceToSqr))
                .limit(4).filter(c -> reachable(farmer, c)).findFirst().orElse(null);
        return cow != null;
    }

    private static boolean needsDelivery(VillagerEntityMCA person) {
        return person.isAlive() && !person.isBaby() && !person.isKidnapped() && !person.isHostile()
                && person.needsMilk() && milkSlot(person) < 0
                && !person.getMainHandItem().is(Items.MILK_BUCKET)
                && person.getInventory().canAddItem(new ItemStack(Items.MILK_BUCKET));
    }

    private static boolean reachable(VillagerEntityMCA farmer, LivingEntity target) {
        if (inReach(farmer, target)) return true;
        var path = farmer.getNavigation().createPath(target, 2);
        return path != null && path.canReach();
    }

    private static boolean inReach(VillagerEntityMCA farmer, LivingEntity target) {
        return farmer.distanceToSqr(target) <= 9 && farmer.hasLineOfSight(target);
    }

    @Override protected boolean canStillUse(ServerLevel world, VillagerEntityMCA farmer, long time) {
        return patient != null && available(farmer) && patient.level() == world && needsDelivery(patient)
                && (cow == null ? milkSlot(farmer) >= 0
                        : cow.isAlive() && cow.level() == world && bucketSlot(farmer) >= 0);
    }

    @Override protected void start(ServerLevel world, VillagerEntityMCA farmer, long time) {
        approach = new WalkTarget(new EntityTracker(cow == null ? patient : cow, false), 0.55F, 2);
        farmer.getBrain().setMemory(MemoryModuleType.WALK_TARGET, approach);
    }

    @Override protected void tick(ServerLevel world, VillagerEntityMCA farmer, long time) {
        LivingEntity target = cow == null ? patient : cow;
        if (!inReach(farmer, target)) {
            farmer.getBrain().setMemory(MemoryModuleType.WALK_TARGET, approach);
            return;
        }
        var inventory = farmer.getInventory();
        if (cow != null) {
            int slot = bucketSlot(farmer);
            ItemStack bucket = inventory.getItem(slot);
            ItemStack milk = new ItemStack(Items.MILK_BUCKET);
            if (bucket.getCount() == 1) inventory.setItem(slot, milk);
            else if (inventory.canAddItem(milk) && inventory.addItem(milk).isEmpty()) bucket.shrink(1);
            else { patient = null; return; }
            cow.playSound(SoundEvents.COW_MILK, 1.0F, 1.0F);
            farmer.swing(farmer.getDominantHand());
            cow = null;
            approach = new WalkTarget(new EntityTracker(patient, false), 0.55F, 2);
            farmer.getBrain().setMemory(MemoryModuleType.WALK_TARGET, approach);
            return;
        }
        int slot = milkSlot(farmer);
        if (slot >= 0 && patient.getInventory().addItem(new ItemStack(Items.MILK_BUCKET)).isEmpty()) {
            inventory.removeItem(slot, 1);
            farmer.swing(farmer.getDominantHand());
        }
        patient = null;
        nextSearch = time + 300;
    }

    @Override protected void stop(ServerLevel world, VillagerEntityMCA farmer, long time) {
        if (approach != null && farmer.getBrain().getMemoryInternal(MemoryModuleType.WALK_TARGET).orElse(null) == approach) {
            farmer.getBrain().eraseMemory(MemoryModuleType.WALK_TARGET);
            farmer.getNavigation().stop();
        }
        patient = null;
        cow = null;
        approach = null;
    }
}
