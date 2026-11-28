package com.ancientkira.mca.mixin;

import it.unimi.dsi.fastutil.objects.Reference2IntOpenHashMap;
import com.ancientkira.mca.MCA;
import com.ancientkira.mca.registry.CriterionMCA;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.crafting.Recipe;
import net.minecraft.world.level.block.entity.AbstractFurnaceBlockEntity;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(AbstractFurnaceBlockEntity.class)
public class MixinAbstractFurnaceBlockEntity {
    @Final
    @Shadow
    private Reference2IntOpenHashMap<ResourceKey<Recipe<?>>> recipesUsed;

    @Inject(
            method = "burn(Lnet/minecraft/core/NonNullList;Lnet/minecraft/world/item/ItemStack;Lnet/minecraft/world/item/ItemStack;)V",
            at = @At("HEAD")
    )
    private static void mca$tagCookedBabySteak(
            net.minecraft.core.NonNullList<net.minecraft.world.item.ItemStack> items,
            net.minecraft.world.item.ItemStack result,
            net.minecraft.world.item.ItemStack input,
            CallbackInfo ci
    ) {
        if (!items.isEmpty() && items.getFirst().getItem() instanceof com.ancientkira.mca.item.BabyItem) {
            com.ancientkira.mca.server.BabyTragedy.tagCookedBabySteak(result, items.getFirst());
        }
    }

    @Inject(method = "awardUsedRecipesAndPopExperience", at = @At("HEAD"))
    public void mca$injectAwardUsedRecipesAndPopExperience(ServerPlayer player, CallbackInfo ci) {
        recipesUsed.forEach((recipeKey, count) -> {
            Identifier identifier = recipeKey.identifier();
            if (identifier.getNamespace().equals(MCA.MOD_ID)) {
                String path = identifier.getPath();
                boolean isBaby = path.startsWith("baby_") && (path.endsWith("_from_smelting") || path.endsWith("_from_smoking"));
                boolean isSirbenBaby = path.startsWith("baby_sirben_") && (path.endsWith("_from_smelting") || path.endsWith("_from_smoking"));
                if (isBaby || isSirbenBaby) {
                    CriterionMCA.BABY_SMELTED.trigger(player, count);
                    if (isSirbenBaby) {
                        CriterionMCA.BABY_SIRBEN_SMELTED.trigger(player, count);
                    }
                    com.ancientkira.mca.server.BabyTragedy.onBabySmelted(player);
                }
            }
        });
    }
}
