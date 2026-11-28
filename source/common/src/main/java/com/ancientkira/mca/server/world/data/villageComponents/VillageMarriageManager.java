package com.ancientkira.mca.server.world.data.villageComponents;

import com.ancientkira.mca.Config;
import com.ancientkira.mca.entity.VillagerEntityMCA;
import com.ancientkira.mca.entity.ai.Memories;
import com.ancientkira.mca.server.world.data.Village;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;

import java.util.Comparator;
import java.util.List;
import java.util.stream.Collectors;

public class VillageMarriageManager {
    private final Village village;

    public VillageMarriageManager(Village village) {
        this.village = village;
    }

    // if the amount of couples is low, let them marry
    public void marry(ServerLevel world) {
        if (world.getRandom().nextFloat() >= Config.getInstance().marriageChancePerMinute) {
            return;
        }

        //list all lonely adult villagers
        List<VillagerEntityMCA> allVillagers = village.getResidents(world);
        List<VillagerEntityMCA> availableVillagers = allVillagers.stream()
                .filter(v -> v.getAgeState() == com.ancientkira.mca.entity.ai.relationship.AgeState.ADULT)
                .filter(v -> !com.ancientkira.mca.registry.ProfessionsMCA.isRaider(v.getProfession()))
                .filter(v -> v.getProfession() != com.ancientkira.mca.registry.ProfessionsMCA.OUTLAW)
                .filter(v -> !v.getRelationships().isMarried())
                .filter(v -> !v.getRelationships().getFamilyEntry().mourningSpouse())
                .filter(v -> !v.getRelationships().isEngaged())
                .filter(v -> !v.getRelationships().isPromised())
                .collect(Collectors.toList());

        if (availableVillagers.size() <= 1 || availableVillagers.size() <= allVillagers.size() * (1.0 - village.getMarriageThreshold())) {
            return; // The village is too small.
        }

        int requiredHearts = Math.max(50, Config.getInstance().engagementHeartsRequirement);
        VillagerEntityMCA bestSuitor = null;
        VillagerEntityMCA bestMate = null;
        int bestMutualScore = -1;

        for (int i = 0; i < availableVillagers.size(); i++) {
            VillagerEntityMCA suitor = availableVillagers.get(i);
            for (int j = i + 1; j < availableVillagers.size(); j++) {
                VillagerEntityMCA mate = availableVillagers.get(j);
                if (!suitor.canBeAttractedTo(mate) || !mate.canBeAttractedTo(suitor)) continue;
                if (suitor.getRelationships().getFamilyEntry().isRelative(mate.getUUID())) continue;
                int h1 = suitor.getVillagerBrain().getMemoriesForEntity(mate.getUUID()).getHearts();
                int h2 = mate.getVillagerBrain().getMemoriesForEntity(suitor.getUUID()).getHearts();
                if (h1 >= requiredHearts && h2 >= requiredHearts) {
                    int score = Math.min(h1, h2);
                    if (score > bestMutualScore) {
                        bestMutualScore = score;
                        bestSuitor = suitor;
                        bestMate = mate;
                    }
                }
            }
        }

        if (bestSuitor != null && bestMate != null) {
            bestSuitor.getRelationships().marry(bestMate);
            bestMate.getRelationships().marry(bestSuitor);

            if (Config.getInstance().villagerMarriageNotification) {
                village.broadCastMessage(world, "events.marry", bestSuitor, bestMate);
            }
        }
    }
}
