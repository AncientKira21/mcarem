package com.ancientkira.mca.server;

import com.ancientkira.mca.entity.VillagerEntityMCA;
import com.ancientkira.mca.entity.ai.navigation.TerrainSafety;
import com.ancientkira.mca.registry.ProfessionsMCA;
import com.ancientkira.mca.server.world.data.Village;
import com.ancientkira.mca.server.world.data.VillageManager;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.ai.memory.MemoryModuleType;
import net.minecraft.world.entity.ai.memory.WalkTarget;
import net.minecraft.world.entity.schedule.Activity;
import net.minecraft.world.level.block.BedBlock;
import net.minecraft.world.level.block.state.properties.BedPart;
import net.minecraft.world.phys.Vec3;
import java.util.*;

/** Temporary hospital beds do not replace the patient's home or workplace. */
public final class InfirmaryCare {
    private static final class Stay {
        final BlockPos bed; final long started; long lastTick = Long.MIN_VALUE;
        Stay(BlockPos bed, long started) { this.bed = bed; this.started = started; }
    }
    private static final Map<VillagerEntityMCA, Stay> PATIENTS = new com.google.common.collect.MapMaker().weakKeys().makeMap();
    private static final Map<com.ancientkira.mca.entity.ZombieVillagerEntityMCA, Stay> ZOMBIE_PATIENTS = new com.google.common.collect.MapMaker().weakKeys().makeMap();
    private static final Map<net.minecraft.world.entity.monster.zombie.ZombifiedPiglin, Stay> ZOMBIFIED_PIGLIN_PATIENTS = new com.google.common.collect.MapMaker().weakKeys().makeMap();
    private InfirmaryCare() { }
    public static boolean isPatient(VillagerEntityMCA person) { return PATIENTS.containsKey(person); }
    public static boolean isZombiePatient(com.ancientkira.mca.entity.ZombieVillagerEntityMCA zombie) { return ZOMBIE_PATIENTS.containsKey(zombie); }
    public static boolean isZombifiedPiglinPatient(net.minecraft.world.entity.monster.zombie.ZombifiedPiglin piglin) { return ZOMBIFIED_PIGLIN_PATIENTS.containsKey(piglin); }
    public static boolean isInfirmaryBed(ServerLevel world, BlockPos pos) {
        return PATIENTS.entrySet().stream().anyMatch(e -> e.getKey().isAlive() && e.getKey().level() == world && e.getValue().bed.equals(pos))
                || ZOMBIE_PATIENTS.entrySet().stream().anyMatch(e -> e.getKey().isAlive() && e.getKey().level() == world && e.getValue().bed.equals(pos))
                || ZOMBIFIED_PIGLIN_PATIENTS.entrySet().stream().anyMatch(e -> e.getKey().isAlive() && e.getKey().level() == world && e.getValue().bed.equals(pos));
    }
    public static boolean isRegisteredInfirmaryBed(ServerLevel world, BlockPos pos) {
        return VillageManager.get(world).findVillages(village -> village.isWithinBorder(pos, 0))
                .anyMatch(village -> containsInfirmaryBed(village, pos));
    }

    private static boolean containsInfirmaryBed(Village village, BlockPos pos) {
        return village.getBuildingsOfType("infirmary").anyMatch(building -> building.containsPos(pos));
    }

    private static boolean sick(VillagerEntityMCA person) {
        return person.isInfected() || com.ancientkira.mca.compat.SickenedCompat.sick(person) || person.hasEffect(MobEffects.WITHER);
    }
    public static boolean emergency(VillagerEntityMCA person) {
        return person.isAlive() && person.getHealth() <= 1 && !person.isKidnapped()
                && !person.isNoAi() && !ProfessionsMCA.isRaider(person.getProfession());
    }
    public static void tick(VillagerEntityMCA person) {
        if (!(person.level() instanceof ServerLevel world)) return;
        Stay stay = PATIENTS.get(person);
        if (!person.isAlive() || person.isRemoved() || person.isKidnapped() || person.isNoAi()
                || ProfessionsMCA.isRaider(person.getProfession()) || VillageWarfare.isFunFighting(person)) {
            if (stay != null) discharge(person, false);
            return;
        }
        if (stay == null && (!emergency(person) && person.tickCount % 40 != 0
                || !sick(person) && person.getHealth() > person.getMaxHealth() * .25F
                || !emergency(person) && person.getInteractions().getInteractingPlayer().isPresent())) return;

        var homeVillage = person.getResidency().getHomeVillage();
        if (stay != null && (homeVillage.isEmpty() || !containsInfirmaryBed(homeVillage.get(), stay.bed))) {
            discharge(person, false);
            return;
        }
        if (stay == null) {
            Optional<BlockPos> bed = homeVillage.stream().flatMap(v -> v.getBuildingsOfType("infirmary"))
                    .flatMap(building -> building.getBlockPosStream())
                    .filter(pos -> world.hasChunkAt(pos))
                    .filter(pos -> BedCompatibility.isBed(world.getBlockState(pos))
                            && world.getBlockState(pos).getValue(BedBlock.PART) == BedPart.HEAD
                            && !world.getBlockState(pos).getValue(BedBlock.OCCUPIED))
                    .filter(pos -> world.getFluidState(pos).isEmpty()
                            && world.getBlockState(pos.above()).getCollisionShape(world, pos.above()).isEmpty())
                    .filter(pos -> PATIENTS.entrySet().stream().noneMatch(e -> e.getKey().isAlive()
                            && e.getKey().level() == world && e.getValue().bed.equals(pos)))
                    .filter(pos -> ZOMBIE_PATIENTS.entrySet().stream().noneMatch(e -> e.getKey().isAlive()
                            && e.getKey().level() == world && e.getValue().bed.equals(pos)))
                    .filter(pos -> ZOMBIFIED_PIGLIN_PATIENTS.entrySet().stream().noneMatch(e -> e.getKey().isAlive()
                            && e.getKey().level() == world && e.getValue().bed.equals(pos)))
                    .sorted(Comparator.comparingDouble(pos -> person.distanceToSqr(Vec3.atCenterOf(pos))))
                    .filter(pos -> { if (emergency(person)) return true; var path = person.getNavigation().createPath(pos, 1); return path != null && path.canReach(); })
                    .findFirst();
            if (bed.isEmpty()) return;
            stay = new Stay(bed.get().immutable(), world.getGameTime());
            PATIENTS.put(person, stay);
            person.getVillagerBrain().abandonJob();
            if (emergency(person)) {
                person.getBrain().eraseMemory(MemoryModuleType.ATTACK_TARGET);
                person.setTarget(null);
                person.getNavigation().stop();
                person.stopRiding();
                person.setDeltaMovement(Vec3.ZERO);
                person.setRemainingFireTicks(0);
                person.fallDistance = 0;
                person.teleportTo(stay.bed.getX() + .5, stay.bed.getY() + .5625, stay.bed.getZ() + .5);
                person.startSleeping(stay.bed);
            }
        }
        if (emergency(person) && !person.isSleeping()) {
            person.getBrain().eraseMemory(MemoryModuleType.ATTACK_TARGET);
            person.setTarget(null);
            person.getNavigation().stop();
            person.setDeltaMovement(Vec3.ZERO);
            person.teleportTo(stay.bed.getX() + .5, stay.bed.getY() + .5625, stay.bed.getZ() + .5);
            person.startSleeping(stay.bed);
        }
        if (stay.lastTick == world.getGameTime()) return;
        stay.lastTick = world.getGameTime();
        if (!(BedCompatibility.isBed(world.getBlockState(stay.bed)))
                || world.getGameTime() - stay.started > 12000
                || !sick(person) && person.getHealth() >= person.getMaxHealth() * .85F) {
            discharge(person, true);
            return;
        }
        person.getBrain().setActiveActivityIfPossible(Activity.IDLE);
        if (person.distanceToSqr(Vec3.atCenterOf(stay.bed)) > 4) {
            if (person.isSleeping()) person.stopSleeping();
            person.setRestingInInfirmary(false);
            person.getBrain().setMemory(MemoryModuleType.WALK_TARGET, new WalkTarget(stay.bed, .65F, 1));
            return;
        }
        person.getBrain().eraseMemory(MemoryModuleType.WALK_TARGET);
        person.getNavigation().stop();
        person.setXxa(0); person.setZza(0);
        person.setDeltaMovement(0, person.getDeltaMovement().y, 0);
        person.setRestingInInfirmary(false);
        if (!person.isSleeping()) person.startSleeping(stay.bed);
        if (person.getHealth() < person.getMaxHealth() * .85F && person.tickCount % 40 == 0) person.heal(1);
    }
    public static void tickZombie(com.ancientkira.mca.entity.ZombieVillagerEntityMCA zombie) {
        if (!(zombie.level() instanceof ServerLevel world)) return;
        Stay stay = ZOMBIE_PATIENTS.get(zombie);
        if (!zombie.isAlive() || zombie.isRemoved()) {
            if (stay != null) dischargeZombie(zombie);
            return;
        }
        if (stay == null) {
            if (zombie.tickCount % 20 != 0) return;
            var villages = com.ancientkira.mca.server.world.data.VillageManager.get(world).findVillages(v -> v.isWithinBorder(zombie.blockPosition(), 128));
            Optional<BlockPos> bed = villages.flatMap(v -> v.getBuildingsOfType("infirmary"))
                    .flatMap(building -> building.getBlockPosStream())
                    .filter(pos -> world.hasChunkAt(pos))
                    .filter(pos -> BedCompatibility.isBed(world.getBlockState(pos))
                            && world.getBlockState(pos).getValue(BedBlock.PART) == BedPart.HEAD
                            && !world.getBlockState(pos).getValue(BedBlock.OCCUPIED))
                    .filter(pos -> world.getFluidState(pos).isEmpty()
                            && world.getBlockState(pos.above()).getCollisionShape(world, pos.above()).isEmpty())
                    .filter(pos -> PATIENTS.entrySet().stream().noneMatch(e -> e.getKey().isAlive()
                            && e.getKey().level() == world && e.getValue().bed.equals(pos)))
                    .filter(pos -> ZOMBIE_PATIENTS.entrySet().stream().noneMatch(e -> e.getKey().isAlive()
                            && e.getKey().level() == world && e.getValue().bed.equals(pos)))
                    .filter(pos -> ZOMBIFIED_PIGLIN_PATIENTS.entrySet().stream().noneMatch(e -> e.getKey().isAlive()
                            && e.getKey().level() == world && e.getValue().bed.equals(pos)))
                    .filter(pos -> zombie.distanceToSqr(Vec3.atCenterOf(pos)) <= 128 * 128)
                    .sorted(Comparator.comparingDouble(pos -> zombie.distanceToSqr(Vec3.atCenterOf(pos))))
                    .filter(pos -> { var path = zombie.getNavigation().createPath(pos, 1); return path != null && path.canReach(); })
                    .findFirst();
            if (bed.isEmpty()) return;
            stay = new Stay(bed.get().immutable(), world.getGameTime());
            ZOMBIE_PATIENTS.put(zombie, stay);
            zombie.setTarget(null);
        }
        if (stay.lastTick == world.getGameTime()) return;
        stay.lastTick = world.getGameTime();
        if (!(BedCompatibility.isBed(world.getBlockState(stay.bed)))) {
            dischargeZombie(zombie);
            return;
        }
        zombie.setTarget(null);
        zombie.setRemainingFireTicks(0);
        if (zombie.distanceToSqr(Vec3.atCenterOf(stay.bed)) > 3.0) {
            if (zombie.isSleeping()) zombie.stopSleeping();
            zombie.getNavigation().moveTo(stay.bed.getX() + 0.5, stay.bed.getY(), stay.bed.getZ() + 0.5, 1.0);
            return;
        }
        zombie.getNavigation().stop();
        zombie.setDeltaMovement(0, zombie.getDeltaMovement().y, 0);
        if (!zombie.isSleeping()) {
            zombie.teleportTo(stay.bed.getX() + 0.5, stay.bed.getY() + 0.5625, stay.bed.getZ() + 0.5);
            zombie.startSleeping(stay.bed);
        }
    }
    public static void dischargeZombie(com.ancientkira.mca.entity.ZombieVillagerEntityMCA zombie) {
        ZOMBIE_PATIENTS.remove(zombie);
        if (zombie.isSleeping()) zombie.stopSleeping();
        zombie.getNavigation().stop();
    }
    public static void tickZombifiedPiglin(net.minecraft.world.entity.monster.zombie.ZombifiedPiglin zombie) {
        if (!(zombie.level() instanceof ServerLevel world)) return;
        Stay stay = ZOMBIFIED_PIGLIN_PATIENTS.get(zombie);
        if (!zombie.isAlive() || zombie.isRemoved()) {
            if (stay != null) dischargeZombifiedPiglin(zombie);
            return;
        }
        if (stay == null) {
            if (zombie.tickCount % 20 != 0) return;
            boolean injured = zombie.getHealth() < zombie.getMaxHealth();
            boolean curing = zombie.entityTags().stream().anyMatch(tag -> tag.startsWith("mca_piglin_cure:"));
            if (!injured && !curing) return;

            var villages = com.ancientkira.mca.server.world.data.VillageManager.get(world).findVillages(v -> v.isWithinBorder(zombie.blockPosition(), 128));
            Optional<BlockPos> bed = villages.flatMap(v -> v.getBuildingsOfType("infirmary"))
                    .flatMap(building -> building.getBlockPosStream())
                    .filter(pos -> world.hasChunkAt(pos))
                    .filter(pos -> BedCompatibility.isBed(world.getBlockState(pos))
                            && world.getBlockState(pos).getValue(BedBlock.PART) == BedPart.HEAD
                            && !world.getBlockState(pos).getValue(BedBlock.OCCUPIED))
                    .filter(pos -> world.getFluidState(pos).isEmpty()
                            && world.getBlockState(pos.above()).getCollisionShape(world, pos.above()).isEmpty())
                    .filter(pos -> PATIENTS.entrySet().stream().noneMatch(e -> e.getKey().isAlive()
                            && e.getKey().level() == world && e.getValue().bed.equals(pos)))
                    .filter(pos -> ZOMBIE_PATIENTS.entrySet().stream().noneMatch(e -> e.getKey().isAlive()
                            && e.getKey().level() == world && e.getValue().bed.equals(pos)))
                    .filter(pos -> ZOMBIFIED_PIGLIN_PATIENTS.entrySet().stream().noneMatch(e -> e.getKey().isAlive()
                            && e.getKey().level() == world && e.getValue().bed.equals(pos)))
                    .filter(pos -> zombie.distanceToSqr(Vec3.atCenterOf(pos)) <= 128 * 128)
                    .sorted(Comparator.comparingDouble(pos -> zombie.distanceToSqr(Vec3.atCenterOf(pos))))
                    .filter(pos -> { var path = zombie.getNavigation().createPath(pos, 1); return path != null && path.canReach(); })
                    .findFirst();
            if (bed.isEmpty()) return;
            stay = new Stay(bed.get().immutable(), world.getGameTime());
            ZOMBIFIED_PIGLIN_PATIENTS.put(zombie, stay);
            zombie.setTarget(null);
        }
        if (stay.lastTick == world.getGameTime()) return;
        stay.lastTick = world.getGameTime();
        if (!(BedCompatibility.isBed(world.getBlockState(stay.bed)))) {
            dischargeZombifiedPiglin(zombie);
            return;
        }
        boolean curing = zombie.entityTags().stream().anyMatch(tag -> tag.startsWith("mca_piglin_cure:"));
        if (!curing && zombie.getHealth() >= zombie.getMaxHealth() && world.getGameTime() - stay.started > 200) {
            dischargeZombifiedPiglin(zombie);
            return;
        }
        zombie.setTarget(null);
        zombie.setRemainingFireTicks(0);
        if (zombie.distanceToSqr(Vec3.atCenterOf(stay.bed)) > 3.0) {
            if (zombie.isSleeping()) zombie.stopSleeping();
            zombie.getNavigation().moveTo(stay.bed.getX() + 0.5, stay.bed.getY(), stay.bed.getZ() + 0.5, 1.0);
            return;
        }
        zombie.getNavigation().stop();
        zombie.setDeltaMovement(0, zombie.getDeltaMovement().y, 0);
        if (!zombie.isSleeping()) {
            zombie.teleportTo(stay.bed.getX() + 0.5, stay.bed.getY() + 0.5625, stay.bed.getZ() + 0.5);
            zombie.startSleeping(stay.bed);
        }
        if (zombie.tickCount % 40 == 0 && zombie.getHealth() < zombie.getMaxHealth()) {
            zombie.heal(1.0F);
        }
    }
    public static void dischargeZombifiedPiglin(net.minecraft.world.entity.monster.zombie.ZombifiedPiglin zombie) {
        ZOMBIFIED_PIGLIN_PATIENTS.remove(zombie);
        if (zombie.isSleeping()) zombie.stopSleeping();
        zombie.getNavigation().stop();
    }
    private static void discharge(VillagerEntityMCA person, boolean leave) {
        Stay stay = PATIENTS.remove(person);
        person.setRestingInInfirmary(false);
        if (person.isSleeping()) person.stopSleeping();
        person.getBrain().eraseMemory(MemoryModuleType.WALK_TARGET);
        person.getNavigation().stop();
        if (leave && stay != null) {
            var building = person.getResidency().getHomeVillage().flatMap(v -> v.getBuildingAt(stay.bed));
            for (BlockPos pos : BlockPos.betweenClosed(stay.bed.offset(-12, -1, -12), stay.bed.offset(12, 1, 12))) {
                if (building.filter(b -> b.containsPos(pos)).isPresent() || !TerrainSafety.solidFloor(person.level(), pos)
                        || !TerrainSafety.clear(person.level(), pos) || TerrainSafety.dangerousEdge(person.level(), pos)) continue;
                var path = person.getNavigation().createPath(pos, 0);
                if (path != null && path.canReach()) {
                    person.getBrain().setMemory(MemoryModuleType.WALK_TARGET, new WalkTarget(pos.immutable(), .65F, 1));
                    break;
                }
            }
        }
        person.getBrain().updateActivityFromSchedule(person.level().environmentAttributes(), person.level().getGameTime(), person.position());
    }
    public static final class CareActivity extends net.minecraft.world.entity.ai.behavior.Behavior<VillagerEntityMCA> {
        public CareActivity() { super(com.google.common.collect.ImmutableMap.of(), 1200); }
        @Override protected boolean checkExtraStartConditions(ServerLevel world, VillagerEntityMCA p) { return isPatient(p); }
        @Override protected boolean canStillUse(ServerLevel world, VillagerEntityMCA p, long time) { return isPatient(p); }
        @Override protected void start(ServerLevel world, VillagerEntityMCA p, long time) { InfirmaryCare.tick(p); }
        @Override protected void tick(ServerLevel world, VillagerEntityMCA p, long time) { InfirmaryCare.tick(p); }
    }
}
