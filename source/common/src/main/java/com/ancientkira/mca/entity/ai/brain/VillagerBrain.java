package com.ancientkira.mca.entity.ai.brain;

import com.ancientkira.mca.Config;
import com.ancientkira.mca.entity.Status;
import com.ancientkira.mca.entity.VillagerEntityMCA;
import com.ancientkira.mca.entity.VillagerLike;
import com.ancientkira.mca.entity.ai.*;
import com.ancientkira.mca.entity.ai.relationship.AgeState;
import com.ancientkira.mca.entity.ai.relationship.Personality;
import com.ancientkira.mca.registry.CriterionMCA;
import com.ancientkira.mca.util.network.datasync.CDataManager;
import com.ancientkira.mca.util.network.datasync.CDataParameter;
import com.ancientkira.mca.util.network.datasync.CEnumParameter;
import com.ancientkira.mca.util.network.datasync.CParameter;
import com.ancientkira.mca.util.network.datasync.CResourceLocationParameter;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.memory.MemoryModuleType;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.schedule.Activity;
import org.jetbrains.annotations.Nullable;

import java.util.*;

import static com.ancientkira.mca.entity.ai.MemoryModuleTypeMCA.LAST_GRIEVE;

/**
 * Handles memory and complex bodily functions. Such as walking, and not being a nitwit.
 */
public class VillagerBrain<E extends Mob & VillagerLike<E>> {
    private static final CDataParameter<CompoundTag> MEMORIES = CParameter.create("Memories", new CompoundTag());
    private static final CDataParameter<CompoundTag> VILLAGER_FRIENDSHIPS = CParameter.create("VillagerFriendships", new CompoundTag());
    private static final CResourceLocationParameter PERSONALITY = CParameter.create("Personality", Personality.UNASSIGNED.getId());
    private static final CDataParameter<Integer> MOOD = CParameter.create("Mood", 0);
    private static final CEnumParameter<MoveState> MOVE_STATE = CParameter.create("MoveState", MoveState.MOVE);
    private static final CEnumParameter<Chore> ACTIVE_CHORE = CParameter.create("ActiveChore", Chore.NONE);
    private static final CDataParameter<Optional<UUID>> CHORE_ASSIGNING_PLAYER = CParameter.create("ChoreAssigningPlayer", Optional.empty());
    private static final CDataParameter<Boolean> PANICKING = CParameter.create("IsPanicking", false);
    private static final CDataParameter<Boolean> WEAR_ARMOR = CParameter.create("WearArmor", false);

    private static final int PANIC_ANIMATION_HOLD_TICKS = 20;
    private static final float PANIC_ANIMATION_STEP = 0.25F;
    private static final long GRIEVE_COOLDOWN = 24000 * 7;
    private static final long GRIEVE_RETRY_DELAY = 1200L;
    private final Random random = new Random();
    private final E entity;
    private int panicAnimationHoldTicks;
    private float panicAnimationProgress;
    private float panicAnimationProgressO;

    public VillagerBrain(E entity) {
        this.entity = entity;
    }

    public static <E2 extends Entity> CDataManager.Builder<E2> createTrackedData(CDataManager.Builder<E2> builder) {
        return builder.addAll(
                MEMORIES,
                VILLAGER_FRIENDSHIPS,
                PERSONALITY,
                MOOD,
                MOVE_STATE,
                ACTIVE_CHORE,
                CHORE_ASSIGNING_PLAYER,
                PANICKING,
                WEAR_ARMOR
        );
    }

    public void think() {
        // When you relog, it should continue doing the chores.
        // Chore saves but Activity doesn't, so this checks if the activity is not on there and puts it on there.

        if (entity.getTrackedValue(ACTIVE_CHORE) != Chore.NONE) {
            // find something to do
            //todo here switch between rest and chore
            entity.getBrain().getActiveNonCoreActivity().ifPresent(activity -> {
                if (!activity.equals(ActivitiesMCA.CHORE)) {
                    entity.getBrain().setActiveActivityIfPossible(ActivitiesMCA.CHORE);
                }
            });
        }

        entity.getBrain().getMemoryInternal(net.minecraft.world.entity.ai.memory.MemoryModuleType.HURT_BY)
                .filter(src -> src.is(net.minecraft.tags.DamageTypeTags.IS_FALL))
                .ifPresent(src -> entity.getBrain().eraseMemory(net.minecraft.world.entity.ai.memory.MemoryModuleType.HURT_BY));
        boolean panicking = entity.getBrain().isActive(Activity.PANIC);
        boolean isBrave = (entity instanceof com.ancientkira.mca.entity.VillagerEntityMCA v
                && (v.isGuard() || com.ancientkira.mca.registry.ProfessionsMCA.isRaider(v.getProfession())))
                || entity.getTraits().hasTrait(com.ancientkira.mca.entity.ai.Traits.TOUGH);
        if (panicking && (isBrave
                || (!entity.getBrain().hasMemoryValue(net.minecraft.world.entity.ai.memory.MemoryModuleType.HURT_BY)
                    && !entity.getBrain().hasMemoryValue(net.minecraft.world.entity.ai.memory.MemoryModuleType.HURT_BY_ENTITY)
                    && !entity.getBrain().hasMemoryValue(net.minecraft.world.entity.ai.memory.MemoryModuleType.NEAREST_HOSTILE)))) {
            entity.getBrain().setActiveActivityIfPossible(Activity.IDLE);
            panicking = false;
        }
        if (panicking != entity.getTrackedValue(PANICKING)) {
            entity.setTrackedValue(PANICKING, panicking);
        }

        if (entity.tickCount % 20 == 0) {
            updateMoveState();
        }

        // decrease interaction fatigue
        if (entity.tickCount % Math.max(1, Config.getInstance().interactionFatigueCooldown) == 0) {
            CompoundTag nbt = entity.getTrackedValue(MEMORIES);
            if (nbt != null) {
                for (String uuid : nbt.keySet()) {
                    Memories memories = Memories.fromCNBT(entity, nbt.getCompound(uuid).orElseGet(CompoundTag::new));
                    int fatigue = memories.getInteractionFatigue();
                    if (fatigue > 0) {
                        memories.setInteractionFatigue(fatigue - 1);
                    }
                }
            }
        }

        if (entity.tickCount % 200 == 0 && entity instanceof VillagerEntityMCA villager
                && villager.level() instanceof ServerLevel serverLevel
                && !villager.isSleeping() && !panicking && entity.getRandom().nextInt(3) == 0) {
            interactWithNearbyVillager(villager, serverLevel);
        }
    }

    private void interactWithNearbyVillager(VillagerEntityMCA self, ServerLevel world) {
        List<VillagerEntityMCA> nearby = world.getEntitiesOfClass(
                VillagerEntityMCA.class,
                self.getBoundingBox().inflate(6.0),
                other -> other != self && other.isAlive() && !other.isHostile() && !self.isHostile()
        );
        if (nearby.isEmpty()) return;
        VillagerEntityMCA other = nearby.get(entity.getRandom().nextInt(nearby.size()));
        int delta = friendshipDelta(getPersonality()) + friendshipDelta(other.getVillagerBrain().getPersonality());
        if (delta == 0) delta = 1;
        adjustFriendship(other.getUUID(), delta);
        other.getVillagerBrain().adjustFriendship(self.getUUID(), delta);
        self.getLookControl().setLookAt(other);
    }

    private static int friendshipDelta(Personality p) {
        if (p == Personality.GRUMPY || p == Personality.CRABBY || p == Personality.GREEDY) return -1;
        if (p == Personality.FRIENDLY || p == Personality.UPBEAT || p == Personality.PLAYFUL || p == Personality.EXTROVERTED) return 2;
        return 1;
    }

    public int getFriendship(UUID otherId) {
        CompoundTag nbt = entity.getTrackedValue(VILLAGER_FRIENDSHIPS);
        return nbt != null ? nbt.getIntOr(otherId.toString(), 0) : 0;
    }

    public void adjustFriendship(UUID otherId, int delta) {
        CompoundTag existing = entity.getTrackedValue(VILLAGER_FRIENDSHIPS);
        CompoundTag copy = existing == null ? new CompoundTag() : existing.copy();
        int updated = Mth.clamp(copy.getIntOr(otherId.toString(), 0) + delta, -100, 100);
        copy.putInt(otherId.toString(), updated);
        entity.setTrackedValue(VILLAGER_FRIENDSHIPS, copy);
    }

    public Map<UUID, Integer> getFriendships() {
        CompoundTag nbt = entity.getTrackedValue(VILLAGER_FRIENDSHIPS);
        if (nbt == null || nbt.isEmpty()) return Collections.emptyMap();
        Map<UUID, Integer> map = new LinkedHashMap<>();
        for (String key : nbt.keySet()) {
            try {
                map.put(UUID.fromString(key), nbt.getIntOr(key, 0));
            } catch (IllegalArgumentException ignored) {
            }
        }
        return map;
    }

    public Chore getCurrentJob() {
        return entity.getTrackedValue(ACTIVE_CHORE);
    }

    public Optional<Player> getJobAssigner() {
        return entity.getTrackedValue(CHORE_ASSIGNING_PLAYER).map(id -> entity.level().getPlayerByUUID(id));
    }

    /**
     * Tells the villager to stop doing whatever it's doing.
     */
    public void abandonJob() {
        entity.getBrain().setActiveActivityIfPossible(Activity.IDLE);
        entity.setTrackedValue(ACTIVE_CHORE, Chore.NONE);
        entity.setTrackedValue(CHORE_ASSIGNING_PLAYER, Optional.empty());

        resetsBrain();
    }

    /**
     * Assigns a job for the villager to do.
     */
    public void assignJob(Chore chore, Player player) {
        entity.setTrackedValue(MOVE_STATE, MoveState.MOVE);
        entity.getBrain().setActiveActivityIfPossible(ActivitiesMCA.CHORE);
        entity.setTrackedValue(ACTIVE_CHORE, chore);
        entity.setTrackedValue(CHORE_ASSIGNING_PLAYER, Optional.of(player.getUUID()));
        entity.getBrain().eraseMemory(MemoryModuleTypeMCA.PLAYER_FOLLOWING);
        entity.getBrain().eraseMemory(MemoryModuleTypeMCA.STAYING);

        resetsBrain();
    }

    public void randomize() {
        randomize(entity.getAgeState());
    }

    public void randomize(AgeState ageState) {
        setPersonality(Personality.getRandom(ageState));
        entity.setTrackedValue(MOOD, entity.getRandom().nextInt(MoodGroup.MAX_LEVEL - MoodGroup.NORMAL_MIN_LEVEL + 1) + MoodGroup.NORMAL_MIN_LEVEL);
    }

    public void updateMemories(Memories memories) {
        CompoundTag nbt = entity.getTrackedValue(MEMORIES);

        nbt = nbt == null ? new CompoundTag() : nbt.copy();
        nbt.put(memories.getPlayerUUID().toString(), memories.toCNBT());
        entity.setTrackedValue(MEMORIES, nbt);
    }

    public Map<UUID, Memories> getMemories() {
        CompoundTag nbt = entity.getTrackedValue(MEMORIES);
        Map<UUID, Memories> memories = new HashMap<>();
        for (String uuid : nbt.keySet()) {
            memories.put(UUID.fromString(uuid), Memories.fromCNBT(entity, nbt.getCompound(uuid).orElseGet(CompoundTag::new)));
        }
        return memories;
    }

    public Memories getMemoriesForPlayer(Player player) {
        return getMemoriesForEntity(player.getUUID());
    }

    public Memories getMemoriesForEntity(UUID targetUuid) {
        CompoundTag nbt = entity.getTrackedValue(MEMORIES);
        nbt = nbt == null ? new CompoundTag() : nbt;
        CompoundTag compoundTag = nbt.getCompound(targetUuid.toString()).orElseGet(CompoundTag::new);
        Memories returnMemories = Memories.fromCNBT(entity, compoundTag, targetUuid);
        if (returnMemories == null) {
            returnMemories = new Memories(this, entity.level().getGameTime(), targetUuid);
            nbt.put(targetUuid.toString(), returnMemories.toCNBT());
            entity.setTrackedValue(MEMORIES, nbt);
        }
        returnMemories.normalizeFamilyHearts();
        return returnMemories;
    }

    public boolean isRelatedTo(UUID player) {
        return entity.level() instanceof ServerLevel world
                && com.ancientkira.mca.server.world.data.FamilyTree.get(world).getOrEmpty(entity.getUUID())
                        .filter(entry -> entry.isRelative(player)).isPresent();
    }

    public Personality getPersonality() {
        return Personality.get(getPersonalityId()).orElse(Personality.UNASSIGNED);
    }

    public Identifier getPersonalityId() {
        return entity.getTrackedValue(PERSONALITY);
    }

    public void setPersonality(Personality personality) {
        entity.setTrackedValue(PERSONALITY, personality.getId());
    }

    public Mood getMood() {
        int family=entity.getTrackedValue(com.ancientkira.mca.entity.VillagerLike.FAMILY_MOOD);
        if(family==2)return MoodGroup.INSTANCE.getMood(MoodGroup.MAX_LEVEL);
        return MoodGroup.INSTANCE.getMood(family==1?MoodGroup.NORMAL_MIN_LEVEL:entity.getTrackedValue(MOOD));
    }

    public boolean isPanicking() {
        return !(entity instanceof VillagerEntityMCA person && (com.ancientkira.mca.registry.ProfessionsMCA.isRaider(person.getProfession())
                    || com.ancientkira.mca.server.ClericAid.isHelping(person)
                    || com.ancientkira.mca.server.CaptiveRescue.isHelping(person)))
                && entity.getTrackedValue(PANICKING);
    }

    public void tickPanicAnimation() {
        if (entity instanceof VillagerEntityMCA person && (com.ancientkira.mca.registry.ProfessionsMCA.isRaider(person.getProfession())
                || com.ancientkira.mca.server.ClericAid.isHelping(person)
                    || com.ancientkira.mca.server.CaptiveRescue.isHelping(person))) {
            panicAnimationHoldTicks = 0;
            panicAnimationProgress = panicAnimationProgressO = 0.0F;
            return;
        }
        panicAnimationProgressO = panicAnimationProgress;

        if (isPanicking() || hasPanicStimulus()) {
            panicAnimationHoldTicks = PANIC_ANIMATION_HOLD_TICKS;
        } else if (panicAnimationHoldTicks > 0) {
            panicAnimationHoldTicks--;
        }

        float target = panicAnimationHoldTicks > 0 ? 1.0F : 0.0F;
        float delta = Mth.clamp(target - panicAnimationProgress, -PANIC_ANIMATION_STEP, PANIC_ANIMATION_STEP);
        panicAnimationProgress = Mth.clamp(panicAnimationProgress + delta, 0.0F, 1.0F);
    }

    public float getPanicAnimationProgress(float partialTick) {
        return Mth.clamp(Mth.lerp(partialTick, panicAnimationProgressO, panicAnimationProgress), 0.0F, 1.0F);
    }

    private boolean hasPanicStimulus() {
        return entity.getBrain().hasMemoryValue(MemoryModuleType.HURT_BY)
               || entity.getBrain().hasMemoryValue(MemoryModuleType.HURT_BY_ENTITY)
               || entity.getBrain().hasMemoryValue(MemoryModuleType.NEAREST_HOSTILE);
    }

    public void setMoodValue(int mood) {
        entity.setTrackedValue(MOOD, MoodGroup.clampMood(com.ancientkira.mca.server.FamilyEmotions.lockedMood(entity,mood)));
    }

    public void modifyMoodValue(int mood) {
        setMoodValue((int) Math.clamp((long) this.getMoodValue() + mood, Integer.MIN_VALUE, Integer.MAX_VALUE));
    }

    public int getMoodValue() {
        return com.ancientkira.mca.server.FamilyEmotions.lockedMood(entity,entity.getTrackedValue(MOOD));
    }

    public MoveState getMoveState() {
        return entity.getTrackedValue(MOVE_STATE);
    }

    public void setMoveState(MoveState state, @Nullable Player leader) {
        if (state == MoveState.FOLLOW && leader == null) return;
        if (entity.asEntity() instanceof VillagerEntityMCA person) com.ancientkira.mca.server.VillagerHangouts.cancelOrder(person);
        if (state == MoveState.STAY || state == MoveState.FOLLOW) {
            entity.setTrackedValue(ACTIVE_CHORE, Chore.NONE);
            entity.setTrackedValue(CHORE_ASSIGNING_PLAYER, Optional.empty());
        }
        entity.setTrackedValue(MOVE_STATE, state);
        if (state == MoveState.MOVE) {
            entity.getBrain().eraseMemory(MemoryModuleTypeMCA.PLAYER_FOLLOWING);
            entity.getBrain().eraseMemory(MemoryModuleTypeMCA.STAYING);
        }
        if (state == MoveState.STAY) {
            entity.getBrain().eraseMemory(MemoryModuleTypeMCA.PLAYER_FOLLOWING);
            entity.getBrain().setMemory(MemoryModuleTypeMCA.STAYING, true);
        }
        if (state == MoveState.FOLLOW) {
            entity.getBrain().setMemory(MemoryModuleTypeMCA.PLAYER_FOLLOWING, leader);
            entity.getBrain().eraseMemory(MemoryModuleTypeMCA.STAYING);
        }

        resetsBrain();
        // Old behavior stop callbacks can rewrite move state while the brain is rebuilding.
        entity.setTrackedValue(MOVE_STATE,state);
        if(state==MoveState.FOLLOW) {
            entity.getBrain().setMemory(MemoryModuleTypeMCA.PLAYER_FOLLOWING,leader);
            entity.getBrain().eraseMemory(MemoryModuleTypeMCA.STAYING);
        } else if(state==MoveState.STAY) {
            entity.getBrain().eraseMemory(MemoryModuleTypeMCA.PLAYER_FOLLOWING);
            entity.getBrain().setMemory(MemoryModuleTypeMCA.STAYING,true);
        }
        // Stop callbacks from the previous behavior may restore its route; clear it
        // after rebuilding, before the new order starts navigating.
        if (entity.asEntity() instanceof VillagerEntityMCA villager) {
            villager.getNavigation().stop();
            villager.getBrain().eraseMemory(MemoryModuleType.WALK_TARGET);
            villager.getBrain().eraseMemory(MemoryModuleType.PATH);
            villager.getBrain().eraseMemory(MemoryModuleType.CANT_REACH_WALK_TARGET_SINCE);
            villager.getMoveControl().setWantedPosition(villager.getX(), villager.getY(), villager.getZ(), 0);
            villager.setXxa(0);
            villager.setZza(0);
        }
    }

    private void resetsBrain() {
        if (entity.asEntity() instanceof VillagerEntityMCA villager) {
            villager.refreshBrain((ServerLevel) villager.level());
        }
    }

    public boolean getArmorWear() {
        return entity.getTrackedValue(WEAR_ARMOR);
    }

    public void setArmorWear(boolean s) {
        entity.setTrackedValue(WEAR_ARMOR, s);
    }

    public void setGrieving() {
        entity.getBrain().setMemory(LAST_GRIEVE, -GRIEVE_COOLDOWN);
    }

    public void retryGrievingLater() {
        entity.getBrain().setMemory(LAST_GRIEVE, entity.level().getGameTime() - GRIEVE_COOLDOWN + GRIEVE_RETRY_DELAY);
    }

    public void justGrieved() {
        entity.getBrain().setMemory(LAST_GRIEVE, entity.level().getGameTime());
    }

    public boolean shouldGrieve() {
        if(entity.asEntity() instanceof VillagerEntityMCA person && person.getResidency().getHomeVillage()
                .filter(com.ancientkira.mca.server.world.data.Village::isGraveMourningDisabled).isPresent())return false;
        Optional<Long> memory = entity.getBrain().getMemoryInternal(LAST_GRIEVE);
        if (memory.isPresent()) {
            return entity.level().getGameTime() - memory.get() > GRIEVE_COOLDOWN;
        } else {
            entity.getBrain().setMemory(LAST_GRIEVE, entity.level().getGameTime() - random.nextLong(GRIEVE_COOLDOWN));
            return false;
        }
    }

    /**
     * Read the move state from the active memory.
     */
    public void updateMoveState() {
        if (entity.getBrain().getMemoryInternal(MemoryModuleTypeMCA.PLAYER_FOLLOWING).isPresent()) {
            entity.setTrackedValue(MOVE_STATE, MoveState.FOLLOW);
        } else if (entity.getBrain().getMemoryInternal(MemoryModuleTypeMCA.STAYING).isPresent()) {
            entity.setTrackedValue(MOVE_STATE, MoveState.STAY);
        } else if (getMoveState() == MoveState.FOLLOW || getMoveState() == MoveState.STAY) {
            entity.setTrackedValue(MOVE_STATE, MoveState.MOVE);
        }
    }

    public void rewardHearts(ServerPlayer player, int hearts) {
        Memories memory = entity.getVillagerBrain().getMemoriesForPlayer(player);

        if (hearts == 0) {
            return;
        }

        if (entity instanceof VillagerEntityMCA person) {
            com.ancientkira.mca.server.RaiderSocial.onInteraction(person, player, hearts);
        }
        //spawn particles
        if (hearts > 0) {
            entity.level().broadcastEntityEvent(entity, Status.MCA_VILLAGER_POS_INTERACTION);
        } else {
            entity.level().broadcastEntityEvent(entity, Status.MCA_VILLAGER_NEG_INTERACTION);

            //sensitive people doubles the loss
            if (entity.getVillagerBrain().getPersonality() == Personality.SENSITIVE) {
                hearts = (int) Math.clamp((long) hearts * 2, Integer.MIN_VALUE, Integer.MAX_VALUE);
            }
        }

        memory.modInteractionFatigue(1);
        memory.modHearts(hearts);
        CriterionMCA.HEARTS.trigger(player, memory.getHearts(), hearts, "interaction");
        entity.getVillagerBrain().modifyMoodValue(hearts);
    }
}
