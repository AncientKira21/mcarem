package com.ancientkira.mca.server.world.data.villageComponents;

import com.ancientkira.mca.Config;
import com.ancientkira.mca.entity.VillagerEntityMCA;
import com.ancientkira.mca.entity.ai.relationship.Gender;
import com.ancientkira.mca.resources.PoolUtil;
import com.ancientkira.mca.server.world.data.FamilyTree;
import com.ancientkira.mca.server.world.data.Village;
import net.minecraft.server.level.ServerLevel;

public class VillageProcreationManager {
    private final Village village;

    public VillageProcreationManager(Village village) {
        this.village = village;
    }

    // if the population is low, find a couple and let them have a child
    public void procreate(ServerLevel world) {
        if (world.getRandom().nextFloat() >= Config.getInstance().villagerProcreationChancePerMinute) {
            return;
        }

        int population = village.getPopulation();
        int maxPopulation = village.getMaxPopulation();
        if (population >= maxPopulation * village.getPopulationThreshold()) {
            return;
        }

        // look for married women without baby who actually share affection with their spouse
        PoolUtil.pick(village.getResidents(world), world.getRandom())
                .filter(villager -> villager.getGenetics().getGender() == Gender.FEMALE)
                .filter(villager -> !villager.getRelationships().isProcreating()
                        && villager.getRelationships().mayProcreateAgain(world.getGameTime()))
                .filter(villager -> villager.getRelationships().getPartner()
                        .filter(VillagerEntityMCA.class::isInstance)
                        .map(VillagerEntityMCA.class::cast)
                        .filter(spouse -> villager.getVillagerBrain().getMemoriesForEntity(spouse.getUUID()).getHearts() >= 25)
                        .isPresent())
                .filter(villager -> world.getRandom().nextFloat() < 1.0 / (FamilyTree.get(world).getOrCreate(villager).getChildren().count() + 0.1))
                .ifPresent(villager -> {
                    villager.getRelationships().startProcreating(world.getGameTime());
                    villager.getRelationships().getPartner().ifPresent(spouse -> {
                        world.sendParticles(net.minecraft.core.particles.ParticleTypes.HEART,
                                villager.getX(), villager.getY() + villager.getBbHeight() * 0.85, villager.getZ(),
                                8, 0.4, 0.4, 0.4, 0.02);
                        world.sendParticles(net.minecraft.core.particles.ParticleTypes.HEART,
                                spouse.getX(), spouse.getY() + spouse.getBbHeight() * 0.85, spouse.getZ(),
                                8, 0.4, 0.4, 0.4, 0.02);
                        // tell everyone about it
                        if (Config.getInstance().villagerBirthNotification && spouse instanceof VillagerEntityMCA spouseVillager) {
                            village.broadCastMessage(world, "events.baby", villager, spouseVillager);
                        }
                    });
                });
    }
}
