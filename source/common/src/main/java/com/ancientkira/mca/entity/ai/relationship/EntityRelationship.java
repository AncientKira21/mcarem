package com.ancientkira.mca.entity.ai.relationship;

import com.ancientkira.mca.registry.CriterionMCA;
import com.ancientkira.mca.server.world.data.FamilyTree;
import com.ancientkira.mca.server.world.data.FamilyTreeNode;
import com.ancientkira.mca.server.world.data.PlayerSaveData;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Util;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Stream;

public interface EntityRelationship {
    static Optional<EntityRelationship> of(Entity entity) {
        if (entity instanceof ServerPlayer player) {
            return Optional.ofNullable(PlayerSaveData.get(player));
        }

        if (entity instanceof CompassionateEntity<?> compassionateEntity) {
            return Optional.ofNullable(compassionateEntity.getRelationships());
        }

        return Optional.empty();
    }

    default Gender getGender() {
        return Gender.MALE;
    }

    default FamilyTree getFamilyTree() {
        return FamilyTree.get(getWorld());
    }

    ServerLevel getWorld();

    UUID getUUID();

    @NotNull
    FamilyTreeNode getFamilyEntry();

    default Stream<Entity> getFamily(int parents, int children) {
        return getFamilyEntry()
                .getRelatives(parents, children)
                .map(getWorld()::getEntity)
                .filter(Objects::nonNull)
                .filter(e -> !e.getUUID().equals(getUUID()));
    }

    default Stream<Entity> getParents() {
        return getFamilyEntry().streamParents().map(getWorld()::getEntity).filter(Objects::nonNull);
    }

    default Optional<Entity> getPartner() {
        UUID partnerUUID = getFamilyEntry().partner();
        Entity entity = getWorld().getEntity(partnerUUID);
        if (entity == null) {
            entity = getWorld().getServer().getPlayerList().getPlayer(partnerUUID);
        }
        return Optional.ofNullable(entity);
    }

    //try to load a PlayerSaveData before loading the entity
    //that way, offline players are also considered
    default Stream<EntityRelationship> getRelationshipStream(Stream<UUID> uuids) {
        return uuids.map(uuid -> EntityRelationship.of(getWorld().getEntity(uuid))
                        .or(() -> getFamilyTree().getOrEmpty(uuid).filter(FamilyTreeNode::isPlayer)
                                .flatMap(node -> PlayerSaveData.getIfPresent(getWorld(),uuid))
                                .map(p -> (EntityRelationship)p)))
                .filter(Optional::isPresent)
                .map(Optional::get);
    }

    default void onTragedy(DamageSource cause, @Nullable BlockPos burialSite, RelationshipType type, Entity victim) {
        if (type == RelationshipType.STRANGER) {
            return; // effects don't propagate from strangers
        }

        // notify family
        if (type == RelationshipType.SELF) {
            getRelationshipStream(getFamilyEntry().streamParents())
                    .forEach(r -> r.onTragedy(cause, burialSite, RelationshipType.CHILD, victim));

            getRelationshipStream(getFamilyEntry().siblings().stream())
                    .forEach(r -> r.onTragedy(cause, burialSite, RelationshipType.SIBLING, victim));

            getRelationshipStream(getPartnerUUID().stream())
                    .filter(r -> r.getPartnerUUID().filter(getUUID()::equals).isPresent())
                    .forEach(r -> r.onTragedy(cause, burialSite, RelationshipType.SPOUSE, victim));

            getFamilyEntry().endRelationshipOnDeath();
        }
    }

    default void onResurrection() {
        FamilyTreeNode entry = getFamilyEntry();
        getFamilyTree().onResurrection(entry);

        UUID partnerId = entry.partner();
        if (entry.getRelationshipState() != RelationshipState.WIDOW || !FamilyTreeNode.isValid(partnerId)) {
            return;
        }

        getFamilyTree().getOrEmpty(partnerId)
                .filter(partner -> !partner.isDeceased() && entry.id().equals(partner.partner()))
                .ifPresent(entry::marry);
    }

    default void marry(Entity spouse) {
        RelationshipState state = spouse instanceof Player ? RelationshipState.MARRIED_TO_PLAYER : RelationshipState.MARRIED_TO_VILLAGER;
        if (spouse instanceof ServerPlayer spouseEntity) {
            CriterionMCA.GENERIC_EVENT.trigger(spouseEntity, "marriage");
        }
        FamilyTreeNode parent = getFamilyEntry();
        parent.updatePartner(spouse, state);
        parent.shareChildrenWithNewSpouse(getFamilyTree().getOrCreate(spouse));
        com.ancientkira.mca.entity.FamilyNames.shareSurname(this, spouse);
    }

    default void engage(Entity spouse) {
        if (spouse instanceof ServerPlayer spouseEntity) {
            CriterionMCA.GENERIC_EVENT.trigger(spouseEntity, "engage");
        }
        getFamilyEntry().updatePartner(spouse, RelationshipState.ENGAGED);
    }

    default void promise(Entity spouse) {
        if (spouse instanceof ServerPlayer spouseEntity) {
            CriterionMCA.GENERIC_EVENT.trigger(spouseEntity, "promise");
        }
        getFamilyEntry().updatePartner(spouse, RelationshipState.PROMISED);
    }

    default void endRelationShip(RelationshipState newState) {
        FamilyTreeNode parent = getFamilyEntry();
        if (newState == RelationshipState.SINGLE && getRelationshipState().isMarried()) {
            getFamilyTree().getOrEmpty(parent.partner()).ifPresent(parent::markSharedChildrenSeparated);
        }
        parent.updatePartner(null, newState);
    }

    default RelationshipState getRelationshipState() {
        return getFamilyEntry().getRelationshipState();
    }

    default Optional<UUID> getPartnerUUID() {
        UUID spouse = getFamilyEntry().partner();
        if (spouse.equals(Util.NIL_UUID)) {
            return Optional.empty();
        } else {
            return Optional.of(spouse);
        }
    }

    default Optional<Component> getPartnerName() {
        return getFamilyTree().getOrEmpty(getFamilyEntry().partner()).map(FamilyTreeNode::getName).map(Component::literal);
    }

    default boolean isMarried() {
        return getRelationshipState() == RelationshipState.MARRIED_TO_PLAYER || getRelationshipState() == RelationshipState.MARRIED_TO_VILLAGER;
    }

    default boolean isEngaged() {
        return getRelationshipState() == RelationshipState.ENGAGED;
    }

    default boolean isPromised() {
        return getRelationshipState() == RelationshipState.PROMISED;
    }

    default boolean isPromisedTo(UUID uuid) {
        return getPartnerUUID().orElse(Util.NIL_UUID).equals(uuid) && isPromised();
    }

    default boolean isMarriedTo(UUID uuid) {
        return getPartnerUUID().orElse(Util.NIL_UUID).equals(uuid) && isMarried();
    }

    default boolean isEngagedWith(UUID uuid) {
        return getPartnerUUID().orElse(Util.NIL_UUID).equals(uuid) && isEngaged();
    }
}
