package com.ancientkira.mca.server;

import com.ancientkira.mca.entity.VillagerEntityMCA;
import com.ancientkira.mca.entity.ai.brain.tasks.PanicShelterTask;
import com.ancientkira.mca.entity.ai.BreedableRelationship;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.behavior.EntityTracker;
import net.minecraft.world.entity.ai.memory.MemoryModuleType;
import net.minecraft.world.entity.ai.memory.WalkTarget;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * During rainy weather or at night, villagers (especially spouses) drag loved ones or neighbors by the hand indoors.
 * If hit, the spouse or escorting villager immediately releases the hand, panics, screams, and pauses escorting.
 */
public final class RainEscort {
    private RainEscort() { }

    public enum EscortReason {
        RAIN,
        NIGHT
    }

    public static final class EscortSession {
        public final UUID leaderId;
        public final UUID targetId;
        public final boolean isSpouse;
        public final EscortReason reason;
        public boolean handGrabbed;
        public BlockPos shelterPos;
        public final long startTime;

        public EscortSession(UUID leaderId, UUID targetId, boolean isSpouse, EscortReason reason, BlockPos shelterPos, long startTime) {
            this.leaderId = leaderId;
            this.targetId = targetId;
            this.isSpouse = isSpouse;
            this.reason = reason;
            this.shelterPos = shelterPos;
            this.startTime = startTime;
        }
    }

    private static final Map<UUID, EscortSession> ACTIVE_BY_LEADER = new ConcurrentHashMap<>();
    private static final Map<UUID, UUID> TARGET_TO_LEADER = new ConcurrentHashMap<>();
    private static final Map<UUID, Long> COOLDOWNS = new ConcurrentHashMap<>();

    public static boolean isEscorting(UUID uuid) {
        return ACTIVE_BY_LEADER.containsKey(uuid) || TARGET_TO_LEADER.containsKey(uuid);
    }

    public static void onHit(VillagerEntityMCA villager, DamageSource source) {
        if (villager.level().isClientSide()) return;
        UUID villagerId = villager.getUUID();
        long now = villager.level().getGameTime();

        // Release immediately if this villager is an escort leader
        EscortSession session = ACTIVE_BY_LEADER.remove(villagerId);
        if (session != null) {
            TARGET_TO_LEADER.remove(session.targetId);
            COOLDOWNS.put(villagerId, now + 400); // 20s cooldown
            villager.markScreaming();
            villager.getNavigation().stop();
            villager.getBrain().eraseMemory(MemoryModuleType.WALK_TARGET);
            return;
        }

        // Release if this villager was the target being escorted
        UUID leaderId = TARGET_TO_LEADER.remove(villagerId);
        if (leaderId != null) {
            ACTIVE_BY_LEADER.remove(leaderId);
            COOLDOWNS.put(leaderId, now + 400);
            if (villager.level() instanceof ServerLevel serverLevel
                    && serverLevel.getEntity(leaderId) instanceof VillagerEntityMCA leader) {
                leader.markScreaming();
                leader.getNavigation().stop();
                leader.getBrain().eraseMemory(MemoryModuleType.WALK_TARGET);
            }
        }
    }

    public static void tick(VillagerEntityMCA villager) {
        if (villager.level().isClientSide() || !(villager.level() instanceof ServerLevel world)) return;
        if (!villager.isAlive() || villager.isKidnapped() || villager.isNoAi()) {
            release(villager.getUUID());
            return;
        }

        long now = world.getGameTime();

        // Check if already active leader
        EscortSession session = ACTIVE_BY_LEADER.get(villager.getUUID());
        if (session != null) {
            tickActiveSession(world, villager, session, now);
            return;
        }

        // Evaluate every 10 ticks (0.5s) for snappy response when switching game modes or weather changes
        if (villager.tickCount % 10 != 0) return;

        // Must be raining or night
        boolean isRain = world.isRaining() || world.getRainLevel(1.0F) > 0.05F;
        boolean isNight = world.isDarkOutside();
        if (!isRain && !isNight) return;

        // Villager must not be on cooldown
        Long cd = COOLDOWNS.get(villager.getUUID());
        if (cd != null && now < cd) return;

        // Villager must not be panicking, busy, or riding
        if (villager.getVillagerBrain().isPanicking() || villager.isTooBusyToTalk() || villager.isPassenger()) return;

        // If the villager is sleeping in bed, check if their spouse or family member is outside in danger!
        if (villager.isSleeping()) {
            if (shouldWakeUpForLovedOne(world, villager)) {
                villager.stopSleeping();
            } else {
                return;
            }
        }

        findTargetAndStart(world, villager, now, isNight ? EscortReason.NIGHT : EscortReason.RAIN);
    }

    private static boolean shouldWakeUpForLovedOne(ServerLevel world, VillagerEntityMCA villager) {
        BreedableRelationship rel = villager.getRelationships();
        Optional<UUID> partnerUuid = rel.getPartnerUUID();

        // Check spouse first
        if (partnerUuid.isPresent()) {
            ServerPlayer spouse = world.getServer().getPlayerList().getPlayer(partnerUuid.get());
            if (spouse != null && spouse.level() == world && spouse.isAlive()
                    && !spouse.isCreative() && !spouse.isSpectator()
                    && villager.distanceToSqr(spouse) <= 32 * 32
                    && !PanicShelterTask.sheltered(world, villager, spouse.blockPosition())) {
                return true;
            }
            if (world.getEntity(partnerUuid.get()) instanceof VillagerEntityMCA spouseVillager
                    && spouseVillager.isAlive() && !spouseVillager.isSleeping()
                    && villager.distanceToSqr(spouseVillager) <= 32 * 32
                    && !PanicShelterTask.sheltered(world, villager, spouseVillager.blockPosition())) {
                return true;
            }
        }

        // Check nearby family members
        for (ServerPlayer player : world.players()) {
            if (!player.isCreative() && !player.isSpectator() && player.isAlive()
                    && villager.distanceToSqr(player) <= 24 * 24
                    && (rel.isMarriedTo(player.getUUID()) || rel.getFamilyEntry().isFamilyMember(player.getUUID()))
                    && !PanicShelterTask.sheltered(world, villager, player.blockPosition())) {
                return true;
            }
        }
        return false;
    }

    private static void tickActiveSession(ServerLevel world, VillagerEntityMCA leader, EscortSession session, long now) {
        // Stop if neither rain nor night anymore
        boolean isRain = world.isRaining() || world.getRainLevel(1.0F) > 0.01F;
        boolean isNight = world.isDarkOutside();
        if (!isRain && !isNight) {
            release(leader.getUUID());
            return;
        }

        Entity targetEntity = world.getEntity(session.targetId);
        if (targetEntity == null || !targetEntity.isAlive() || targetEntity.level() != world) {
            release(leader.getUUID());
            return;
        }

        // Respect creative and spectator mode for players
        if (targetEntity instanceof ServerPlayer player && (player.isCreative() || player.isSpectator())) {
            release(leader.getUUID());
            return;
        }

        double distSq = leader.distanceToSqr(targetEntity);
        if (distSq > 36 * 36) {
            release(leader.getUUID());
            return;
        }

        // Phase 1: Approaching to grab hand
        if (!session.handGrabbed) {
            if (distSq <= 3.5 * 3.5) {
                session.handGrabbed = true;
                speakTakeHand(leader, targetEntity, session.isSpouse, session.reason);
                session.shelterPos = PanicShelterTask.findIndoorShelter(world, leader);
                if (session.shelterPos == null) {
                    session.shelterPos = leader.blockPosition();
                }
            } else {
                leader.getBrain().setMemory(MemoryModuleType.WALK_TARGET,
                        new WalkTarget(new EntityTracker(targetEntity, false), 0.75F, 1));
                leader.getNavigation().moveTo(targetEntity, 0.75F);
                leader.getLookControl().setLookAt(targetEntity, 30, 30);
                return;
            }
        }

        // Phase 2: Hand grabbed! Leading target to shelter
        if (session.shelterPos == null || !PanicShelterTask.sheltered(world, leader, session.shelterPos)) {
            session.shelterPos = PanicShelterTask.findIndoorShelter(world, leader);
            if (session.shelterPos == null) {
                session.shelterPos = leader.blockPosition();
            }
        }

        leader.getBrain().setMemory(MemoryModuleType.WALK_TARGET, new WalkTarget(session.shelterPos, 0.65F, 0));
        if (leader.getNavigation().isDone() || leader.tickCount % 10 == 0) {
            leader.getNavigation().moveTo(session.shelterPos.getX() + 0.5, session.shelterPos.getY(), session.shelterPos.getZ() + 0.5, 0.65F);
        }

        // Guide target entity along
        if (targetEntity instanceof ServerPlayer player) {
            double playerDist = player.distanceTo(leader);
            if (playerDist > 1.6 && playerDist < 8.0) {
                Vec3 dir = leader.position().subtract(player.position()).normalize().scale(0.20);
                player.setDeltaMovement(player.getDeltaMovement().add(dir.x, 0.02, dir.z));
                player.connection.send(new net.minecraft.network.protocol.game.ClientboundSetEntityMotionPacket(player));
            }
            leader.getLookControl().setLookAt(player, 25, 25);
        } else if (targetEntity instanceof VillagerEntityMCA targetVillager) {
            targetVillager.getBrain().setMemory(MemoryModuleType.WALK_TARGET,
                    new WalkTarget(new EntityTracker(leader, false), 0.65F, 1));
            targetVillager.getNavigation().moveTo(leader, 0.65F);
        }

        // Check arrival indoors
        boolean leaderIndoors = PanicShelterTask.sheltered(world, leader, leader.blockPosition());
        boolean targetIndoors = PanicShelterTask.sheltered(world, leader, targetEntity.blockPosition());
        if (leaderIndoors && targetIndoors) {
            speakSafeIndoors(leader, targetEntity, session.isSpouse, session.reason);
            COOLDOWNS.put(leader.getUUID(), now + 600);
            release(leader.getUUID());
        }
    }

    private static void findTargetAndStart(ServerLevel world, VillagerEntityMCA leader, long now, EscortReason reason) {
        BreedableRelationship rel = leader.getRelationships();
        Optional<UUID> partnerUuid = rel.getPartnerUUID();
        LivingEntity chosenTarget = null;
        boolean isSpouse = false;

        // Priority 1: Spouse
        for (ServerPlayer player : world.players()) {
            if (player.isCreative() || player.isSpectator() || !player.isAlive()) continue;
            if (leader.distanceToSqr(player) > 32 * 32) continue;
            if (rel.isMarriedTo(player.getUUID()) || (partnerUuid.isPresent() && partnerUuid.get().equals(player.getUUID()))) {
                if (!PanicShelterTask.sheltered(world, leader, player.blockPosition())
                        && !TARGET_TO_LEADER.containsKey(player.getUUID())
                        && canReach(leader, player)) {
                    chosenTarget = player;
                    isSpouse = true;
                    break;
                }
            }
        }

        if (chosenTarget == null && partnerUuid.isPresent()) {
            if (world.getEntity(partnerUuid.get()) instanceof VillagerEntityMCA spouseVillager
                    && spouseVillager.isAlive() && !spouseVillager.isSleeping()
                    && leader.distanceToSqr(spouseVillager) <= 32 * 32
                    && !PanicShelterTask.sheltered(world, leader, spouseVillager.blockPosition())
                    && !TARGET_TO_LEADER.containsKey(spouseVillager.getUUID())
                    && canReach(leader, spouseVillager)) {
                chosenTarget = spouseVillager;
                isSpouse = true;
            }
        }

        // Priority 2: Family members & nearby players/villagers outside
        if (chosenTarget == null) {
            List<LivingEntity> potentialTargets = new ArrayList<>();

            for (ServerPlayer player : world.players()) {
                if (!player.isCreative() && !player.isSpectator() && player.isAlive()
                        && leader.distanceToSqr(player) <= 32 * 32
                        && !PanicShelterTask.sheltered(world, leader, player.blockPosition())
                        && !TARGET_TO_LEADER.containsKey(player.getUUID())
                        && canReach(leader, player)) {
                    potentialTargets.add(player);
                }
            }

            List<VillagerEntityMCA> nearbyVillagers = world.getEntitiesOfClass(
                    VillagerEntityMCA.class,
                    leader.getBoundingBox().inflate(24.0),
                    other -> other != leader && other.isAlive() && !other.isSleeping() && !other.isKidnapped()
                            && !PanicShelterTask.sheltered(world, leader, other.blockPosition())
                            && !TARGET_TO_LEADER.containsKey(other.getUUID())
                            && !ACTIVE_BY_LEADER.containsKey(other.getUUID())
                            && canReach(leader, other)
            );
            potentialTargets.addAll(nearbyVillagers);

            if (!potentialTargets.isEmpty()) {
                potentialTargets.sort(Comparator
                        .<LivingEntity, Boolean>comparing(e -> !RaiderSocial.isFamily(leader, e))
                        .thenComparingDouble(leader::distanceToSqr));
                chosenTarget = potentialTargets.get(0);
                isSpouse = false;
            }
        }

        if (chosenTarget == null) return;

        BlockPos shelter = PanicShelterTask.findIndoorShelter(world, leader);
        if (shelter == null) {
            shelter = leader.blockPosition();
        }

        EscortSession session = new EscortSession(leader.getUUID(), chosenTarget.getUUID(), isSpouse, reason, shelter, now);
        ACTIVE_BY_LEADER.put(leader.getUUID(), session);
        TARGET_TO_LEADER.put(chosenTarget.getUUID(), leader.getUUID());
    }

    private static boolean canReach(VillagerEntityMCA leader, Entity target) {
        if (leader.distanceToSqr(target) > 32 * 32) return false;
        if (Math.abs(leader.getY() - target.getY()) > 10) return false;
        if (leader.distanceToSqr(target) <= 8 * 8) return true;
        if (leader.getSensing().hasLineOfSight(target)) return true;
        var path = leader.getNavigation().createPath(target, 2);
        return path != null && (path.canReach() || path.getDistToTarget() <= 4.0F || path.getNodeCount() > 0);
    }

    private static void speakTakeHand(VillagerEntityMCA leader, Entity target, boolean isSpouse, EscortReason reason) {
        if (target instanceof ServerPlayer player) {
            String prefix = reason == EscortReason.NIGHT ? "villager.night_escort." : "villager.rain_escort.";
            String key = prefix + (isSpouse ? "spouse" : "relative");
            leader.sendChatMessage(player, key);
        }
    }

    private static void speakSafeIndoors(VillagerEntityMCA leader, Entity target, boolean isSpouse, EscortReason reason) {
        if (target instanceof ServerPlayer player) {
            String prefix = reason == EscortReason.NIGHT ? "villager.night_escort." : "villager.rain_escort.";
            String key = prefix + (isSpouse ? "safe_spouse" : "safe");
            leader.sendChatMessage(player, key);
        }
    }

    public static void release(UUID uuid) {
        EscortSession session = ACTIVE_BY_LEADER.remove(uuid);
        if (session != null) {
            TARGET_TO_LEADER.remove(session.targetId);
        } else {
            UUID leaderId = TARGET_TO_LEADER.remove(uuid);
            if (leaderId != null) {
                ACTIVE_BY_LEADER.remove(leaderId);
            }
        }
    }
}
