package com.ancientkira.mca.mixin;

import com.ancientkira.mca.ducks.IVillagerEntity;
import net.minecraft.world.DifficultyInstance;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.SpawnGroupData;
import net.minecraft.world.entity.npc.villager.Villager;
import net.minecraft.world.level.ServerLevelAccessor;
import org.jetbrains.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(Villager.class)
abstract class MixinVillager implements IVillagerEntity {
    @Unique
    @Nullable
    private transient EntitySpawnReason mca$reason;

    @Unique private boolean mca$villageSpawn;

    @Override
    public boolean mca$isVillageSpawn() {
        return mca$villageSpawn;
    }

    @Override
    public EntitySpawnReason mca$getSpawnReason() {
        return mca$reason == null ? EntitySpawnReason.NATURAL : mca$reason;
    }

    @Inject(method = "startTrading", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/entity/npc/villager/Villager;updateSpecialPrices(Lnet/minecraft/world/entity/player/Player;)V",
            shift = At.Shift.AFTER))
    private void mca$applyRelationshipPrices(net.minecraft.world.entity.player.Player customer,
            org.spongepowered.asm.mixin.injection.callback.CallbackInfo callback) {
        if (!((Object) this instanceof com.ancientkira.mca.entity.VillagerEntityMCA villager)
                || !(customer instanceof net.minecraft.server.level.ServerPlayer)) return;
        int hearts = villager.getVillagerBrain().getMemoriesForPlayer(customer).getHearts();
        // Each 20 hearts changes the first payment by one item, capped at five.
        int adjustment = -Math.clamp(hearts / 20, -5, 5);
        if (adjustment != 0) {
            villager.getOffers().forEach(offer -> offer.addToSpecialPriceDiff(adjustment));
        }
    }

    @Inject(method = "finalizeSpawn", at = @At("HEAD"))
    private void mca$injectFinalizeSpawn(
            ServerLevelAccessor level, DifficultyInstance difficulty, EntitySpawnReason spawnType, SpawnGroupData spawnGroupData, CallbackInfoReturnable<SpawnGroupData> cir
    ) {
        mca$reason = spawnType;
        Villager villager = (Villager) (Object) this;
        if (spawnType == EntitySpawnReason.STRUCTURE && villager.getClass() == Villager.class
                && level instanceof net.minecraft.server.level.WorldGenRegion region) {
            mca$villageSpawn = region.getLevel().structureManager().forWorldGenRegion(region)
                    .getStructureWithPieceAt(villager.blockPosition(), net.minecraft.tags.StructureTags.VILLAGE).isValid();
        }
    }
}
