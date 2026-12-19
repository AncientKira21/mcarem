package com.ancientkira.mca.mixin;

import net.minecraft.world.entity.ai.gossip.GossipContainer;
import net.minecraft.world.entity.monster.zombie.ZombieVillager;
import net.minecraft.world.item.trading.MerchantOffers;
import org.jetbrains.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;
import org.spongepowered.asm.mixin.gen.Invoker;
import java.util.UUID;

@Mixin(ZombieVillager.class)
public interface ZombieVillagerAccessor {
    @Invoker("startConverting")
    void mca$startConverting(@Nullable UUID conversionStarter, int villagerConversionTime);

    @Accessor("villagerConversionTime")
    int mca$getVillagerConversionTime();

    @Accessor("gossips")
    @Nullable GossipContainer mca$getGossips();

    @Accessor("tradeOffers")
    @Nullable MerchantOffers mca$getTradeOffers();
}
