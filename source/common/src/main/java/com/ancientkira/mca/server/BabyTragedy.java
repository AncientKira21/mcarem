package com.ancientkira.mca.server;

import com.ancientkira.mca.entity.Status;
import com.ancientkira.mca.entity.VillagerEntityMCA;
import com.ancientkira.mca.item.BabyItem;
import com.ancientkira.mca.item.components.BabyParentsComponent;
import com.ancientkira.mca.registry.DataComponentsMCA;
import com.ancientkira.mca.server.world.data.PlayerSaveData;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomData;

import java.util.Optional;
import java.util.UUID;

/**
 * Handles spouse/parent fury when a baby is harmed, cooked, or destroyed,
 * and alerts a player's spouse when they attempt polygamy.
 */
public final class BabyTragedy {
    private static final String COOKED_BABY_KEY = "MCACookedBaby";
    private static final String COOKED_MOTHER_KEY = "MCABabyMother";
    private static final String COOKED_FATHER_KEY = "MCABabyFather";

    private BabyTragedy() {}

    public static void tagCookedBabySteak(ItemStack result, ItemStack babyInput) {
        if (result.isEmpty() || !(babyInput.getItem() instanceof BabyItem)) return;
        BabyParentsComponent parents = babyInput.get(DataComponentsMCA.BABY_PARENTS);
        CustomData.update(DataComponents.CUSTOM_DATA, result, tag -> {
            tag.putBoolean(COOKED_BABY_KEY, true);
            if (parents != null) {
                tag.putString(COOKED_MOTHER_KEY, parents.mother().toString());
                tag.putString(COOKED_FATHER_KEY, parents.father().toString());
            }
        });
    }

    public static boolean isCookedBabySteak(ItemStack stack) {
        if (stack.isEmpty()) return false;
        CustomData data = stack.get(DataComponents.CUSTOM_DATA);
        return data != null && data.copyTag().getBooleanOr(COOKED_BABY_KEY, false);
    }

    public static void onCookedBabyGifted(VillagerEntityMCA villager, ServerPlayer player, ItemStack stack) {
        CustomData data = stack.get(DataComponents.CUSTOM_DATA);
        CompoundTag tag = data != null ? data.copyTag() : new CompoundTag();
        UUID motherId = parseUuid(tag.getStringOr(COOKED_MOTHER_KEY, ""));
        UUID fatherId = parseUuid(tag.getStringOr(COOKED_FATHER_KEY, ""));

        boolean isParentOrSpouse = villager.getUUID().equals(motherId)
                || villager.getUUID().equals(fatherId)
                || villager.getRelationships().isMarriedTo(player.getUUID());
        boolean isRelative = !isParentOrSpouse && (
                (motherId != null && villager.getRelationships().getFamilyEntry().isFamilyMember(motherId))
                || (fatherId != null && villager.getRelationships().getFamilyEntry().isFamilyMember(fatherId))
                || com.ancientkira.mca.entity.ai.Relationship.IS_RELATIVE.test(villager, player));

        if (isParentOrSpouse) {
            infuriateSpouse(villager, player, -150, -100, "villager.cooked_baby_gift.spouse");
        } else if (isRelative) {
            infuriateSpouse(villager, player, -100, -80, "villager.cooked_baby_gift.relative");
        } else {
            infuriateSpouse(villager, player, -50, -50, "villager.cooked_baby_gift.stranger");
        }
    }

    public static void onCookedBabyEaten(ServerPlayer player) {
        if (!(player.level() instanceof ServerLevel level)) return;
        ItemStack used = player.getUseItem();
        CustomData data = used.get(DataComponents.CUSTOM_DATA);
        CompoundTag tag = data != null ? data.copyTag() : new CompoundTag();
        UUID motherId = parseUuid(tag.getStringOr(COOKED_MOTHER_KEY, ""));
        UUID fatherId = parseUuid(tag.getStringOr(COOKED_FATHER_KEY, ""));

        VillagerEntityMCA firstWitness = null;
        for (VillagerEntityMCA witness : level.getEntitiesOfClass(VillagerEntityMCA.class, player.getBoundingBox().inflate(24.0D),
                v -> v.isAlive() && !v.isHostile())) {
            boolean isSpouseOrParent = witness.getUUID().equals(motherId)
                    || witness.getUUID().equals(fatherId)
                    || witness.getRelationships().isMarriedTo(player.getUUID());
            if (!isSpouseOrParent && !witness.hasLineOfSight(player)) continue;

            if (firstWitness == null) firstWitness = witness;
            boolean isRelative = !isSpouseOrParent && (
                    (motherId != null && witness.getRelationships().getFamilyEntry().isFamilyMember(motherId))
                    || (fatherId != null && witness.getRelationships().getFamilyEntry().isFamilyMember(fatherId))
                    || com.ancientkira.mca.entity.ai.Relationship.IS_RELATIVE.test(witness, player));
            if (isSpouseOrParent || isRelative) {
                infuriateSpouse(witness, player, -150, -100, "villager.cooked_baby_eaten.spouse");
            } else {
                infuriateSpouse(witness, player, -80, -80, "villager.cooked_baby_eaten.witness");
            }
        }
        if (firstWitness != null) {
            VillagerEntityMCA.notifyNearbyGuards(level, firstWitness, player, 5);
        }
    }

    private static UUID parseUuid(String raw) {
        if (raw == null || raw.isEmpty()) return null;
        try {
            return UUID.fromString(raw);
        } catch (IllegalArgumentException ignored) {
            return null;
        }
    }

    public static void onBabySmelted(ServerPlayer player) {
        if (!(player.level() instanceof ServerLevel level)) return;
        VillagerEntityMCA spouse = findPlayerSpouse(player);
        if (spouse != null && spouse.isAlive()) {
            infuriateSpouse(spouse, player, -150, -100, "villager.baby_harmed.cooked");
            VillagerEntityMCA.notifyNearbyGuards(level, spouse, player, 5);
        }
    }

    public static void onBabyItemDestroyed(ItemEntity itemEntity) {
        if (!(itemEntity.level() instanceof ServerLevel level)) return;
        ItemStack stack = itemEntity.getItem();
        if (!(stack.getItem() instanceof BabyItem) || BabyItem.hasBeenInvalidated(stack)) return;

        BabyParentsComponent parents = stack.get(DataComponentsMCA.BABY_PARENTS);
        if (parents == null) return;

        ServerPlayer targetPlayer = findPlayerParent(level.getServer(), parents)
                .orElseGet(() -> level.getNearestPlayer(itemEntity, 24.0D) instanceof ServerPlayer sp ? sp : null);

        for (UUID parentId : new UUID[]{parents.mother(), parents.father()}) {
            Entity entity = findEntity(level.getServer(), parentId);
            if (entity instanceof VillagerEntityMCA villagerParent && villagerParent.isAlive()) {
                infuriateSpouse(villagerParent, targetPlayer, -120, -100, "villager.baby_harmed.lost");
            }
        }
    }

    public static void onPolygamyAttempt(ServerPlayer player, VillagerEntityMCA witness) {
        VillagerEntityMCA spouse = findPlayerSpouse(player);
        if (spouse != null && spouse.isAlive() && !spouse.getUUID().equals(witness.getUUID())) {
            infuriateSpouse(spouse, player, -30, -30, "villager.polygamy.warning");
        }
    }

    private static void infuriateSpouse(VillagerEntityMCA spouse, ServerPlayer player, int heartDelta, int moodDelta, String messageKey) {
        spouse.getVillagerBrain().modifyMoodValue(moodDelta);
        spouse.level().broadcastEntityEvent(spouse, Status.MCA_VILLAGER_NEG_INTERACTION);
        if (spouse.level() instanceof ServerLevel sl) {
            sl.sendParticles(ParticleTypes.ANGRY_VILLAGER,
                    spouse.getX(), spouse.getY() + spouse.getBbHeight() * 0.9, spouse.getZ(),
                    8, 0.35, 0.35, 0.35, 0.02);
            sl.playSound(null, spouse.blockPosition(), SoundEvents.VILLAGER_NO, SoundSource.NEUTRAL, 1.0F, 0.85F);
        }
        if (player != null) {
            spouse.getVillagerBrain().getMemoriesForPlayer(player).modHearts(heartDelta);
            spouse.sendChatMessage(player, messageKey);
        } else {
            spouse.sendChatToAllAround(messageKey);
        }
    }

    private static VillagerEntityMCA findPlayerSpouse(ServerPlayer player) {
        PlayerSaveData data = PlayerSaveData.get(player);
        if (!data.isMarried()) return null;
        Optional<Entity> direct = data.getPartner();
        if (direct.isPresent() && direct.get() instanceof VillagerEntityMCA v) {
            return v;
        }
        return data.getPartnerUUID()
                .map(id -> findEntity(player.level().getServer(), id))
                .filter(VillagerEntityMCA.class::isInstance)
                .map(VillagerEntityMCA.class::cast)
                .orElse(null);
    }

    private static Optional<ServerPlayer> findPlayerParent(MinecraftServer server, BabyParentsComponent parents) {
        if (server == null) return Optional.empty();
        ServerPlayer mother = server.getPlayerList().getPlayer(parents.mother());
        if (mother != null) return Optional.of(mother);
        return Optional.ofNullable(server.getPlayerList().getPlayer(parents.father()));
    }

    private static Entity findEntity(MinecraftServer server, UUID uuid) {
        if (server == null || uuid == null) return null;
        for (ServerLevel lvl : server.getAllLevels()) {
            Entity e = lvl.getEntity(uuid);
            if (e != null) return e;
        }
        return null;
    }
}
