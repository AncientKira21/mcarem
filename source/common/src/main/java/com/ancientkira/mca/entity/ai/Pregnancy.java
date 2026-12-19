package com.ancientkira.mca.entity.ai;

import com.ancientkira.mca.Config;
import com.ancientkira.mca.entity.VillagerEntityMCA;
import com.ancientkira.mca.entity.ai.relationship.AgeState;
import com.ancientkira.mca.entity.ai.relationship.Gender;
import com.ancientkira.mca.item.BabyItem;
import com.ancientkira.mca.registry.CriterionMCA;
import com.ancientkira.mca.server.world.data.Village;
import com.ancientkira.mca.util.WorldUtils;
import com.ancientkira.mca.util.network.datasync.CDataManager;
import com.ancientkira.mca.util.network.datasync.CDataParameter;
import com.ancientkira.mca.util.network.datasync.CParameter;
import net.minecraft.core.UUIDUtil;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;

import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/**
 * The progenator. Preg-genator? Preg-genator.
 */
public class Pregnancy {
    static final CDataParameter<Boolean> HAS_BABY = CParameter.create("HasBaby", false);
    private static final CDataParameter<Boolean> IS_BABY_MALE = CParameter.create("IsBabyMale", false);
    private static final CDataParameter<Integer> BABY_AGE = CParameter.create("BabyAge", 0);
    public static final String CONCEPTION_NBT_KEY = "PregnancyConception";
    private final VillagerEntityMCA mother;

    static Optional<UUID> readOtherParent(CompoundTag conception) {
        return conception.getIntArray("OtherParent")
                .filter(array -> array.length == 4)
                .map(UUIDUtil::uuidFromIntArray);
    }

    Pregnancy(VillagerEntityMCA entity) {
        this.mother = entity;
    }

    public static <E extends Entity> CDataManager.Builder<E> createTrackedData(CDataManager.Builder<E> builder) {
        return builder.addAll(HAS_BABY, IS_BABY_MALE, BABY_AGE);
    }

    public boolean isPregnant() {
        return mother.getTrackedValue(HAS_BABY);
    }

    public void setPregnant(boolean pregnant) {
        var relations = mother.getRelationships();
        relations.updatePendingBirth(pregnant);
        if (!pregnant) relations.conception = null;
        mother.setTrackedValue(HAS_BABY, pregnant);
    }

    public int getBabyAge() {
        return mother.getTrackedValue(BABY_AGE);
    }

    public void setBabyAge(int age) {
        mother.setTrackedValue(BABY_AGE, age);
    }

    public Gender getGender() {
        return mother.getTrackedValue(IS_BABY_MALE) ? Gender.MALE : Gender.FEMALE;
    }

    public void tick() {
        if (!isPregnant()) {
            return;
        }

        setBabyAge(getBabyAge() + 60);

        if (getBabyAge() < Config.getInstance().babyItemGrowUpTime || !(mother.level() instanceof ServerLevel level)) {
            return;
        }

        var tree = com.ancientkira.mca.server.world.data.FamilyTree.get(level);
        if (tree.hasUnreadableSavedData()) return;
        CompoundTag conception = mother.getRelationships().conception;
        UUID otherParent;
        VillagerEntityMCA child;
        if (conception != null) {
            otherParent = readOtherParent(conception).orElse(null);
            if (!com.ancientkira.mca.server.world.data.FamilyTreeNode.isValid(otherParent) || otherParent.equals(mother.getUUID())) return;
            child = newChild(getGender());
            child.getGenetics().loadInheritance(conception);
            child.getTraits().loadInheritance(conception);
        } else {
            VillagerEntityMCA legacyFather = getFather()
                    .filter(partner -> partner.getRelationships().getPartnerUUID().filter(mother.getUUID()::equals).isPresent())
                    .orElse(null);
            if (legacyFather == null) return;
            otherParent = legacyFather.getRelationships().getFamilyEntry().id();
            child = prepareChild(getGender(), legacyFather);
        }

        child.setPos(mother.getX(), mother.getY(), mother.getZ());
        if (!WorldUtils.trySpawnEntity(level, child, EntitySpawnReason.BREEDING)) {
            tree.removeUnspawnedChild(child.getUUID());
            return;
        }

        setBabyAge(0);
        child.getRelationships().getFamilyEntry().clearParentsAndDiscardPlaceholders();
        recordBirth(child, otherParent);
        setPregnant(false);
    }

    public boolean tryStartGestation() {
        // You can't get double-pregnant
        if (isPregnant() || mother.getTraits().hasTrait(Traits.INFERTILE)) {
            return false;
        }

        return getFather().map(father -> {
            if (father.getTraits().hasTrait(Traits.INFERTILE)) {
                return false;
            }

            // In case we're the father, impregnate the other
            if (mother.getGenetics().getGender() == Gender.MALE && father.getGenetics().getGender() != Gender.MALE) {
                return father.getRelationships().getPregnancy().tryStartGestation();
            }

            mother.setTrackedValue(IS_BABY_MALE, mother.level().getRandom().nextBoolean());
            VillagerEntityMCA expected = prepareChild(getGender(), father);
            var inherited = new CompoundTag();
            inherited.store("OtherParent", UUIDUtil.CODEC, father.getUUID());
            expected.getGenetics().saveInheritance(inherited);
            expected.getTraits().saveInheritance(inherited);
            mother.getRelationships().conception = inherited;
            setPregnant(true);
            return true;
        }).orElse(false);
    }

    static int getNaturalChildStartingAge() {
        return AgeState.BABY.toAge();
    }

    public VillagerEntityMCA createChild(Gender gender, VillagerEntityMCA partner) {
        VillagerEntityMCA child = prepareChild(gender, partner);
        recordBirth(child, partner.getRelationships().getFamilyEntry().id());
        return child;
    }

    private VillagerEntityMCA prepareChild(Gender gender, VillagerEntityMCA partner) {
        VillagerEntityMCA child = newChild(gender);
        child.getGenetics().combine(partner.getGenetics(), mother.getGenetics());
        child.getTraits().inherit(partner.getTraits());
        child.getTraits().inherit(mother.getTraits());
        return child;
    }

    private VillagerEntityMCA newChild(Gender gender) {
        VillagerEntityMCA child = Objects.requireNonNull(gender.getVillagerType().create(mother.level(), EntitySpawnReason.BREEDING));
        child.setAge(getNaturalChildStartingAge());
        child.setVillagerData(child.getVillagerData().withProfession(child.registryAccess(),
                net.minecraft.world.entity.npc.villager.VillagerProfession.NONE));
        return child;
    }

    private void recordBirth(VillagerEntityMCA child, UUID otherParent) {
        var partner = mother.getRelationships().getFamilyTree().getOrEmpty(otherParent);
        var entry = child.getRelationships().getFamilyEntry();
        entry.replaceParents(mother.getRelationships().getFamilyEntry(), partner);
        if (partner.isEmpty()) entry.restoreMissingParent(otherParent);
        com.ancientkira.mca.entity.FamilyNames.inheritSurname(child);

        // advancement
        child.getRelationships().getFamily(2, 0)
                .filter(ServerPlayer.class::isInstance)
                .map(ServerPlayer.class::cast)
                .forEach(CriterionMCA.FAMILY::trigger);

        // civil entry
        mother.getResidency().getRegistryVillage().flatMap(Village::getCivilRegistry).ifPresent(r ->
                r.addText(Component.translatable("events.baby", mother.getName(), partner.map(com.ancientkira.mca.server.world.data.FamilyTreeNode::getName)
                        .map(Component::literal).orElseGet(() -> Component.translatable("gui.interact.label.parentUnknown")))));
    }

    public VillagerEntityMCA createChild(Gender gender) {
        return createChild(gender, mother);
    }

    private Optional<VillagerEntityMCA> getFather() {
        return mother.getRelationships().getPartner()
                .filter(VillagerEntityMCA.class::isInstance)
                .map(VillagerEntityMCA.class::cast);
    }

    public void procreate(Entity spouse) {
        RandomSource random = mother.getRandom();

        //make sure this villager is registered in the family tree
        int count = 1;
        while (random.nextFloat() < Config.getInstance().twinBabyChance && count < 8) {
            count++;
        }

        // advancement
        if (spouse instanceof ServerPlayer player) {
            CriterionMCA.BABY.trigger(player, count);
        }

        long seed = random.nextLong();
        for (int i = 0; i < count; i++) {
            if (spouse instanceof VillagerEntityMCA father && !(spouse instanceof Player)) {
                Gender gender = random.nextBoolean() ? Gender.MALE : Gender.FEMALE;
                VillagerEntityMCA child = createChild(gender, father);
                child.setPos(mother.getX(), mother.getY(), mother.getZ());
                WorldUtils.spawnEntity(mother.level(), child, EntitySpawnReason.BREEDING);
            } else {
                boolean flip = mother.getGenetics().getGender() == Gender.MALE;
                ItemStack stack = BabyItem.createItem(flip ? spouse : mother, flip ? mother : spouse, seed);
                if (!(spouse instanceof Player player && player.addItem(stack))) {
                    mother.getInventory().addItem(stack);
                }
            }
        }
    }
}
