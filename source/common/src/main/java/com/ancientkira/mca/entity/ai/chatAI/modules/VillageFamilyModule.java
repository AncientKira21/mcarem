package com.ancientkira.mca.entity.ai.chatAI.modules;

import com.ancientkira.mca.entity.VillagerEntityMCA;
import com.ancientkira.mca.server.NativeSocial;
import com.ancientkira.mca.server.world.data.FamilyTree;
import com.ancientkira.mca.server.world.data.FamilyTreeNode;
import com.ancientkira.mca.server.world.data.Village;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.npc.villager.Villager;
import net.minecraft.world.phys.AABB;

import java.util.ArrayDeque;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.TreeSet;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.Stream;

public final class VillageFamilyModule {
    private VillageFamilyModule() {}

    public static String currentFacts(VillagerEntityMCA speaker) {
        if (!(speaker.level() instanceof ServerLevel world)) return "";
        var village = Village.findNearest(speaker);
        FamilyTreeNode ownFamily = speaker.getRelationships().getFamilyEntry();
        FamilyTree tree = ownFamily.getRoot();

        // Registered residents may be unloaded. Include living villagers in the village
        // as well, since a new arrival may not have registered a home yet.
        var residents = new TreeSet<UUID>();
        village.ifPresent(current -> {
            current.getResidentsUUIDs().forEach(residents::add);
            for (Villager person : world.getEntitiesOfClass(Villager.class,
                    AABB.of(current.getBox()).inflate(Village.BORDER_MARGIN, 4, Village.BORDER_MARGIN),
                    villager -> villager.isAlive() && current.isWithinBorder(villager)
                            && !(villager instanceof VillagerEntityMCA mca && mca.isHostile()))) {
                if (!(person instanceof VillagerEntityMCA)) NativeSocial.name(person);
                residents.add(tree.getOrCreate(person).id());
            }
            residents.removeIf(id -> tree.getOrEmpty(id).filter(node -> !node.isPlayer() && !node.isDeceased()).isEmpty()
                    || world.getEntity(id) instanceof LivingEntity entity && !entity.isAlive());
        });

        var nodes = new LinkedHashMap<UUID, FamilyTreeNode>();
        var pending = new ArrayDeque<UUID>();
        pending.add(ownFamily.id());
        pending.addAll(residents);
        while (!pending.isEmpty()) {
            UUID id = pending.removeFirst();
            if (nodes.containsKey(id)) continue;
            tree.getOrEmpty(id).ifPresent(node -> {
                nodes.put(id, node);
                node.streamParents().forEach(pending::addLast);
                node.streamChildren().forEach(pending::addLast);
                tree.getOrEmpty(node.partner()).ifPresent(partner -> pending.addLast(partner.id()));
                tree.getOrEmpty(node.getWidowedPartner()).ifPresent(partner -> pending.addLast(partner.id()));
            });
        }

        // One row per person keeps shared branches compact and distinguishes duplicate names.
        Map<UUID, Integer> ids = new LinkedHashMap<>();
        nodes.keySet().forEach(id -> ids.put(id, ids.size() + 1));
        StringBuilder facts = new StringBuilder("\nCurrent family records");
        village.ifPresent(current -> facts.append(" for ").append(current.getName()));
        facts.append(". #1 is you. Each number identifies one person, even when names match. ")
                .append("A missing link means no relationship is recorded. Use these links over older dialogue.\n");
        nodes.forEach((id, node) -> {
            facts.append('#').append(ids.get(id)).append(' ').append(node.getName().replaceAll("\\R", " "));
            if (node.isDeceased()) facts.append(" (deceased)");
            else if (residents.contains(id)) facts.append(" (living villager in this village)");
            appendLinks(facts, ids, "parents", node.streamParents());
            appendLinks(facts, ids, "children", node.streamChildren());
            appendLinks(facts, ids, "partner (" + node.getRelationshipState() + ")", Stream.of(node.partner()));
            appendLinks(facts, ids, "late spouse", Stream.of(node.getWidowedPartner()));
            facts.append('\n');
        });
        return facts.toString();
    }

    private static void appendLinks(StringBuilder facts, Map<UUID, Integer> ids, String relationship, Stream<UUID> links) {
        String references = links.filter(ids::containsKey).map(id -> "#" + ids.get(id)).collect(Collectors.joining(", "));
        if (!references.isEmpty()) facts.append(" | ").append(relationship).append(": ").append(references);
    }
}
