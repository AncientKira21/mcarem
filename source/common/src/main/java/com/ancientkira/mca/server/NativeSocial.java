package com.ancientkira.mca.server;

import java.util.*;
import com.ancientkira.mca.entity.*;
import com.ancientkira.mca.entity.ai.relationship.Gender;
import com.ancientkira.mca.resources.Names;
import com.ancientkira.mca.registry.ProfessionsMCA;
import com.ancientkira.mca.util.WorldUtils;
import net.minecraft.world.entity.*;
import net.minecraft.world.entity.npc.villager.Villager;
import net.minecraft.world.entity.animal.golem.IronGolem;
import net.minecraft.world.entity.raid.Raider;
import net.minecraft.server.level.*;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.ai.control.MoveControl;
import net.minecraft.world.entity.ai.memory.MemoryModuleType;
import net.minecraft.world.entity.npc.wanderingtrader.WanderingTrader;
import net.minecraft.world.entity.monster.piglin.Piglin;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.trading.Merchant;
import net.minecraft.world.level.pathfinder.Path;
import net.minecraft.world.level.saveddata.SavedData;

/** Social profiles preserve native entities and use MCA's existing dialogue engine. */
public final class NativeSocial extends SavedData {
    private static final String PIGLIN_ADULT_AT = "mca_piglin_adult_at:";
    public static final int MAX_NATIVE_CHILD_AGE = 24000;

    private static final Map<Mob, NativeOrder> ORDERS = new com.google.common.collect.MapMaker().weakKeys().makeMap();

    private record NativeOrder(UUID player, boolean stay) {}

    private static final Map<Mob, Conversation> CONVERSATIONS = new com.google.common.collect.MapMaker().weakKeys().makeMap();

    private static final class Conversation {
        private final ServerPlayer player;
        private final VillagerEntityMCA profile;
        private long nextPath;
        private Path approach;

        private Conversation(ServerPlayer player, VillagerEntityMCA profile) {
            this.player = player;
            this.profile = profile;
        }
    }

    private final Map<UUID,CompoundTag> profiles=new HashMap<>();
    private final Map<Mob,VillagerEntityMCA> live=new WeakHashMap<>();
    private NativeSocial(ServerLevel level) {}
    private NativeSocial(ServerLevel level,CompoundTag data) {
        for(String id:data.keySet())try{profiles.put(UUID.fromString(id),data.getCompoundOrEmpty(id));}catch(IllegalArgumentException ignored){}
    }
    public static NativeSocial get(ServerLevel level){return WorldUtils.loadData(level,(tag,provider)->new NativeSocial(level,tag),NativeSocial::new,"mca_native_social");}
    public CompoundTag save(CompoundTag data,HolderLookup.Provider provider){profiles.forEach((id,tag)->data.put(id.toString(),tag));return data;}
    public static boolean supported(Entity entity){return !(entity instanceof VillagerLike<?>) && (entity instanceof LivingEntity living && OverworldPiglins.resident(living) || entity instanceof Villager || entity instanceof Raider || entity instanceof IronGolem || entity instanceof net.minecraft.world.entity.npc.wanderingtrader.WanderingTrader);}
    public static boolean supportsEditor(Entity entity) {
        return supported(entity) && (entity instanceof Villager || entity instanceof IronGolem
                || entity instanceof LivingEntity living && OverworldPiglins.resident(living));
    }

    private static boolean canEdit(ServerPlayer player, Mob mob) {
        return supportsEditor(mob) && mob.isAlive() && player.distanceToSqr(mob) <= 64
                && (player.getMainHandItem().is(com.ancientkira.mca.registry.ItemsMCA.VILLAGER_EDITOR)
                || player.getOffhandItem().is(com.ancientkira.mca.registry.ItemsMCA.VILLAGER_EDITOR));
    }

    public static CompoundTag editorData(ServerPlayer player, Mob mob) {
        if (!canEdit(player, mob)) return null;
        var profile = resolve(player, mob.getUUID());
        if (profile == null) return null;
        profile.getVillagerBrain().getMemoriesForPlayer(player);
        var data = com.ancientkira.mca.network.c2s.GetVillagerRequest.getVillagerData(profile);
        if (data == null) data = new CompoundTag();
        String currentName = com.ancientkira.mca.server.world.data.FamilyTree.get(player.level())
                .getOrCreate(mob.getUUID(), mob.getName().getString(), profile.getGenetics().getGender()).getName();
        int currentAge = age(mob);
        data.putInt("Age", currentAge);
        data.putString("NativeName", currentName);
        data.putInt("NativeAge", currentAge);
        data.putInt("NativeHearts", profile.getVillagerBrain().getMemoriesForPlayer(player).getHearts());
        data.putInt("NativeMood", profile.getVillagerBrain().getMoodValue());
        if (mob instanceof Villager villager) {
            data.putString("NativeProfession", BuiltInRegistries.VILLAGER_PROFESSION.getKey(
                    villager.getVillagerData().profession().value()).toString());
        }
        return data;
    }

    public static void edit(ServerPlayer player, Entity entity, CompoundTag data) {
        if (!(entity instanceof Mob mob) || !canEdit(player, mob)) return;
        var profile = resolve(player, mob.getUUID());
        if (profile != null) {
            CompoundTag serverData = com.ancientkira.mca.network.c2s.GetVillagerRequest.getVillagerData(profile);
            if (serverData != null) {
                CompoundTag merged = com.ancientkira.mca.network.c2s.VillagerEditorSyncRequest.mergeAllowedEditorPatch(serverData, data);
                profile.syncFromEditor(merged);
                var mca = com.ancientkira.mca.util.NbtHelper.getCompoundOrSelf(merged, VillagerEntityMCA.MCA_DATA_KEY);
                if (mca.contains("FirstName") && !mca.getStringOr("FirstName", "").isBlank()) {
                    String prev = mob.getName().getString();
                    String requested = VillagerLike.parseCustomName(profile.registryAccess(), merged).map(Component::getString).orElse(prev);
                    var parts = com.ancientkira.mca.entity.NameParts.resolve(requested,
                            mca.getStringOr("FirstName", ""), mca.getStringOr("LastName", ""));
                    boolean disabled = mca.getBooleanOr("SurnameDisabled", false);
                    String first = disabled ? requested : parts.first();
                    String last = disabled ? " " : parts.last();
                    com.ancientkira.mca.entity.FamilyNames.setParts(profile, first, last);
                    editName(player, mob, com.ancientkira.mca.entity.FamilyNames.fullName(first, last));
                } else {
                    VillagerLike.parseCustomName(profile.registryAccess(), data).map(Component::getString)
                            .ifPresent(n -> editName(player, mob, n));
                }
            }
            data.getInt("EditorHearts").ifPresent(value -> profile.getVillagerBrain().getMemoriesForPlayer(player).setEditedHearts(value));
            data.getInt("EditorMood").ifPresent(value -> FamilyEmotions.overrideMood(profile, Math.clamp(value, -15, 15)));
            data.getInt("NativeHearts").ifPresent(value -> profile.getVillagerBrain().getMemoriesForPlayer(player).setEditedHearts(value));
            data.getInt("NativeMood").ifPresent(value -> FamilyEmotions.overrideMood(profile, Math.clamp(value, -15, 15)));
        }
        data.getString("NativeName").ifPresent(name -> editName(player, mob, name));
        if (!(mob instanceof IronGolem)) {
            if (data.contains("NativeAge")) {
                data.getInt("NativeAge").ifPresent(value -> setAge(mob, value));
            } else if (data.contains("Age")) {
                data.getInt("Age").ifPresent(value -> setAge(mob, value));
            }
        }
        if (mob instanceof Villager villager) {
            Optional<String> requestedProf = data.getString("NativeProfession").or(() -> data.getString("profession"));
            requestedProf.map(Identifier::tryParse)
                    .flatMap(BuiltInRegistries.VILLAGER_PROFESSION::get)
                    .filter(holder -> !ProfessionsMCA.isRaider(holder.value()))
                    .ifPresent(holder -> {
                        if (!villager.getVillagerData().profession().equals(holder)) {
                            villager.releasePoi(MemoryModuleType.JOB_SITE);
                            villager.getBrain().eraseMemory(MemoryModuleType.JOB_SITE);
                            villager.setVillagerData(villager.getVillagerData().withProfession(holder));
                        }
                        if (profile != null) {
                            profile.setProfession(holder.value());
                        }
                    });
        }
        if (profile != null) {
            persist(player, profile);
            CompoundTag fresh = editorData(player, mob);
            if (fresh != null) {
                com.ancientkira.mca.network.Network.sendToPlayer(new com.ancientkira.mca.network.s2c.GetVillagerResponse(fresh), player);
            }
        }
    }

    public static int age(Mob mob) {
        if (mob instanceof AgeableMob ageable) return ageable.getAge();
        if (mob instanceof Piglin piglin && piglin.isBaby() && mob.level() instanceof ServerLevel world) {
            return (int) Math.clamp(world.getServer().overworld().getGameTime() - adultAt(piglin)
                    .orElse(world.getServer().overworld().getGameTime() + MAX_NATIVE_CHILD_AGE), -MAX_NATIVE_CHILD_AGE, 0);
        }
        return 0;
    }

    private static OptionalLong adultAt(Piglin piglin) {
        return piglin.entityTags().stream().filter(tag -> tag.startsWith(PIGLIN_ADULT_AT))
                .map(tag -> tag.substring(PIGLIN_ADULT_AT.length())).filter(value -> value.matches("[0-9]{1,18}"))
                .mapToLong(Long::parseLong).findFirst();
    }

    public static void setAge(Mob mob, int requestedAge) {
        int age = Math.clamp(requestedAge, -MAX_NATIVE_CHILD_AGE, 0);
        if (mob instanceof AgeableMob ageable) ageable.setAge(age);
        else if (mob instanceof Piglin piglin && mob.level() instanceof ServerLevel world) {
            for (String tag : List.copyOf(piglin.entityTags())) {
                if (tag.startsWith(PIGLIN_ADULT_AT)) piglin.removeTag(tag);
            }
            piglin.setBaby(age < 0);
            if (age < 0) piglin.addTag(PIGLIN_ADULT_AT + (world.getServer().overworld().getGameTime() - age));
        }
    }

    public static void tickAge(Mob mob) {
        if (mob instanceof Piglin piglin && piglin.isBaby() && mob.tickCount % 20 == 0
                && mob.level() instanceof ServerLevel && age(mob) == 0) {
            setAge(mob, 0);
        }
    }

    private static void editName(ServerPlayer player, Mob mob, String name) {
        String clean = net.minecraft.util.StringUtil.filterText(name).strip();
        if (clean.isEmpty() || clean.length() > 64) return;
        Gender gender = (mob.getUUID().getLeastSignificantBits() & 1) == 0 ? Gender.MALE : Gender.FEMALE;
        com.ancientkira.mca.server.world.data.FamilyTree.get(player.level())
                .getOrCreate(mob.getUUID(), clean, gender).setName(clean);
        mob.addTag("mca_native_edited_name");
        mob.setCustomName(Component.literal(clean));
        if (OverworldPiglins.resident(mob)) name(mob);
        mob.setPersistenceRequired();
    }

    public static void name(Mob mob) {
        boolean piglin = OverworldPiglins.resident(mob);
        boolean edited = mob.entityTags().contains("mca_native_edited_name");
        if (!supported(mob) || edited && !piglin || !(mob.level() instanceof ServerLevel world)) return;

        Gender gender = (mob.getUUID().getLeastSignificantBits() & 1) == 0 ? Gender.MALE : Gender.FEMALE;
        var tree = com.ancientkira.mca.server.world.data.FamilyTree.get(world);
        var entry = tree.getOrEmpty(mob.getUUID()).orElseGet(() -> tree.getOrCreate(mob.getUUID(),
                mob.hasCustomName() ? mob.getCustomName().getString() : Names.pickCitizenName(gender, mob), gender));
        String full = entry.getName();
        if (!edited && !entry.isSurnameDisabled() && FamilyNames.lastName(full).isBlank()) {
            full = FamilyNames.generated(full, mob.getUUID());
            entry.setName(full);
        }

        var display = Component.literal(piglin ? full : FamilyNames.firstName(full));
        NativeOrder order = ORDERS.get(mob);
        if (piglin && order != null) {
            display.append(" (").append(Component.translatable(
                    order.stay() ? "gui.label.staying" : "gui.label.following")).append(")");
        }
        if (!display.equals(mob.getCustomName())) mob.setCustomName(display);
    }
    public static VillagerEntityMCA resolve(ServerPlayer player,UUID id) {
        Entity entity=player.level().getEntity(id);
        if(entity instanceof VillagerEntityMCA person)return person;
        if(!(entity instanceof Mob mob) || !supported(mob) || !mob.isAlive() || player.distanceToSqr(mob)>64)return null;
        name(mob);var manager=get(player.level());
        VillagerEntityMCA proxy=manager.live.computeIfAbsent(mob,nativeMob->{
            var profile=VillagerFactory.newVillager(player.level()).withUUID(id).withName(nativeMob.getName().getString())
                    .withGender((id.getLeastSignificantBits()&1)==0?Gender.MALE:Gender.FEMALE)
                    .withAge(age(nativeMob)).withPosition(nativeMob).build();
            CompoundTag saved = manager.profiles.get(id);
            if (saved != null) {
                profile.getTypeDataManager().load(profile, saved);
                com.ancientkira.mca.util.InventoryUtils.readFromNBT(profile.registryAccess(), profile.getInventory(), saved);
            }
            if(nativeMob instanceof Villager villager)profile.setVillagerData(villager.getVillagerData());
            else if(nativeMob instanceof Raider raider && SpawnQueue.raiderProfession(raider)!=null)profile.setProfession(SpawnQueue.raiderProfession(raider));
            else if(nativeMob instanceof IronGolem)profile.setProfession(ProfessionsMCA.GUARD);
            return profile;
        });
        if (OverworldPiglins.resident(mob)) {
            if (mob instanceof net.minecraft.world.entity.monster.piglin.PiglinBrute) {
                proxy.setProfession(ProfessionsMCA.GUARD);
            } else {
                boolean crossbow = mob.getMainHandItem().is(net.minecraft.world.item.Items.CROSSBOW)
                        || mob.getOffhandItem().is(net.minecraft.world.item.Items.CROSSBOW);
                proxy.setProfession(crossbow ? ProfessionsMCA.ARCHER : ProfessionsMCA.GUARD);
            }
        }
        proxy.setAge(age(mob));
        proxy.setId(mob.getId());proxy.snapTo(mob.getX(),mob.getY(),mob.getZ());proxy.setCustomName(Component.literal(com.ancientkira.mca.server.world.data.FamilyTree.get(player.level()).getOrCreate(id,mob.getName().getString(),proxy.getGenetics().getGender()).getName()));
        return proxy;
    }
    public static void persist(ServerPlayer player,VillagerEntityMCA proxy) {
        if(proxy==null || player.level().getEntity(proxy.getUUID())==proxy)return;
        var manager=get(player.level());CompoundTag data=new CompoundTag();proxy.getTypeDataManager().save(proxy,data);
        com.ancientkira.mca.util.InventoryUtils.saveToNBT(proxy.registryAccess(), proxy.getInventory(), data);
        manager.profiles.put(proxy.getUUID(),data);manager.setDirty();
    }
    public static net.minecraft.world.SimpleContainer giftInventory(VillagerEntityMCA profile) {
        if (profile.level() instanceof ServerLevel world) {
            Entity real = world.getEntity(profile.getUUID());
            if (real instanceof Villager villager && real != profile) return villager.getInventory();
            if (real instanceof Piglin piglin) return piglin.getInventory();
        }
        return profile.getInventory();
    }

    public static void handleCommand(ServerPlayer player, Mob mob, String command) {
        if (command.equals("trade")) {
            trade(player, mob);
            return;
        }
        Conversation conversation = CONVERSATIONS.get(mob);
        if (conversation == null || conversation.player != player || !mob.isAlive()
                || player.distanceToSqr(mob) > 64) return;
        switch (command) {
            case "gift" -> {
                if (!OverworldPiglins.interact(mob, player, InteractionHand.MAIN_HAND)) {
                    var profile = conversation.profile;
                    profile.getRelationships().giveGift(player, profile.getVillagerBrain().getMemoriesForPlayer(player));
                    persist(player, profile);
                }
            }
            case "follow" -> ORDERS.put(mob, new NativeOrder(player.getUUID(), false));
            case "stay" -> ORDERS.put(mob, new NativeOrder(player.getUUID(), true));
            case "move" -> ORDERS.remove(mob);
            case "sethome" -> setHome(player, mob);
            default -> { return; }
        }
        if (OverworldPiglins.resident(mob)) name(mob);
        close(player, mob);
        com.ancientkira.mca.network.Network.sendToPlayer(new com.ancientkira.mca.network.s2c.OpenGuiRequest(
                com.ancientkira.mca.network.s2c.OpenGuiRequest.Type.CLOSE, mob), player);
    }

    public static boolean setHome(ServerPlayer player, Mob mob) {
        if (mob instanceof Piglin piglin && OverworldPiglins.resident(piglin)) {
            return OverworldPiglins.setHome(player, piglin);
        } else if (mob instanceof Villager villager) {
            return setVillagerHome(player, villager);
        }
        return false;
    }

    private static boolean setVillagerHome(ServerPlayer player, Villager villager) {
        if (!(villager.level() instanceof ServerLevel world)) return false;
        var poiManager = world.getPoiManager();
        var previousHome = villager.getBrain().getMemoryInternal(MemoryModuleType.HOME).orElse(null);
        var claimed = poiManager.take(
                poi -> poi.is(net.minecraft.world.entity.ai.village.poi.PoiTypes.HOME),
                (poi, pos) -> PiglinSleep.freeBed(world, pos) && !com.ancientkira.mca.server.world.data.PlayerBedClaims.isBedOwnedByOther(world, pos, villager.getUUID()) && com.ancientkira.mca.server.world.data.VillageManager.get(world).findNearestVillage(pos, 64)
                        .flatMap(v -> v.getBuildingAt(pos))
                        .filter(b -> b.getBuildingType().noBeds() || "inn".equals(b.getBuildingType().name()) || "infirmary".equals(b.getBuildingType().name()) || "prison".equals(b.getBuildingType().name()))
                        .isEmpty(),
                player.blockPosition(),
                8
        );
        if (claimed.isEmpty()) {
            player.sendSystemMessage(Component.translatable("interaction.sethome.bedfail"));
            return false;
        }
        net.minecraft.core.BlockPos newHome = claimed.get();
        if (previousHome != null && (!previousHome.dimension().equals(world.dimension()) || !previousHome.pos().equals(newHome))) {
            villager.releasePoi(MemoryModuleType.HOME);
        }
        villager.getBrain().eraseMemory(MemoryModuleType.HOME);
        villager.getBrain().setMemory(MemoryModuleType.HOME, net.minecraft.core.GlobalPos.of(world.dimension(), newHome));
        world.playSound(null, player.getX(), player.getY(), player.getZ(),
                net.minecraft.sounds.SoundEvents.PLAYER_LEVELUP, net.minecraft.sounds.SoundSource.PLAYERS, 0.5F, 1.2F);
        player.sendSystemMessage(Component.translatable("interaction.sethome.success"));
        return true;
    }

    private static boolean canTrade(Mob mob) {
        return (mob instanceof Villager || mob instanceof WanderingTrader)
                && mob instanceof Merchant merchant && !mob.isBaby() && !merchant.getOffers().isEmpty();
    }

    public static void trade(ServerPlayer player, Mob mob) {
        Conversation conversation = CONVERSATIONS.get(mob);
        if (conversation == null || conversation.player != player || player.distanceToSqr(mob) > 64 || !canTrade(mob)) return;
        close(player, mob);
        if (mob instanceof Villager villager) villager.mobInteract(player, InteractionHand.MAIN_HAND);
        else if (mob instanceof WanderingTrader trader) trader.mobInteract(player, InteractionHand.MAIN_HAND);
    }

    public static void close(ServerPlayer player, Mob mob) {
        Conversation conversation = CONVERSATIONS.get(mob);
        if (conversation == null || conversation.player != player || !CONVERSATIONS.remove(mob, conversation)) return;
        if (mob.getNavigation().getPath() == conversation.approach) mob.getNavigation().stop();
        conversation.profile.getInteractions().stopInteracting(false);
    }

    public static boolean hasMovementOrConversation(Mob mob) {
        return ORDERS.containsKey(mob) || CONVERSATIONS.containsKey(mob);
    }

    public static void tickConversation(Mob mob) {
        Conversation conversation = CONVERSATIONS.get(mob);
        if (conversation == null) {
            NativeOrder order = ORDERS.get(mob);
            if (order == null || mob.isSleeping() || mob.isPassenger() || mob.getTarget() != null
                    || mob.getBrain().hasMemoryValue(MemoryModuleType.ATTACK_TARGET)
                    || !(mob.level() instanceof ServerLevel world)) return;
            if (order.stay()) {
                holdPosition(mob);
            } else if (world.getEntity(order.player()) instanceof ServerPlayer owner && owner.isAlive()) {
                double distance = mob.distanceToSqr(owner);
                if (distance <= 4) holdPosition(mob);
                else if (distance <= 32 * 32 && mob.tickCount % 10 == 0) mob.getNavigation().moveTo(owner, 0.65);
            }
            return;
        }
        ServerPlayer player = conversation.player;
        conversation.profile.setPos(mob.position());
        if (conversation.profile.getInteractions().getInteractingPlayer().orElse(null) != player
                || !mob.isAlive() || mob.isSleeping() || mob.isPassenger() || mob.getTarget() != null
                || mob.getBrain().hasMemoryValue(MemoryModuleType.ATTACK_TARGET)) {
            close(player, mob);
            return;
        }

        mob.getLookControl().setLookAt(player, 30, 30);
        if (mob.distanceToSqr(player) <= 4) {
            holdPosition(mob);
        } else if (mob.getNavigation().getPath() != conversation.approach
                || mob.level().getGameTime() >= conversation.nextPath) {
            conversation.nextPath = mob.level().getGameTime() + 10;
            mob.getNavigation().moveTo(player, 0.65);
            conversation.approach = mob.getNavigation().getPath();
        }
    }

    private static void holdPosition(Mob mob) {
        mob.getNavigation().stop();
        MoveControl move = mob.getMoveControl();
        move.setWantedPosition(mob.getX(), mob.getY(), mob.getZ(), 0);
        mob.setZza(0);
        mob.setXxa(0);
    }

    public static boolean open(ServerPlayer player,Mob mob) {
        VillagerEntityMCA proxy=resolve(player,mob.getUUID());if(proxy==null)return false;
        Conversation previous = CONVERSATIONS.get(mob);
        if (previous != null) close(previous.player, mob);
        proxy.getInteractions().beginConversation(player);
        mob.getNavigation().stop();
        mob.getBrain().eraseMemory(MemoryModuleType.WALK_TARGET);
        CONVERSATIONS.put(mob, new Conversation(player, proxy));
        CompoundTag data=new CompoundTag();proxy.getTypeDataManager().save(proxy,data);
        data.putString("NativeName", proxy.getName().getString());
        data.putBoolean("NativeCanTrade", canTrade(mob));
        data.putInt("NativeAge",proxy.getAge());
        data.putString("NativeProfession",net.minecraft.core.registries.BuiltInRegistries.VILLAGER_PROFESSION.getKey(proxy.getProfession()).toString());
        com.ancientkira.mca.network.Network.sendToPlayer(new com.ancientkira.mca.network.s2c.OpenNativeSocial(mob.getId(),data),player);
        persist(player,proxy);return true;
    }
}
