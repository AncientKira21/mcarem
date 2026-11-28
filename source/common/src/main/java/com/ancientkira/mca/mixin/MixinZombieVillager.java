package com.ancientkira.mca.mixin;

import com.ancientkira.mca.ducks.IVillagerEntity;
import net.minecraft.world.DifficultyInstance;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.SpawnGroupData;
import net.minecraft.world.entity.monster.zombie.ZombieVillager;
import net.minecraft.world.entity.npc.villager.VillagerData;
import net.minecraft.world.entity.npc.villager.VillagerProfession;
import net.minecraft.world.level.ServerLevelAccessor;
import org.jetbrains.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(ZombieVillager.class)
abstract class MixinZombieVillager implements IVillagerEntity {
    @Unique
    @Nullable
    private transient EntitySpawnReason mca$reason;

    @Override
    public EntitySpawnReason mca$getSpawnReason() {
        return mca$reason == null ? EntitySpawnReason.NATURAL : mca$reason;
    }

    @Inject(method = "finalizeSpawn", at = @At("HEAD"))
    private void mca$injectFinalizeSpawn(
            ServerLevelAccessor level, DifficultyInstance difficulty, EntitySpawnReason spawnType, SpawnGroupData spawnGroupData, CallbackInfoReturnable<SpawnGroupData> cir
    ) {
        mca$reason = spawnType;
    }

    @ModifyVariable(method = "setVillagerData", at = @At("HEAD"), ordinal = 0, argsOnly = true)
    private VillagerData setVillagerData(VillagerData villagerData) {
        var profession = villagerData.profession().value();
        var professionKey = villagerData.profession().unwrapKey();
        if (professionKey.isPresent() && professionKey.get().identifier().getNamespace().equals("mca")) {
            boolean isMcaZombie = (Object) this instanceof com.ancientkira.mca.entity.ZombieVillagerEntityMCA;
            boolean disallowedOnZombie = com.ancientkira.mca.registry.ProfessionsMCA.isRaider(profession)
                    || profession == com.ancientkira.mca.registry.ProfessionsMCA.MAYOR
                    || profession == com.ancientkira.mca.registry.ProfessionsMCA.RULER
                    || profession == com.ancientkira.mca.registry.ProfessionsMCA.OUTLAW
                    || profession == com.ancientkira.mca.registry.ProfessionsMCA.CULTIST
                    || profession == com.ancientkira.mca.registry.ProfessionsMCA.ADVENTURER
                    || profession == com.ancientkira.mca.registry.ProfessionsMCA.MERCENARY
                    || profession == com.ancientkira.mca.registry.ProfessionsMCA.WANDERING_TRADER;
            if (!isMcaZombie || (mca$getSpawnReason() != EntitySpawnReason.CONVERSION && disallowedOnZombie)) {
                villagerData = villagerData.withProfession(net.minecraft.core.registries.BuiltInRegistries.VILLAGER_PROFESSION.getOrThrow(VillagerProfession.NONE));
            }
        }
        return villagerData;
    }

}
