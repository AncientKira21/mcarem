package com.ancientkira.mca.server;

import com.ancientkira.mca.entity.VillagerEntityMCA;
import com.ancientkira.mca.registry.ProfessionsMCA;
import com.ancientkira.mca.network.c2s.VillagerReviverActionMessage;
import com.ancientkira.mca.server.world.data.FamilyTree;
import com.ancientkira.mca.server.world.data.FamilyTreeNode;
import com.ancientkira.mca.server.world.data.VillageManager;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import java.util.*;

/** Process small batches so bulk revival does not monopolize a server tick. */
public final class BulkRevival {
    private static final Map<MinecraftServer, ArrayDeque<Job>> JOBS = new com.google.common.collect.MapMaker().weakKeys().makeMap();
    private BulkRevival() { }

    /** Permanently removes deceased non-player entries (globally or for nearest village), skipping GUI-whitelisted villagers. */
    public static int purgeDeceased(ServerPlayer player, boolean villageOnly) {
        var village = villageOnly ? VillageManager.get(player.level()).findNearestVillage(player).orElse(null) : null;
        if (villageOnly && village == null) {
            player.sendSystemMessage(Component.translatable("gui.villager_reviver.no_village"), true);
            return -1;
        }
        var tree = FamilyTree.get(player.level());
        String dim = player.level().dimension().identifier().toString();
        List<UUID> toRemove = tree.getAllEntries()
                .filter(node -> !node.isPlayer() && node.isDeceased() && !node.isRevivalWhitelisted())
                .filter(node -> !villageOnly || belongsToVillage(node, village.getId(), dim))
                .map(FamilyTreeNode::id)
                .toList();
        int removed = 0;
        for (UUID id : toRemove) {
            if (tree.removePermanently(id)) removed++;
        }
        return removed;
    }
    public static void enqueue(ServerPlayer player, boolean villageOnly) {
        enqueue(player, villageOnly, false);
    }

    public static void enqueue(ServerPlayer player, boolean villageOnly, boolean outlawsOnly) {
        var server = player.level().getServer();
        var queue = JOBS.computeIfAbsent(server, key -> new ArrayDeque<>());
        if (queue.stream().anyMatch(job -> job.player.equals(player.getUUID()))) return;
        var village = villageOnly ? VillageManager.get(player.level()).findNearestVillage(player).orElse(null) : null;
        if (villageOnly && village == null) {
            player.sendSystemMessage(Component.translatable("gui.villager_reviver.no_village"), true);
            return;
        }
        var tree = FamilyTree.get(player.level());
        String dim = player.level().dimension().identifier().toString();
        List<UUID> ids = tree.getAllEntries().filter(node -> !node.isPlayer() && node.isDeceased())
                .filter(node -> !node.probablyGenerated() || node.getRevivalData().isPresent() || node.hasAppearanceData())
                .filter(node -> outlawsOnly
                        ? (isOutlaw(node) && belongsToVillage(node, village.getId(), dim))
                        : (!isOutlaw(node) && !isRaider(node) && (!villageOnly || belongsToVillage(node, village.getId(), dim))))
                .map(FamilyTreeNode::id).toList();
        queue.add(new Job(player.getUUID(), new ArrayDeque<>(ids), villageOnly ? village.getId() : null, dim, outlawsOnly));
    }

    public static boolean isOutlaw(FamilyTreeNode node) {
        return node.getRevivalData().map(data -> {
            String profession = data.getCompound("VillagerData").map(nbt -> nbt.getStringOr("profession", "")).orElse("");
            if (profession.isEmpty()) {
                profession = data.getCompound(VillagerEntityMCA.MCA_DATA_KEY)
                        .flatMap(nbt -> nbt.getCompound("VillagerData")).map(nbt -> nbt.getStringOr("profession", "")).orElse("");
            }
            return !profession.isEmpty() ? "mca:outlaw".equals(profession) : node.getProfession() == ProfessionsMCA.OUTLAW;
        }).orElseGet(() -> node.getProfession() == ProfessionsMCA.OUTLAW);
    }
    public static boolean isRaider(FamilyTreeNode node) {
        return node.getRevivalData().map(data -> {
            if (data.contains("MCARevivalRaider")) return data.getBooleanOr("MCARevivalRaider", false);
            String entityId = data.getStringOr("id", "");
            if (RevivalRaiderFilter.entity(entityId) || com.ancientkira.mca.compat.HostileGolemCompat.hostileType(entityId)) return true;
            var tags = data.getList("Tags");
            if (tags.isPresent()) {
                for (int i = 0; i < tags.get().size(); i++) {
                    String tag = tags.get().getStringOr(i, "");
                    if (GolemAllies.RAIDER.equals(tag) || com.ancientkira.mca.compat.SickenedCompat.TAG.equals(tag)) {
                        return true;
                    }
                }
            }
            var attachments = data.getCompound("neoforge:attachments");
            if (attachments.isPresent()) {
                for (String key : attachments.get().keySet()) {
                    if (key.contains("multigolem") && String.valueOf(attachments.get().get(key)).contains("ZOMBIE")) {
                        return true;
                    }
                }
            }
            String profession = data.getCompound("VillagerData").map(nbt -> nbt.getStringOr("profession", "")).orElse("");
            if (profession.isEmpty()) profession = data.getCompound(VillagerEntityMCA.MCA_DATA_KEY)
                    .flatMap(nbt -> nbt.getCompound("VillagerData")).map(nbt -> nbt.getStringOr("profession", "")).orElse("");
            return !profession.isEmpty() ? RevivalRaiderFilter.profession(profession) : ProfessionsMCA.isRaider(node.getProfession());
        }).orElseGet(() -> ProfessionsMCA.isRaider(node.getProfession()));
    }

    public static boolean belongsToVillage(FamilyTreeNode node, int village, String dimension) {
        return node.getRevivalData().map(data -> {
            int recorded = data.getIntOr("MCARevivalVillage", data.getCompound(VillagerEntityMCA.MCA_DATA_KEY)
                    .map(nbt -> nbt.getIntOr("HomeVillage", -1)).orElse(-1));
            String recordedDimension = data.getStringOr("MCARevivalDimension", "minecraft:overworld");
            return recorded == village && dimension.equals(recordedDimension);
        }).orElse(false);
    }
    public static boolean cancel(ServerPlayer player) {
        var queue = JOBS.get(player.level().getServer());
        if (queue == null) return false;
        return queue.removeIf(job -> job.player.equals(player.getUUID()));
    }

    public static void tick(MinecraftServer server) {
        var queue = JOBS.get(server);
        if (queue == null || queue.isEmpty()) return;
        Job job = queue.peek();
        ServerPlayer player = server.getPlayerList().getPlayer(job.player);
        if (player == null) { queue.remove(); return; }
        var tree = FamilyTree.get(player.level());
        for (int count = 0; count < 5 && !job.ids.isEmpty(); count++) {
            UUID id = job.ids.remove();
            var node = tree.getOrEmpty(id).orElse(null);
            if (node == null || !node.isDeceased() || node.isPlayer()) continue;
            if (node.probablyGenerated() && node.getRevivalData().isEmpty() && !node.hasAppearanceData()) continue;
            boolean alreadyAlive = false;
            for (var lvl : server.getAllLevels()) {
                var e = lvl.getEntity(id);
                if (e != null && e.isAlive()) {
                    alreadyAlive = true;
                    break;
                }
            }
            if (alreadyAlive) {
                node.setDeceased(false);
                continue;
            }
            if (job.outlawsOnly) {
                if (!isOutlaw(node) || !belongsToVillage(node, job.village, job.dimension)) continue;
            } else {
                if (isOutlaw(node) || isRaider(node)) continue;
                if (job.village != null && !belongsToVillage(node, job.village, job.dimension)) continue;
            }
            try {
                new VillagerReviverActionMessage(id, VillagerReviverActionMessage.Action.REVIVE)
                        .reviveSingle(player, true, job.processed++);
                if (!node.isDeceased()) job.revived++; else job.failed++;
            } catch (RuntimeException exception) {
                job.failed++;
                com.ancientkira.mca.MCA.LOGGER.error("Bulk revival failed for {}", id, exception);
            }
        }
        if (job.ids.isEmpty()) {
            player.sendSystemMessage(Component.translatable("gui.villager_reviver.bulk_done", job.revived, job.failed), false);
            queue.remove();
        }
    }
    private static final class Job {
        final UUID player;
        final ArrayDeque<UUID> ids;
        final Integer village;
        final String dimension;
        final boolean outlawsOnly;
        int processed, revived, failed;
        Job(UUID player, ArrayDeque<UUID> ids, Integer village, String dimension, boolean outlawsOnly) {
            this.player = player; this.ids = ids; this.village = village; this.dimension = dimension; this.outlawsOnly = outlawsOnly;
        }
    }
}
