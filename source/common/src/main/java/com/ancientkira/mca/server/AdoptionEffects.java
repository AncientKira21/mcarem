package com.ancientkira.mca.server;
import com.ancientkira.mca.entity.VillagerEntityMCA;
import net.minecraft.server.level.ServerPlayer;
public final class AdoptionEffects {
    private AdoptionEffects() { }
    public static boolean canAdopt(VillagerEntityMCA child, ServerPlayer player) {
        var node = child.getRelationships().getFamilyEntry();
        var parent = com.ancientkira.mca.server.world.data.PlayerSaveData.get(player).getFamilyEntry();
        return child.isAlive() && FamilyRequests.isChild(child) && FamilyRequests.isOrphan(node.getRoot(), node)
                && !node.blocksAdoptionBy(player.getUUID()) && !node.blocksAdoptionBy(parent.partner());
    }

    public static void recordParentDeath(net.minecraft.server.level.ServerLevel world,
            net.minecraft.world.entity.LivingEntity victim, net.minecraft.world.damagesource.DamageSource cause) {
        var attacker = cause.getEntity();
        java.util.UUID killer = null;
        if (attacker instanceof ServerPlayer player) killer = player.getUUID();
        else if (attacker instanceof net.minecraft.world.entity.OwnableEntity pet && pet.getOwnerReference() != null) {
            killer = pet.getOwnerReference().getUUID();
        }
        if (killer == null && attacker == null && victim.getKillCredit() instanceof ServerPlayer player) killer = player.getUUID();
        if (killer == null || killer.equals(victim.getUUID())) return;
        var parent = com.ancientkira.mca.server.world.data.FamilyTree.get(world).getOrEmpty(victim.getUUID()).orElse(null);
        if (parent != null) parent.recordParentKiller(killer);
    }

    public static void apply(VillagerEntityMCA child, ServerPlayer parent) {
        var memory = child.getVillagerBrain().getMemoriesForPlayer(parent);
        memory.setHearts(Math.max(memory.getHearts(), com.ancientkira.mca.Config.getInstance().childInitialHearts));
        child.getLongTermMemory().forget("pendingAdoptionLetter");
        com.ancientkira.mca.registry.CriterionMCA.FAMILY.trigger(parent);
        var tree = com.ancientkira.mca.server.world.data.FamilyTree.get((net.minecraft.server.level.ServerLevel)child.level());
        tree.getOrEmpty(parent.getUUID()).flatMap(node -> tree.getOrEmpty(node.partner())).ifPresent(spouse -> {
            var partner = parent.level().getServer().getPlayerList().getPlayer(spouse.id());
            if (partner != null) {
                var other = child.getVillagerBrain().getMemoriesForPlayer(partner);
                other.setHearts(Math.max(other.getHearts(), com.ancientkira.mca.Config.getInstance().childInitialHearts));
            }
        });
    }
}
