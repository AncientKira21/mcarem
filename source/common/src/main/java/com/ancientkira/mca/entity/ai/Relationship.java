package com.ancientkira.mca.entity.ai;

import com.ancientkira.mca.Config;
import com.ancientkira.mca.block.TombstoneBlock;
import com.ancientkira.mca.entity.Status;
import com.ancientkira.mca.entity.VillagerEntityMCA;
import com.ancientkira.mca.entity.VillagerLike;
import com.ancientkira.mca.entity.ai.relationship.CompassionateEntity;
import com.ancientkira.mca.entity.ai.relationship.EntityRelationship;
import com.ancientkira.mca.entity.ai.relationship.Gender;
import com.ancientkira.mca.entity.ai.relationship.RelationshipType;
import com.ancientkira.mca.entity.interaction.gifts.GiftSaturation;
import com.ancientkira.mca.registry.BlocksMCA;
import com.ancientkira.mca.registry.TagsMCA;
import com.ancientkira.mca.server.world.data.FamilyTree;
import com.ancientkira.mca.server.world.data.FamilyTreeNode;
import com.ancientkira.mca.server.world.data.GraveyardManager;
import com.ancientkira.mca.util.WorldUtils;
import com.ancientkira.mca.util.network.datasync.CDataManager;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.damagesource.DamageTypes;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.behavior.BlockPosTracker;
import net.minecraft.world.entity.ai.memory.MemoryModuleType;
import net.minecraft.world.entity.ai.memory.WalkTarget;
import net.minecraft.world.entity.player.Player;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Optional;
import java.util.UUID;
import java.util.function.BiPredicate;

/**
 * I know you, you know me, we're all a big happy family.
 */
public class Relationship<T extends Mob & VillagerLike<T>> implements EntityRelationship {
    public static final Predicate IS_MARRIED = (villager, player) -> villager.getRelationships().isMarriedTo(player);
    public static final Predicate IS_ENGAGED = (villager, player) -> villager.getRelationships().isEngagedWith(player);
    public static final Predicate IS_PROMISED = (villager, player) -> villager.getRelationships().isPromisedTo(player);
    public static final Predicate IS_RELATIVE = (villager, player) -> villager.getRelationships().getFamilyEntry().isRelative(player);
    public static final Predicate IS_ROMANTIC_PARTNER = IS_MARRIED.or(IS_ENGAGED).or(IS_PROMISED);
    public static final Predicate IS_FAMILY = (villager, player) -> villager.getRelationships().getFamilyEntry().isFamilyMember(player);
    public static final Predicate IS_PARENT = (villager, player) -> villager.getRelationships().getFamilyEntry().isParent(player);
    public static final Predicate IS_KID = (villager, player) -> FamilyTree.get(villager.getRelationships().getWorld()).getOrEmpty(player).filter(n -> n.isParent(villager.getRelationships().getUUID())).isPresent();
    public static final Predicate IS_ORPHAN = (villager, player) -> villager.getRelationships().getFamilyEntry().getParents().allMatch(FamilyTreeNode::isDeceased);
    protected final T entity;
    private final GiftSaturation giftSaturation = new GiftSaturation();
    @Nullable public CompoundTag conception;

    public Relationship(T entity) {
        this.entity = entity;
    }

    public static <E extends Entity> CDataManager.Builder<E> createTrackedData(CDataManager.Builder<E> builder) {
        return builder.addAll();
    }

    @Override
    public Gender getGender() {
        return entity.getGenetics().getGender();
    }

    @Override
    public ServerLevel getWorld() {
        return (ServerLevel) entity.level();
    }

    @Override
    public UUID getUUID() {
        return entity.getUUID();
    }

    @NotNull
    @Override
    public FamilyTreeNode getFamilyEntry() {
        FamilyTreeNode entry = getFamilyTree().getOrCreate(entity);
        if (entity.isAlive() && !entry.hasAppearanceData()) {
            entry.setAppearanceData(entity);
        }
        return entry;
    }

    @Nullable
    private static net.minecraft.world.level.chunk.LevelChunk loadedBurialChunk(ServerLevel world, BlockPos pos) {
        return world.getChunkSource().getChunkNow(net.minecraft.core.SectionPos.blockToSectionCoord(pos.getX()),
                net.minecraft.core.SectionPos.blockToSectionCoord(pos.getZ()));
    }

    private static boolean burialUpdatesStayLoaded(ServerLevel world, BlockPos pos, BlockState tombstone) {
        // A tombstone notifies the neighbors of itself and the block it faces. A comparator update
        // can also read one block past an adjacent conductor. Keep native notifications intact.
        int x = net.minecraft.core.SectionPos.sectionRelative(pos.getX()), z = net.minecraft.core.SectionPos.sectionRelative(pos.getZ());
        if (x >= 2 && x <= 13 && z >= 2 && z <= 13) return true;
        BlockPos front = pos.relative(tombstone.getValue(net.minecraft.world.level.block.state.properties.BlockStateProperties.HORIZONTAL_FACING));
        for (net.minecraft.core.Direction side : net.minecraft.core.Direction.Plane.HORIZONTAL) {
            BlockPos neighbor = pos.relative(side);
            var adjacent = loadedBurialChunk(world, neighbor);
            if (adjacent == null || loadedBurialChunk(world, front.relative(side)) == null) return false;
            if (loadedBurialChunk(world, neighbor.relative(side)) == null
                    && adjacent.getBlockState(neighbor).isRedstoneConductor(world, neighbor)) return false;
        }
        return true;
    }

    @Nullable
    private static TombstoneBlock.Data emptyBurialSite(ServerLevel world, BlockPos pos, @Nullable net.minecraft.world.level.chunk.LevelChunk chunk) {
        if (chunk == null) return null;
        BlockState state = chunk.getBlockState(pos);
        if (!(state.getBlock() instanceof TombstoneBlock) || !state.is(TagsMCA.Blocks.TOMBSTONES)) return null;
        // Even LevelChunk.getBlockEntity(CHECK) may unpack saved data. Selection only inspects live graves.
        if (!(chunk.getBlockEntities().get(pos) instanceof TombstoneBlock.Data grave) || grave.isRemoved() || grave.hasEntity()) return null;
        return burialUpdatesStayLoaded(world, pos, state) ? grave : null;
    }

    private static boolean tryPlaceTombstone(ServerLevel world, BlockPos pos, BlockState state) {
        var chunk = loadedBurialChunk(world, pos);
        if (chunk == null || !chunk.getBlockState(pos).isAir() || !burialUpdatesStayLoaded(world, pos, state)
                || !state.canSurvive(world, pos)
                || !com.ancientkira.mca.server.Corpses.canBuryAt(world, pos)
                || !world.getEntitiesOfClass(net.minecraft.world.entity.decoration.HangingEntity.class,
                        new net.minecraft.world.phys.AABB(pos).inflate(0.1)).isEmpty()) {
            return false;
        }
        if (world.setBlockAndUpdate(pos, state)) {
            TombstoneBlock.Data.of(world.getBlockEntity(pos)).ifPresent(TombstoneBlock.Data::markAutomaticallyPlaced);
            return true;
        }
        return false;
    }

    private Optional<BlockPos> placeTombstone(ServerLevel world, BlockPos entityPos) {
        BlockState tombstoneState = getConfiguredTombstoneState();
        int range = 3;
        for (int y = -range; y <= range; y++) {
            // prefer center
            BlockPos pos = entityPos.offset(0, y, 0);
            if (tryPlaceTombstone(world, pos, tombstoneState)) return Optional.of(pos);

            for (int x = -range; x <= range; x++) {
                for (int z = -range; z <= range; z++) {
                    if (x != 0 || z != 0) {
                        pos = entityPos.offset(x, y, z);
                        if (tryPlaceTombstone(world, pos, tombstoneState)) return Optional.of(pos);
                    }
                }
            }
        }
        return Optional.empty();
    }

    private BlockState getConfiguredTombstoneState() {
        Block block = BlocksMCA.BLOCKS.get(Config.getInstance().defaultHeadstoneType);
        if (block instanceof TombstoneBlock) {
            return block.defaultBlockState();
        }
        return BlocksMCA.CROSS_HEADSTONE.defaultBlockState();
    }

    public void readConception(CompoundTag data) {
        conception = entity.getTrackedValue(Pregnancy.HAS_BABY) && data.contains(Pregnancy.CONCEPTION_NBT_KEY)
                ? data.getCompound(Pregnancy.CONCEPTION_NBT_KEY).orElseGet(CompoundTag::new).copy() : null;
    }

    public void writeConception(CompoundTag data) {
        if (conception != null) data.put(Pregnancy.CONCEPTION_NBT_KEY, conception.copy());
    }

    void updatePendingBirth(boolean pending) {
        if (conception != null && entity.level() instanceof ServerLevel level) {
            Pregnancy.readOtherParent(conception).flatMap(FamilyTree.get(level)::getOrEmpty)
                    .ifPresent(parent -> parent.setPendingBirth(entity.getUUID(), pending));
        }
    }

    @Override
    public void onResurrection() {
        EntityRelationship.super.onResurrection();
        updatePendingBirth(true);
    }

    public void onDeath(DamageSource cause) {
        MinecraftServer server = entity.level().getServer();
        if (server != null) {
            com.ancientkira.mca.server.Corpses.beginDeath((net.minecraft.world.entity.Entity) entity);
            FamilyTreeNode familyEntry = getFamilyEntry();
            familyEntry.setAppearanceData(entity);
            familyEntry.setRevivalData(entity);
            familyEntry.setDeceased(true);
            server.schedule(server.wrapRunnable(() -> finalizeDeath(cause)));
        }
    }

    private void finalizeDeath(DamageSource cause) {
        // A quick revival can happen before this deferred burial task runs.
        if (entity.isAlive() || !getFamilyEntry().isDeceased()) return;
        // The grave keeps the conception data. Only a living parent needs the pruning hold.
        updatePendingBirth(false);
        boolean beRemembered = getFamilyEntry().willBeRemembered();
        boolean raider = entity instanceof VillagerEntityMCA person
                && com.ancientkira.mca.registry.ProfessionsMCA.isRaider(person.getProfession());
        boolean beLoved = entity.getVillagerBrain().getMemories().values().stream().anyMatch(m -> m.getHearts() > Config.getInstance().heartsRequiredToAutoSpawnGravestone);

        if (beRemembered || beLoved || !entity.isHostile() || raider) {
            FamilyTreeNode familyEntry = getFamilyEntry();
            familyEntry.setDeceased(true);

            ServerLevel world = (ServerLevel) entity.level();

            // look for a gravestone
            Optional<BlockPos> nearest = GraveyardManager.get(world).findNearest(entity.blockPosition(),
                    GraveyardManager.TombstoneState.EMPTY, 10, pos -> emptyBurialSite(world, pos, loadedBurialChunk(world, pos)) != null);

            // if no one was found, try to place one
            if ((beRemembered || beLoved) && nearest.isEmpty()) {
                nearest = placeTombstone(world, entity.blockPosition());
            }

            // fill it and yeet the villager into depression
            nearest.ifPresentOrElse(pos -> {
                var tombstone = emptyBurialSite(world, pos, loadedBurialChunk(world, pos));
                if (tombstone != null) {
                    onTragedy(cause, pos);
                    tombstone.setEntity(entity);
                } else {
                    onTragedy(cause, null);
                }
            }, () -> {
                onTragedy(cause, null);
            });
        } else {
            onTragedy(cause, null);
        }

        // Retain death snapshots and family links even without surviving relatives:
        // the reviver must be able to find every newly deceased MCA person.
    }

    public void onTragedy(DamageSource cause, @Nullable BlockPos burialSite) {
        // The death of a villager negatively modifies the mood of nearby strangers
        if (!entity.isHostile()) {
            WorldUtils
                    .getCloseEntities(entity.level(), entity, 32, VillagerEntityMCA.class)
                    .forEach(villager -> villager.getRelationships().onTragedy(cause, burialSite, RelationshipType.STRANGER, entity));
        }

        onTragedy(cause, burialSite, RelationshipType.SELF, entity);
    }

    @Override
    public void onTragedy(DamageSource cause, @Nullable BlockPos burialSite, RelationshipType type, Entity with) {
        if (!entity.getUUID().equals(with.getUUID()) && !getFamilyEntry().isFamilyMember(with.getUUID())) return;
        if(entity instanceof VillagerEntityMCA observer && !com.ancientkira.mca.server.MourningAwareness.canSee(observer)
                && !observer.getUUID().equals(with.getUUID())) {
            com.ancientkira.mca.server.MourningAwareness.miss(observer,with.getUUID());
            EntityRelationship.super.onTragedy(cause,burialSite,type,with);
            return;
        }

        if (!cause.is(DamageTypes.FELL_OUT_OF_WORLD)) {
            int moodAffect = 5 * type.getProximityAmplifier();
            entity.level().broadcastEntityEvent(entity, Status.MCA_VILLAGER_TRAGEDY);
            entity.getVillagerBrain().modifyMoodValue(-moodAffect);

            if (entity instanceof VillagerEntityMCA observer && !observer.getUUID().equals(with.getUUID())
                    && observer.distanceToSqr(with) <= 32 * 32) {
                if (type == RelationshipType.SPOUSE) {
                    observer.sendChatToAllAround("villager.witness_death.spouse");
                } else if (getFamilyEntry().isFamilyMember(with.getUUID())) {
                    observer.sendChatToAllAround("villager.witness_death.family");
                }
            }

            // seen murder
            if (cause.getEntity() instanceof Player player) {
                entity.getVillagerBrain().getMemoriesForPlayer(player).modHearts(-20);
            }
        }

        boolean mourningDisabled = entity instanceof VillagerEntityMCA person && person.getResidency().getHomeVillage()
                .filter(com.ancientkira.mca.server.world.data.Village::isGraveMourningDisabled).isPresent();
        if (!mourningDisabled && burialSite != null && (type != RelationshipType.STRANGER || entity.distanceToSqr(with) <= 32*32)
                && (!(entity instanceof VillagerEntityMCA person)
                        || com.ancientkira.mca.entity.ai.brain.tasks.EnterGraveyardTask.hasRoomAtGrave(person, burialSite))) {
            entity.getVillagerBrain().setGrieving();
            entity.getBrain().setMemory(MemoryModuleTypeMCA.MOURNING_PERSON, with.getUUID());
            entity.getBrain().setMemory(MemoryModuleTypeMCA.MOURNING_SITE, burialSite);
            entity.getBrain().eraseMemory(MemoryModuleTypeMCA.MOURNING_POSITION);
            entity.getBrain().eraseMemory(MemoryModuleType.PATH);
            entity.getBrain().eraseMemory(MemoryModuleType.WALK_TARGET);
            entity.getBrain().setMemory(MemoryModuleType.LOOK_TARGET, new BlockPosTracker(burialSite));
            entity.getBrain().setActiveActivityIfPossible(ActivitiesMCA.GRIEVE);
        }

        EntityRelationship.super.onTragedy(cause, burialSite, type, with);
    }

    @Override
    public void marry(Entity spouse) {
        if(getFamilyEntry().mourningSpouse() || getFamilyTree().getOrEmpty(spouse.getUUID()).map(FamilyTreeNode::mourningSpouse).orElse(false))return;
        boolean alreadyMarried = getFamilyEntry().partner().equals(spouse.getUUID()) && getRelationshipState().isMarried();
        boolean recordedByPartner = spouse instanceof VillagerEntityMCA
                && getFamilyTree().getOrEmpty(spouse.getUUID())
                .map(entry -> entry.partner().equals(entity.getUUID()) && entry.getRelationshipState().isMarried()).orElse(false);
        if (!alreadyMarried && entity instanceof VillagerEntityMCA person) {
            com.ancientkira.mca.server.RaiderSocial.onMarriage(person, spouse, !recordedByPartner);
        }
        EntityRelationship.super.marry(spouse);
        if (entity instanceof VillagerEntityMCA person && spouse instanceof VillagerEntityMCA spousePerson) {
            Residency.syncSpouseResidences(person, spousePerson);
        }
        if (!alreadyMarried && !recordedByPartner && entity instanceof VillagerEntityMCA person) {
            person.getResidency().getRegistryVillage().flatMap(com.ancientkira.mca.server.world.data.Village::getCivilRegistry)
                    .ifPresent(registry -> registry.addText(net.minecraft.network.chat.Component.translatable(
                            "events.marry", entity.getName(), spouse.getName())));
        }
    }

    public GiftSaturation getGiftSaturation() {
        return giftSaturation;
    }

    public void readFromNbt(CompoundTag nbt) {
        if (entity instanceof VillagerEntityMCA person && com.ancientkira.mca.registry.ProfessionsMCA.isRaider(person.getProfession())) {
            nbt.getCompound("PrivateRaiderFamily").ifPresent(data -> getFamilyTree().restoreRaiderFamily(entity.getUUID(), data));
        }
        giftSaturation.readFromNbt(nbt.getList("GiftSaturationQueue").orElseGet(net.minecraft.nbt.ListTag::new));
    }

    public void writeToNbt(CompoundTag nbt) {
        nbt.put("GiftSaturationQueue", giftSaturation.toNbt());
    }

    public interface Predicate extends BiPredicate<CompassionateEntity<?>, Entity> {

        boolean test(CompassionateEntity<?> villager, UUID partner);

        @Override
        default boolean test(CompassionateEntity<?> villager, Entity partner) {
            return partner != null && test(villager, partner.getUUID());
        }

        default Predicate or(Predicate b) {
            return (villager, partner) -> test(villager, partner) || b.test(villager, partner);
        }

        @Override
        default Predicate negate() {
            return (villager, partner) -> !test(villager, partner);
        }

        default BiPredicate<VillagerLike<?>, ServerPlayer> asConstraint() {
            return (villager, player) -> villager instanceof CompassionateEntity<?> && (test((CompassionateEntity<?>) villager, player));
        }
    }
}
