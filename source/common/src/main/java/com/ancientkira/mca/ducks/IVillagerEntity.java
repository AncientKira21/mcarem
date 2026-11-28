package com.ancientkira.mca.ducks;

import net.minecraft.world.entity.EntitySpawnReason;

public interface IVillagerEntity {
    EntitySpawnReason mca$getSpawnReason();

    default boolean mca$isVillageSpawn() { return false; }
}
