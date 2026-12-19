package com.ancientkira.mca.server.world.data;

import com.ancientkira.mca.entity.ai.relationship.EntityRelationship;
import com.ancientkira.mca.entity.ai.relationship.Gender;
import com.ancientkira.mca.util.NbtHelper;
import com.ancientkira.mca.util.WorldUtils;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Util;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.saveddata.SavedData;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.*;
import java.util.stream.Stream;

public class FamilyTree extends SavedData {
    private static final String DATA_ID = "family_tree";


    private final Map<UUID, FamilyTreeNode> entries;
    public void restoreRaiderFamily(UUID id, CompoundTag data) {
        // Import family data from any preview build that kept raider families privately.
        entries.put(id, new FamilyTreeNode(this, data));
        setDirty();
    }
    private final Set<UUID> permanentlyDeleted = new HashSet<>();
    private boolean unreadableSavedData;

    FamilyTree(ServerLevel world) {
        entries = new HashMap<>();
    }

    FamilyTree(CompoundTag nbt, HolderLookup.Provider provider) {
        CompoundTag entriesTag = nbt.copy();
        entriesTag.remove("permanentlyDeleted");
        entries = NbtHelper.toMap(entriesTag, UUID::fromString, (id, element) -> new FamilyTreeNode(this, (CompoundTag) element));
        nbt.getList("permanentlyDeleted").ifPresent(list -> list.forEach(element -> {
            if (element instanceof CompoundTag tag) {
                tag.read("uuid", net.minecraft.core.UUIDUtil.CODEC).ifPresent(permanentlyDeleted::add);
            }
        }));
        purgeUnnamedAdventurers();
        rebuildChildLinks();
        com.ancientkira.mca.entity.FamilyNames.fillMissingSurnames(this);
    }

    public static boolean isUnnamedAdventurer(@Nullable FamilyTreeNode node) {
        if (node == null) return false;
        String name = node.getName().trim();
        if (name.equalsIgnoreCase("Unnamed Adventurer") || name.equalsIgnoreCase("Unknown relative")) {
            return true;
        }
        boolean isAdventurerProfession = "adventurer".equalsIgnoreCase(node.getProfessionId().getPath());
        if (isAdventurerProfession && (name.isEmpty() || name.startsWith("Unknown player ") || name.equalsIgnoreCase("Villager"))) {
            return true;
        }
        return false;
    }

    public void purgeUnnamedAdventurers() {
        List<UUID> toRemove = entries.values().stream()
                .filter(FamilyTree::isUnnamedAdventurer)
                .map(FamilyTreeNode::id)
                .toList();
        if (toRemove.isEmpty()) return;
        for (UUID id : toRemove) {
            FamilyTreeNode node = entries.remove(id);
            if (node != null) {
                for (FamilyTreeNode other : entries.values()) {
                    if (id.equals(other.father())) other.removeFather();
                    if (id.equals(other.mother())) other.removeMother();
                    if (id.equals(other.partner())) other.updatePartner((Entity) null, null);
                    if (id.equals(other.getWidowedPartner())) other.setWidowedPartner(Util.NIL_UUID);
                    other.children().remove(id);
                }
            }
        }
        setDirty();
    }

    /** Parent fields are authoritative; old editor versions left stale reverse links behind. */
    public void rebuildChildLinks() {
        Map<UUID, Set<UUID>> expected = new HashMap<>();
        entries.values().forEach(child -> child.streamParents().distinct().filter(parent -> !parent.equals(child.id()))
                .forEach(parent -> expected.computeIfAbsent(parent, ignored -> new HashSet<>()).add(child.id())));
        for (FamilyTreeNode node : entries.values()) {
            Set<UUID> actual = expected.getOrDefault(node.id(), Set.of());
            if (!node.children().equals(actual)) {
                node.children().clear();
                node.children().addAll(actual);
                setDirty();
            }
        }
    }

    public static FamilyTree get(ServerLevel world) {
        ServerLevel overworld = world.getServer().overworld();
        var storage = overworld.getDataStorage();
        return WorldUtils.loadDataSafely(overworld, storage, WorldUtils.getSavedDataFolder(storage), DATA_ID,
                FamilyTree::new, FamilyTree::new, (failed, path) -> {
                    failed.unreadableSavedData = true;
                    failed.setDirty(false);
                    com.ancientkira.mca.MCA.LOGGER.error("Cannot load family tree {}. The original will not be overwritten. Repair it and restart to recover.", path);
                });
    }

    @Override
    public void setDirty(boolean dirty) {
        // Keep the session usable, but never save a substitute tree over an unreadable original.
        super.setDirty(dirty && !unreadableSavedData);
    }

    public boolean hasUnreadableSavedData() {
        return unreadableSavedData;
    }

    public void onResurrection(FamilyTreeNode parent) {
        parent.setDeceased(false);
        // A child born while this parent's record was pruned still has the parent's UUID.
        UUID id = parent.id();
        for (FamilyTreeNode child : entries.values()) {
            if (id.equals(child.father()) || id.equals(child.mother())) {
                parent.addChild(child.id());
            }
        }
    }

    public CompoundTag save(CompoundTag nbt, HolderLookup.Provider provider) {
        nbt.remove("permanentlyDeleted");
        NbtHelper.fromMap(nbt, entries, UUID::toString, FamilyTreeNode::saveForStorage);
        net.minecraft.nbt.ListTag deleted = new net.minecraft.nbt.ListTag();
        permanentlyDeleted.forEach(id -> {
            CompoundTag entry = new CompoundTag();
            entry.store("uuid", net.minecraft.core.UUIDUtil.CODEC, id);
            deleted.add(entry);
        });
        nbt.put("permanentlyDeleted", deleted);
        return nbt;
    }

    public Optional<FamilyTreeNode> getOrEmpty(@Nullable UUID id) {
        return id == null ? Optional.empty() : Optional.ofNullable(entries.get(id));
    }

    public Stream<FamilyTreeNode> getAllEntries() {
        return entries.values().stream().sorted(Comparator
                .comparing(FamilyTreeNode::getName, String.CASE_INSENSITIVE_ORDER)
                .thenComparing(FamilyTreeNode::id));
    }

    public Stream<FamilyTreeNode> getAllWithName(String name) {
        return entries.values().stream().filter(n -> com.ancientkira.mca.entity.FamilyNames.matchesName(n.getName(), name.strip(), true));
    }

    public Stream<FamilyTreeNode> getAllWithNameContaining(String name) {
        String query = normalizeNameSearch(name.trim());
        if (query.isEmpty()) {
            return Stream.empty();
        }

        return entries.values().stream()
                .map(n -> new NameSearchResult(n, normalizeNameSearch(n.getName())))
                .filter(result -> result.normalizedName().contains(query))
                .sorted(Comparator
                        .comparingInt((NameSearchResult result) -> result.normalizedName().startsWith(query) ? 0 : 1)
                        .thenComparing(NameSearchResult::normalizedName)
                        .thenComparing(result -> result.node().id()))
                .map(NameSearchResult::node);
    }

    private static String normalizeNameSearch(String name) {
        return com.ancientkira.mca.MCA.normalizeString(name);
    }

    private record NameSearchResult(FamilyTreeNode node, String normalizedName) {
    }

    @NotNull
    public FamilyTreeNode getOrCreate(Entity entity) {
        FamilyTreeNode node = entries.computeIfAbsent(entity.getUUID(), uuid -> createEntry(
                entity.getUUID(),
                entity.getName().getString(),
                EntityRelationship.of(entity).map(EntityRelationship::getGender).orElse(Gender.MALE),
                entity instanceof Player));
        if (isUnnamedAdventurer(node) || node.getName().startsWith("Unknown player ")) {
            node.setName(entity.getName().getString());
        }
        return node;
    }

    public void remove(UUID id) {
        entries.remove(id);
        setDirty();
    }

    public boolean isPermanentlyDeleted(UUID id) {
        return permanentlyDeleted.contains(id);
    }

    public boolean removePermanently(UUID id) {
        FamilyTreeNode node = entries.get(id);
        if (node == null) {
            return false;
        }

        node.removeFather();
        node.removeMother();
        for (UUID childId : Set.copyOf(node.children())) {
            getOrEmpty(childId).ifPresent(child -> {
                if (id.equals(child.father())) {
                    child.removeFather();
                }
                if (id.equals(child.mother())) {
                    child.removeMother();
                }
            });
        }
        node.updatePartner((net.minecraft.world.entity.Entity) null, null);
        entries.remove(id);
        permanentlyDeleted.add(id);
        setDirty();
        return true;
    }

    public void removeUnspawnedChild(UUID id) {
        FamilyTreeNode node = entries.remove(id);
        if (node == null) return;
        for (UUID parentId : node.streamParents().toList()) {
            getOrEmpty(parentId).ifPresent(parent -> parent.children().remove(id));
        }
        setDirty();
    }

    @NotNull
    public FamilyTreeNode getOrCreate(UUID id, String name, Gender gender) {
        return getOrCreate(id, name, gender, false);
    }

    @NotNull
    public FamilyTreeNode getOrCreate(UUID id, String name, Gender gender, boolean isPlayer) {
        return entries.computeIfAbsent(id, uuid -> createEntry(uuid, name, gender, isPlayer));
    }

    private FamilyTreeNode createEntry(UUID uuid, String name, Gender gender, boolean isPlayer) {
        setDirty();
        return new FamilyTreeNode(this,
                uuid,
                name,
                isPlayer,
                gender,
                Util.NIL_UUID,
                Util.NIL_UUID
        );
    }
}
