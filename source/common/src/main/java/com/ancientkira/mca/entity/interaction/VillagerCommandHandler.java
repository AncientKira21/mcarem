package com.ancientkira.mca.entity.interaction;

import net.minecraft.world.entity.ai.memory.MemoryModuleType;

import com.ancientkira.mca.Config;
import com.ancientkira.mca.MCA;
import com.ancientkira.mca.entity.VillagerEntityMCA;
import com.ancientkira.mca.entity.ai.Chore;
import com.ancientkira.mca.entity.ai.Memories;
import com.ancientkira.mca.entity.ai.MoveState;
import com.ancientkira.mca.entity.ai.relationship.AgeState;
import com.ancientkira.mca.entity.ai.relationship.RelationshipState;
import com.ancientkira.mca.registry.CriterionMCA;
import com.ancientkira.mca.registry.ItemsMCA;
import com.ancientkira.mca.registry.ProfessionsMCA;
import com.ancientkira.mca.server.world.data.FamilyTree;
import com.ancientkira.mca.server.world.data.FamilyTreeNode;
import com.ancientkira.mca.server.world.data.PlayerSaveData;
import com.ancientkira.mca.util.WorldUtils;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ClientboundSetPassengersPacket;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.ai.util.RandomPos;
import net.minecraft.world.entity.animal.camel.Camel;
import net.minecraft.world.entity.animal.equine.AbstractHorse;
import net.minecraft.world.entity.npc.villager.VillagerProfession;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.vehicle.boat.AbstractBoat;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.util.Comparator;
import java.util.Optional;

public class VillagerCommandHandler extends EntityCommandHandler<VillagerEntityMCA> {
    public VillagerCommandHandler(VillagerEntityMCA entity) {
        super(entity);
    }

    private static boolean canRideMount(Entity mount) {
        return mount.getPassengers().size() < (com.ancientkira.mca.server.VillagerMounts.saddled(mount) || mount instanceof AbstractBoat ? 2 : 1);
    }

    /**
     * Called on the server to respond to button events.
     */
    @Override
    @SuppressWarnings("deprecation")
    public boolean handle(ServerPlayer player, String command) {
        Memories memory = entity.getVillagerBrain().getMemoriesForPlayer(player);

        if (ProfessionsMCA.isRaider(entity.getProfession())
                && MoveState.byCommand(command).filter(state -> state == MoveState.STAY || state == MoveState.FOLLOW).isPresent()) {
            entity.sendChatMessage(Component.translatable("mca.raider.refuse_orders"), player);
            return true;
        }

        if (MoveState.byCommand(command).filter(state -> {
            entity.getVillagerBrain().setMoveState(state, player);
            return true;
        }).isPresent()) {
            return true;
        }

        if (Chore.byCommand(command).filter(chore -> {
            entity.getVillagerBrain().assignJob(chore, player);
            CriterionMCA.GENERIC_EVENT.trigger(player, "chores");
            entity.sendChatMessage(Component.translatable("chore.success"), player);
            return true;
        }).isPresent()) {
            return true;
        }

        //an optional argument is stored separated using a dot
        String arg = "";
        String[] split = command.split("\\.");
        if (split.length > 1) {
            command = split[0];
            arg = split[1];
        }

        if (com.ancientkira.mca.server.VillagerHangouts.handle(entity, player, command, arg)) return true;

        switch (command) {
            case "pick_up" -> {
                return handlePickUp(player);
            }
            case "ridehorse" -> {
                if (ProfessionsMCA.isRaider(entity.getProfession())) {
                    entity.sendChatMessage(Component.translatable("mca.raider.refuse_orders"), player);
                    return true;
                }
                if (entity.isPassenger()) {
                    entity.stopRiding();
                } else {
                    Entity preferred = com.ancientkira.mca.server.VillagerMounts.pickPreferredMount(entity, player);
                    if (preferred != null && entity.startRiding(preferred, false, true)) {
                        entity.sendChatMessage(player, "interaction.ridehorse.success");
                    } else {
                        entity.sendChatMessage(player, "interaction.ridehorse.fail.notnearby");
                    }
                }
                return true;
            }
            case "sitcushion" -> {
                if (ProfessionsMCA.isRaider(entity.getProfession())) {
                    entity.sendChatMessage(Component.translatable("mca.raider.refuse_orders"), player);
                    return true;
                }
                if (entity.isPassenger()) {
                    entity.stopRiding();
                    return true;
                }
                if (!hasCushionSupport()) {
                    player.sendSystemMessage(Component.translatable("gui.button.sitcushion.missing_mod"), true);
                    return true;
                }
                Entity cushion = entity.level().getEntities(entity, entity.getBoundingBox().inflate(16.0D),
                                e -> e.isAlive() && !e.isVehicle() && isCushionEntity(e))
                        .stream()
                        .min(java.util.Comparator.comparingDouble(entity::distanceToSqr))
                        .orElse(null);
                if (cushion != null && entity.startRiding(cushion, false, true)) {
                    entity.sendChatMessage(player, "interaction.sitcushion.success");
                } else {
                    entity.sendChatMessage(player, "interaction.sitcushion.fail.notnearby");
                }
                return true;
            }
            case "sethome" -> {
                entity.getResidency().setHome(player);
                return true;
            }
            case "gohome" -> {
                if (ProfessionsMCA.isRaider(entity.getProfession())) {
                    entity.sendChatMessage(Component.translatable("mca.raider.refuse_orders"), player);
                    return true;
                }
                entity.getResidency().goHome(player);
                stopInteracting();
                return false;
            }
            case "setworkplace" -> {
                if (ProfessionsMCA.isRaider(entity.getProfession()) || entity.getProfession() == ProfessionsMCA.ADVENTURER) {
                    entity.sendChatMessage(Component.translatable("mca.traveler.refuse_work"), player);
                    return true;
                }
                entity.getResidency().setWorkplace(player);
                return true;
            }
            case "trade" -> {
                entity.getInteractions().stopInteracting();
                entity.startTrading(player);
                return false;
            }
            case "inventory" -> {
                player.openMenu(entity);
                return false;
            }
            case "gift" -> {
                entity.getRelationships().giveGift(player, memory);
                return true;
            }
            case "adopt" -> {
                if (!com.ancientkira.mca.server.AdoptionEffects.canAdopt(entity, player)) {
                    entity.sendChatMessage(player, "interaction.adopt.unavailable");
                    return true;
                }
                entity.sendChatMessage(player, "interaction.adopt.success");
                FamilyTreeNode parentNode = FamilyTree.get((ServerLevel) player.level()).getOrCreate(player);
                Optional<FamilyTreeNode> parentSpouse = FamilyTree.get((ServerLevel) player.level()).getOrEmpty(parentNode.partner());
                entity.getRelationships().getFamilyEntry().replaceParents(parentNode, parentSpouse);
                com.ancientkira.mca.server.AdoptionEffects.apply(entity, player);
                com.ancientkira.mca.entity.FamilyNames.inheritSurname(entity);
            }
            case "procreate" -> {
                if (memory.getHearts() < 100) {
                    entity.sendChatMessage(player, "interaction.procreate.fail.lowhearts");
                } else if (entity.getRelationships().mayProcreateAgain(player.level().getGameTime())) {
                    entity.getRelationships().startProcreating(player.level().getGameTime());
                } else {
                    entity.sendChatMessage(player, "interaction.procreate.fail.toosoon");
                }
                return true;
            }
            case "divorcePapers" -> {
                player.getInventory().add(new ItemStack(ItemsMCA.DIVORCE_PAPERS));
                return true;
            }
            case "divorceConfirm" -> {
                var relationships = entity.getRelationships();
                PlayerSaveData playerData = PlayerSaveData.get(player);
                if (relationships.getPartnerUUID().filter(player.getUUID()::equals).isEmpty()
                        || playerData.getPartnerUUID().filter(entity.getUUID()::equals).isEmpty()) {
                    return false;
                }

                var inventory = player.getInventory();
                int papersUsed = net.minecraft.world.ContainerHelper.clearOrCountMatchingItems(inventory,
                        stack -> stack.is(ItemsMCA.DIVORCE_PAPERS), 1, false);
                if (papersUsed == 1) {
                    inventory.setChanged();
                    entity.sendChatMessage(player, "divorcePaper");
                    memory.modHearts(-20);
                } else {
                    entity.sendChatMessage(player, "divorce");
                    memory.modHearts(-200);
                }
                entity.getVillagerBrain().modifyMoodValue(-5);
                relationships.endRelationShip(RelationshipState.SINGLE);
                return true;
            }
            case "armororder" -> {
                if (entity.getProfession() == ProfessionsMCA.GUARD || entity.getProfession() == ProfessionsMCA.ARCHER) {
                    entity.setArmorRemovedByOrder(arg.equals("off"));
                    if (entity.isUsingCombatShield()) entity.stopUsingItem();
                }
                return true;
            }
            case "elect" -> {
                com.ancientkira.mca.server.VillagerLeadership.elect(entity, player, arg);
                return true;
            }
            case "execute" -> {
                entity.setProfession(ProfessionsMCA.OUTLAW);
                return true;
            }
            case "pardon" -> {
                com.ancientkira.mca.server.RaiderSocial.redeem(entity);
                return true;
            }
            case "breakup" -> {
                if (com.ancientkira.mca.entity.interaction.Constraint.CAN_BREAKUP.test(entity, player)) {
                    var entry = entity.getRelationships().getFamilyEntry();
                    java.util.UUID partnerId = entry.partner();
                    String partnerName = partnerId != null
                            ? FamilyTree.get((ServerLevel) entity.level()).getOrEmpty(partnerId).map(FamilyTreeNode::getName).orElse("their spouse")
                            : "their spouse";
                    entity.getVillagerBrain().getMemoriesForPlayer(player).modHearts(-50);
                    entity.getVillagerBrain().modifyMoodValue(-10);
                    entity.getRelationships().endRelationShip(RelationshipState.SINGLE);
                    if (partnerId != null) {
                        entity.getVillagerBrain().getMemoriesForEntity(partnerId).modHearts(-50);
                        Entity spouseEntity = ((ServerLevel) entity.level()).getEntity(partnerId);
                        if (spouseEntity instanceof VillagerEntityMCA spouse) {
                            spouse.getVillagerBrain().getMemoriesForPlayer(player).modHearts(-50);
                            spouse.getVillagerBrain().getMemoriesForEntity(entity.getUUID()).modHearts(-50);
                            spouse.getVillagerBrain().modifyMoodValue(-10);
                            spouse.getRelationships().endRelationShip(RelationshipState.SINGLE);
                        } else {
                            FamilyTree.get((ServerLevel) entity.level()).getOrEmpty(partnerId)
                                    .ifPresent(node -> node.updatePartner(null, null));
                        }
                    }
                    player.sendSystemMessage(Component.translatable("mca.breakup.success", entity.getName(), partnerName));
                }
                return true;
            }
            case "stay_in_village" -> {
                var destination=com.ancientkira.mca.server.world.data.VillageManager.get(player.level()).findNearestVillage(player);
                if(destination.isEmpty() || !destination.get().hasSpace())return true;
                boolean guest=entity.getProfession()==ProfessionsMCA.ADVENTURER || entity.getProfession()==ProfessionsMCA.WANDERING_TRADER
                        || ProfessionsMCA.isRaider(entity.getProfession());
                entity.getResidency().leaveHome();
                entity.releasePoi(MemoryModuleType.HOME);entity.getBrain().eraseMemory(MemoryModuleType.HOME);
                entity.releasePoi(MemoryModuleType.JOB_SITE);entity.getBrain().eraseMemory(MemoryModuleType.JOB_SITE);
                entity.getResidency().joinVillage(destination.get());
                if(ProfessionsMCA.isRaider(entity.getProfession()))com.ancientkira.mca.server.RaiderSocial.redeem(entity);
                else if(guest)entity.setProfession(BuiltInRegistries.VILLAGER_PROFESSION.getOrThrow(VillagerProfession.NONE).value());
                entity.setDespawnDelay(0);
                return true;
            }
            case "hire_short" -> {
                payEmeralds(player, 5);
                entity.makeMercenary();
                entity.setDespawnDelay(24000 * 3);
                return true;
            }
            case "hire_long" -> {
                payEmeralds(player, 10);
                entity.makeMercenary();
                entity.setDespawnDelay(24000 * 7);
                return true;
            }
            case "infected" -> {
                entity.setInfected(!entity.isInfected());
                return true;
            }
            case "stopworking" -> {
                entity.getVillagerBrain().abandonJob();
                return true;
            }
            case "armor" -> {
                entity.getVillagerBrain().setArmorWear(!entity.getVillagerBrain().getArmorWear());
                if (entity.getVillagerBrain().getArmorWear()) {
                    entity.sendChatMessage(player, "armor.enabled");
                } else {
                    entity.sendChatMessage(player, "armor.disabled");
                }
                return true;
            }
            case "profession" -> {
                switch (arg) {
                    case "none" -> {
                        entity.setProfession(BuiltInRegistries.VILLAGER_PROFESSION.getOrThrow(VillagerProfession.NONE).value());
                        entity.sendChatMessage(player, "profession.set.none");
                    }
                    case "firefighter" -> {
                        entity.setProfession(ProfessionsMCA.FIREFIGHTER);
                        entity.sendChatMessage(player, "profession.set.firefighter");
                    }
                    case "guard" -> {

                        entity.setProfession(ProfessionsMCA.GUARD);
                        entity.sendChatMessage(player, "profession.set.guard");
                    }
                    case "archer" -> {
                        entity.setProfession(ProfessionsMCA.ARCHER);
                        entity.sendChatMessage(player, "profession.set.archer");
                    }
                }
                return true;
            }
            case "apologize" -> {
                Vec3 pos = entity.position();
                entity.level().getEntitiesOfClass(VillagerEntityMCA.class, new AABB(pos, pos).inflate(32)).forEach(v -> {
                    if (entity.distanceToSqr(v) <= (v.getTarget() == null ? 1024 : 64)) {
                        v.pardonPlayers(99);
                    }
                });
            }
            case "location" -> {
                if (!Config.getInstance().structuresInRumors.isEmpty()) {
                    //choose a random arg from the default pool
                    if (arg.isEmpty()) {
                        arg = Config.getInstance().structuresInRumors.get(entity.getRandom().nextInt(Config.getInstance().structuresInRumors.size()));
                    }

                    //slightly randomly the search center
                    ServerLevel world = (ServerLevel) entity.level();
                    String finalArg = arg;
                    MCA.executorService.execute(() -> {
                        Identifier identifier = Identifier.parse(finalArg);
                        BlockPos pos = RandomPos.generateRandomDirection(entity.getRandom(), 1024, 0).offset(entity.blockPosition());
                        Optional<BlockPos> position = WorldUtils.getClosestStructurePosition(world, pos, identifier, 64);
                        if (position.isPresent()) {
                            String posString = position.get().getX() + "," + position.get().getY() + "," + position.get().getZ();
                            entity.sendChatMessage(player, "dialogue.location." + identifier.getPath(), posString);
                        } else {
                            entity.sendChatMessage(player, "dialogue.location.forgot");
                        }
                    });
                } else {
                    entity.sendChatMessage(player, "dialogue.location.forgot");
                }
            }
            case "slap" -> player.hurt(player.level().damageSources().cramming(), 1.0f);
        }

        return super.handle(player, command);
    }

    private void payEmeralds(ServerPlayer player, int emeralds) {
        Inventory inventory = player.getInventory();
        for (int j = 0; j < inventory.getContainerSize(); ++j) {
            ItemStack itemStack = inventory.getItem(j);
            if (itemStack.getItem().equals(Items.EMERALD)) {
                int c = Math.min(itemStack.getCount(), emeralds);
                itemStack.shrink(c);
                emeralds -= c;
                if (emeralds <= 0) {
                    return;
                }
            }
        }
    }

    public static boolean hasCushionSupport() {
        if (com.ancientkira.mca.MCA.platformHelper.isModLoaded("drops_backport")) return true;
        for (var key : net.minecraft.core.registries.BuiltInRegistries.ENTITY_TYPE.keySet()) {
            if ("cushion".equals(key.getPath()) || "minecraft:cushion".equals(key.toString())) return true;
        }
        String ver = net.minecraft.SharedConstants.getCurrentVersion().name();
        return ver != null && ver.startsWith("26.3");
    }

    private static boolean isCushionEntity(Entity e) {
        String path = net.minecraft.core.registries.BuiltInRegistries.ENTITY_TYPE.getKey(e.getType()).getPath();
        return "cushion".equals(path) || path.endsWith("_cushion") || path.contains("cushion");
    }

    private boolean handlePickUp(ServerPlayer player) {
        if (!canPickUp()) {
            return true;
        }

        if (player.getPassengers().size() >= 3) {
            player.getPassengers().getFirst().stopRiding();
        }

        if (entity.isPassenger()) {
            entity.stopRiding();
        } else {
            entity.startRiding(player, true, true);
        }

        player.connection.send(new ClientboundSetPassengersPacket(player));
        return false;
    }

    private boolean canPickUp() {
        AgeState ageState = entity.getAgeState();
        return ageState == AgeState.BABY || ageState == AgeState.TODDLER || ageState == AgeState.CHILD;
    }
}
