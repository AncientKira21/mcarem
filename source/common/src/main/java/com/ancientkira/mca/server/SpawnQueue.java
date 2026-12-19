package com.ancientkira.mca.server;

import com.ancientkira.mca.Config;
import com.ancientkira.mca.ducks.ConversionCandidate;
import com.ancientkira.mca.ducks.IVillagerEntity;
import com.ancientkira.mca.entity.VillagerEntityMCA;
import com.ancientkira.mca.entity.VillagerFactory;
import com.ancientkira.mca.entity.ZombieVillagerEntityMCA;
import com.ancientkira.mca.entity.ZombieVillagerFactory;
import com.ancientkira.mca.entity.ai.relationship.AgeState;
import com.ancientkira.mca.entity.ai.relationship.Gender;
import com.ancientkira.mca.server.world.data.FamilyTree;
import com.ancientkira.mca.server.world.data.Nationality;
import com.ancientkira.mca.util.WorldUtils;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.PathfinderMob;
import net.minecraft.world.entity.ai.memory.MemoryModuleType;
import net.minecraft.world.entity.monster.zombie.Zombie;
import net.minecraft.world.entity.monster.zombie.ZombieVillager;
import net.minecraft.world.entity.npc.villager.Villager;
import net.minecraft.world.entity.npc.villager.VillagerProfession;
import net.minecraft.world.entity.npc.villager.VillagerType;

import java.util.EnumMap;
import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.WeakHashMap;
import java.util.concurrent.ConcurrentLinkedQueue;

public final class SpawnQueue {
    private static final SpawnQueue INSTANCE = new SpawnQueue();
    private enum Kind { VILLAGER, ZOMBIE_VILLAGER, ZOMBIE, RAIDER }

    private final ConcurrentLinkedQueue<net.minecraft.world.entity.raid.Raider> raiderSpawnQueue = new ConcurrentLinkedQueue<>();
    private final ConcurrentLinkedQueue<net.minecraft.world.entity.npc.wanderingtrader.WanderingTrader> traderSpawnQueue = new ConcurrentLinkedQueue<>();
    private static final String NATIVE_VILLAGE_RESIDENT = "mca_native_village_resident";
    private final ConcurrentLinkedQueue<Villager> piglinSpawnQueue = new ConcurrentLinkedQueue<>();
    // Only the owning server thread schedules/drains UUIDs. Values do not retain levels or entities.
    // Generation workers only mark their own source mob; vanilla persists that mark with the entity.
    private final Map<ServerLevel, EnumMap<Kind, LinkedHashSet<UUID>>> ready = new WeakHashMap<>();

    public static SpawnQueue getInstance() {
        return INSTANCE;
    }

    public boolean isQueuedRaider(Entity entity) {
        return entity instanceof net.minecraft.world.entity.raid.Raider raider
                && raiderSpawnQueue.contains(raider);
    }

    public static boolean shouldGetConverted(Entity entity) {
        if (Config.getInstance().fractionOfVanillaVillages <= 0) {
            return true;
        }
        int i = Nationality.get((ServerLevel) entity.level()).getRegionId(entity.blockPosition());
        return Math.floorMod(i, 100) >= Config.getInstance().fractionOfVanillaVillages * 100.0;
    }

    public void prepare(Entity entity) {
        if (!(entity.level() instanceof ServerLevel)) return;
        var config = Config.getInstance();
        if (config.villagerDimensionBlacklist.contains(entity.level().dimension().identifier().toString())) return;

        if (entity.getClass() == net.minecraft.world.entity.npc.wanderingtrader.WanderingTrader.class
                && config.overwriteOriginalWanderingTraders) {
            var trader = (net.minecraft.world.entity.npc.wanderingtrader.WanderingTrader) entity;
            if (!traderSpawnQueue.contains(trader)) traderSpawnQueue.add(trader);
            return;
        }
        if (entity instanceof net.minecraft.world.entity.raid.Raider raider
                && raiderProfession(raider) != null) {
            EntitySpawnReason raiderReason = entity instanceof IVillagerEntity source ? source.mca$getSpawnReason() : EntitySpawnReason.NATURAL;
            ((ConversionCandidate) raider).mca$requestConversion(raiderReason, false);
            return;
        }

        if (!(entity instanceof Villager || entity instanceof Zombie)) return;
        if (entity instanceof VillagerEntityMCA || entity instanceof ZombieVillagerEntityMCA) return;

        EntitySpawnReason reason = entity instanceof IVillagerEntity source ? source.mca$getSpawnReason() : EntitySpawnReason.NATURAL;
        if (entity instanceof IVillagerEntity && !handlesSpawnReason(reason)) return;

        boolean eligible;
        if (entity instanceof Villager villager) {
            if (entity.entityTags().contains(NATIVE_VILLAGE_RESIDENT) || piglinSpawnQueue.contains(villager)) return;
            eligible = config.overwriteOriginalVillagers
                    && (entity.getClass() == Villager.class
                    || config.moddedVillagerWhitelist.contains(BuiltInRegistries.ENTITY_TYPE.getKey(entity.getType()).toString()))
                    && config.villagerTagBlacklist.stream().noneMatch(entity.entityTags()::contains);
            if (eligible && entity.getClass() == Villager.class && OverworldPiglins.usesVillageRules(entity.level())
                    && ((IVillagerEntity) villager).mca$isVillageSpawn()) {
                float roll = villager.getRandom().nextFloat();
                float piglinChance = Math.clamp(config.villagePiglinChance, 0, 1);
                float vanillaChance = Math.clamp(config.villageVanillaVillagerChance, 0, 1);
                if (roll < piglinChance) {
                    piglinSpawnQueue.add(villager);
                    return;
                }
                if (roll < piglinChance + vanillaChance) {
                    villager.addTag(NATIVE_VILLAGE_RESIDENT);
                    return;
                }
            }
        } else if (entity instanceof ZombieVillager) {
            eligible = config.overwriteOriginalZombieVillagers
                    && (entity.getClass() == ZombieVillager.class
                    || config.moddedZombieVillagerWhitelist.contains(BuiltInRegistries.ENTITY_TYPE.getKey(entity.getType()).toString()));
        } else {
            eligible = config.overwriteAllZombiesWithZombieVillagers && entity.getClass() == Zombie.class;
        }

        if (eligible) {
            ((ConversionCandidate) entity).mca$requestConversion(reason, false);
        }
    }

    public void convert(Villager source) {
        if (!(source.level() instanceof ServerLevel) || !source.isAlive() || source.level().getEntity(source.getUUID()) != source) return;
        ((ConversionCandidate) source).mca$requestConversion(((IVillagerEntity) source).mca$getSpawnReason(), true);
        schedule(source);
    }

    private static Kind kind(Mob mob) {
        return mob instanceof Villager ? Kind.VILLAGER
                : mob instanceof ZombieVillager ? Kind.ZOMBIE_VILLAGER
                : mob instanceof net.minecraft.world.entity.raid.Raider ? Kind.RAIDER
                : Kind.ZOMBIE;
    }

    public void schedule(ServerLevel level, Mob mob) {
        schedule(mob);
    }

    public void schedule(Mob mob) {
        if (!(mob.level() instanceof ServerLevel level)) return;
        ready.computeIfAbsent(level, key -> new EnumMap<>(Kind.class))
                .computeIfAbsent(kind(mob), key -> new LinkedHashSet<>()).add(mob.getUUID());
    }

    public void unschedule(Mob mob) {
        var queues = ready.get(mob.level());
        if (queues == null) return;
        var queue = queues.get(kind(mob));
        if (queue != null) queue.remove(mob.getUUID());
    }

    public void tick(ServerLevel level) {
        com.ancientkira.mca.MCA.getServer().ifPresent(BulkRevival::tick);
        com.ancientkira.mca.MCA.getServer().ifPresent(server ->
                com.ancientkira.mca.server.world.data.VillagerTrackerManager.get(server.overworld()).tickRescueRequests(server));
        convertWanderingTrader();
        spawnVillagePiglin();
        net.minecraft.world.entity.raid.Raider pillager = raiderSpawnQueue.poll();
        if (pillager != null && raiderProfession(pillager) == null) {
            pillager.level().addFreshEntity(pillager);
            pillager = null;
        }
        if (pillager != null) {
            ServerLevel world = (ServerLevel) pillager.level();
            VillagerEntityMCA person = VillagerFactory.newVillager(world)
                    .withUUID(pillager.getUUID())
                    .withName(pillager.hasCustomName() ? pillager.getName().getString() : null)
                    .withAge(0).withPosition(pillager)
                    .withProfession(raiderProfession(pillager))
                    .build(EntitySpawnReason.CONVERSION);
            person.setUUID(pillager.getUUID());
            // Vanilla raiders have no MCA appearance to preserve during conversion.
            person.initialize(EntitySpawnReason.EVENT);
            person.finalizeSpawn(world, world.getCurrentDifficultyAt(person.blockPosition()), EntitySpawnReason.CONVERSION, null);
            person.setProfession(raiderProfession(pillager));
            person.setYRot(pillager.getYRot());
            person.setXRot(pillager.getXRot());
            person.setDeltaMovement(pillager.getDeltaMovement());
            person.getAttribute(net.minecraft.world.entity.ai.attributes.Attributes.MAX_HEALTH).setBaseValue(pillager.getMaxHealth());
            person.setHealth(pillager.getHealth());
            copySpawnProperties(person, pillager);
            pillager.getActiveEffects().forEach(effect -> person.addEffect(new net.minecraft.world.effect.MobEffectInstance(effect)));
            for (net.minecraft.world.entity.EquipmentSlot slot : net.minecraft.world.entity.EquipmentSlot.values()) {
                net.minecraft.world.item.ItemStack stack = pillager.getItemBySlot(slot).copy();
                person.setItemSlot(slot, stack);
                if (!stack.isEmpty()) person.getInventory().addItem(stack.copy());
            }
            if (world.addFreshEntity(person)) {
                PillagerRaids.transfer(pillager, person);
                Entity vehicle = pillager.getVehicle();
                pillager.stopRiding();
                if (vehicle != null) person.startRiding(vehicle);
                for (Entity passenger : java.util.List.copyOf(pillager.getPassengers())) passenger.startRiding(person);
                pillager.discard();
            } else {
                raiderSpawnQueue.add(pillager);
            }
        }

        var queues = ready.get(level);
        if (queues == null) return;
        for (var queue : queues.values()) {
            if (queue.isEmpty()) continue;
            // Keep the existing per-kind budget. Unloaded sources retain the mark in their own NBT.
            if (level.getEntity(queue.removeFirst()) instanceof ConversionCandidate source) source.mca$runPendingConversion();
        }
        if (queues.values().stream().allMatch(LinkedHashSet::isEmpty)) ready.remove(level);
    }

    public void attempt(Mob mob, EntitySpawnReason reason, boolean explicit) {
        if (!(mob.level() instanceof ServerLevel level) || !mob.isAlive() || level.getEntity(mob.getUUID()) != mob) return;
        if (mob instanceof net.minecraft.world.entity.raid.Raider pillager && raiderProfession(pillager) != null) {
            // Prevent infinite outpost stacking once vanilla pillagers are converted into MCA raiders.
            if (pillager.getCurrentRaid() == null && reason != EntitySpawnReason.SPAWN_ITEM_USE && reason != EntitySpawnReason.COMMAND) {
                int nearbyRaiders = level.getEntitiesOfClass(VillagerEntityMCA.class, pillager.getBoundingBox().inflate(48),
                        p -> com.ancientkira.mca.registry.ProfessionsMCA.isRaider(p.getProfession())).size();
                if (nearbyRaiders >= 6) {
                    pillager.discard();
                    return;
                }
            }
            VillagerEntityMCA person = VillagerFactory.newVillager(level)
                    .withUUID(pillager.getUUID())
                    .withName(pillager.hasCustomName() ? pillager.getName().getString() : null)
                    .withAge(0).withPosition(pillager)
                    .withProfession(raiderProfession(pillager))
                    .build(EntitySpawnReason.CONVERSION);
            person.setUUID(pillager.getUUID());
            person.initialize(EntitySpawnReason.EVENT);
            person.finalizeSpawn(level, level.getCurrentDifficultyAt(person.blockPosition()), EntitySpawnReason.CONVERSION, null);
            person.setProfession(raiderProfession(pillager));
            person.setYRot(pillager.getYRot());
            person.setXRot(pillager.getXRot());
            person.setDeltaMovement(pillager.getDeltaMovement());
            person.getAttribute(net.minecraft.world.entity.ai.attributes.Attributes.MAX_HEALTH).setBaseValue(pillager.getMaxHealth());
            person.setHealth(pillager.getHealth());
            copySpawnProperties(person, pillager);
            pillager.getActiveEffects().forEach(effect -> person.addEffect(new net.minecraft.world.effect.MobEffectInstance(effect)));
            for (net.minecraft.world.entity.EquipmentSlot slot : net.minecraft.world.entity.EquipmentSlot.values()) {
                net.minecraft.world.item.ItemStack stack = pillager.getItemBySlot(slot).copy();
                person.setItemSlot(slot, stack);
                if (!stack.isEmpty()) person.getInventory().addItem(stack.copy());
            }
            if (level.addFreshEntity(person)) {
                PillagerRaids.transfer(pillager, person);
                if (pillager.getCurrentRaid() == null) {
                    PillagerRaids.rememberOutpost(person, pillager.blockPosition());
                }
                Entity vehicle = pillager.getVehicle();
                pillager.stopRiding();
                if (vehicle != null) person.startRiding(vehicle);
                for (Entity passenger : java.util.List.copyOf(pillager.getPassengers())) passenger.startRiding(person);
                pillager.discard();
            }
            return;
        }
        PathfinderMob replacement;
        if (mob instanceof Villager source && !(mob instanceof VillagerEntityMCA)) {
            if (!explicit && !shouldGetConverted(source)) return;
            replacement = VillagerFactory.newVillager(level)
                    .withName(source.hasCustomName() ? source.getName().getString() : null)
                    .withGender(Gender.getRandom()).withAge(source.getAge()).withPosition(source)
                    .withType(source.getVillagerData().type().value())
                    .withProfession(source.getVillagerData().profession().value(), source.getVillagerData().level())
                    .build(reason);
        } else if (mob instanceof ZombieVillager source && !(mob instanceof ZombieVillagerEntityMCA)) {
            // The player has already spent the apple. Vanilla owns the timer and cure credit.
            if (source.isConverting() || Config.getInstance().fractionOfVanillaZombies >= source.getRandom().nextFloat()) return;
            replacement = ZombieVillagerFactory.newVillager(level)
                    .withName(source.hasCustomName() ? source.getName().getString() : null)
                    .withGender(Gender.getRandom()).withPosition(source).withType(source.getVillagerData().type().value())
                    .withProfession(source.getVillagerData().profession().value(), source.getVillagerData().level()).build(reason);
        } else if (mob.getClass() == Zombie.class) {
            replacement = ZombieVillagerFactory.newVillager(level)
                    .withName(mob.hasCustomName() ? mob.getName().getString() : null).withGender(Gender.getRandom())
                    .withPosition(mob)
                    .withType(BuiltInRegistries.VILLAGER_TYPE.getOrThrow(
                            VillagerType.byBiome(level.getBiome(mob.blockPosition()))).value())
                    .withProfession(BuiltInRegistries.VILLAGER_PROFESSION.getRandom(mob.getRandom()).map(Holder::value)
                            .orElseGet(() -> BuiltInRegistries.VILLAGER_PROFESSION.getOrThrow(VillagerProfession.NONE).value()))
                    .build(reason);
        } else return;

        // Keep the original if a modded villager has items beyond MCA's last slot.
        if (mob instanceof Villager original && replacement instanceof VillagerEntityMCA target
                && !target.getInventory().canCopyFrom(original.getInventory())) {
            FamilyTree.get(level).removeUnspawnedChild(target.getUUID());
            return;
        }
        if (!WorldUtils.trySpawnEntity(level, replacement, reason)) {
            if (replacement instanceof VillagerEntityMCA) FamilyTree.get(level).removeUnspawnedChild(replacement.getUUID());
            return;
        }
        copySpawnProperties(replacement, (PathfinderMob) mob);
        if (mob instanceof Villager source) {
            if (source.isSleeping()) source.stopSleeping();
            releaseVanillaVillagerPois(source, level);
        }
        mob.discard();
    }

    private void spawnVillagePiglin() {
        Villager source = piglinSpawnQueue.poll();
        if (source == null) return;
        ServerLevel world = (ServerLevel) source.level();
        boolean brute = world.getRandom().nextFloat() < 0.25F;
        Entity spawned = (brute ? EntityType.PIGLIN_BRUTE : EntityType.PIGLIN).create(world, EntitySpawnReason.STRUCTURE);
        if (spawned instanceof net.minecraft.world.entity.monster.piglin.AbstractPiglin piglin) {
            piglin.snapTo(source.getX(), source.getY(), source.getZ(), source.getYRot(), source.getXRot());
            piglin.finalizeSpawn(world, world.getCurrentDifficultyAt(source.blockPosition()), EntitySpawnReason.STRUCTURE, null);
            NativeSocial.setAge(piglin, source.getAge());
            OverworldPiglins.grantZombificationProtection(piglin);
            piglin.setPersistenceRequired();
            if (world.addFreshEntity(piglin)) {
                source.discard();
                return;
            }
        }
        source.addTag(NATIVE_VILLAGE_RESIDENT);
        world.addFreshEntity(source);
    }

    private void convertWanderingTrader() {
        var trader = traderSpawnQueue.poll();
        if (trader == null) return;
        ServerLevel world = (ServerLevel) trader.level();
        if (!Config.getInstance().overwriteOriginalWanderingTraders) {
            world.addFreshEntity(trader);
            return;
        }
        VillagerEntityMCA person = VillagerFactory.newVillager(world)
                .withUUID(trader.getUUID())
                .withName(trader.hasCustomName() ? trader.getName().getString() : null)
                .withAge(0).withPosition(trader)
                .withProfession(com.ancientkira.mca.registry.ProfessionsMCA.WANDERING_TRADER)
                .build(EntitySpawnReason.CONVERSION);
        person.initialize(EntitySpawnReason.EVENT);
        person.finalizeSpawn(world, world.getCurrentDifficultyAt(person.blockPosition()), EntitySpawnReason.CONVERSION, null);
        person.setProfession(com.ancientkira.mca.registry.ProfessionsMCA.WANDERING_TRADER);
        person.setOffers(trader.getOffers().copy());
        person.setDespawnDelay(trader.getDespawnDelay());
        person.setYRot(trader.getYRot());
        person.setXRot(trader.getXRot());
        person.setDeltaMovement(trader.getDeltaMovement());
        person.setHealth(trader.getHealth());
        copySpawnProperties(person, trader);
        trader.getActiveEffects().forEach(effect -> person.addEffect(new net.minecraft.world.effect.MobEffectInstance(effect)));
        if (world.addFreshEntity(person)) {
            person.adoptTraderLlamas(trader);
            Entity vehicle = trader.getVehicle();
            trader.stopRiding();
            if (vehicle != null) person.startRiding(vehicle);
            for (Entity passenger : java.util.List.copyOf(trader.getPassengers())) passenger.startRiding(person);
            trader.discard();
        } else traderSpawnQueue.add(trader);
    }

    private void copySpawnProperties(PathfinderMob villager, PathfinderMob entity) {
        com.ancientkira.mca.compat.SickenedCompat.transfer(entity, villager);
        if (villager instanceof VillagerEntityMCA replacement && entity instanceof Villager original) {
            replacement.getInventory().copyFrom(original.getInventory());
            // getOffers() can generate trades. Only touch the source after admission succeeds.
            replacement.setOffers(original.getOffers().copy());
            replacement.setGossips(original.getGossips().copy());
            replacement.setVillagerXp(original.getVillagerXp());
        } else if (villager instanceof ZombieVillager replacement && entity instanceof ZombieVillager original) {
            var zombieAccessor = (com.ancientkira.mca.mixin.ZombieVillagerAccessor) original;
            if (zombieAccessor.mca$getGossips() != null) replacement.setGossips(zombieAccessor.mca$getGossips().copy());
            if (zombieAccessor.mca$getTradeOffers() != null) replacement.setTradeOffers(zombieAccessor.mca$getTradeOffers().copy());
            replacement.setVillagerXp(original.getVillagerXp());
        }
        if (villager instanceof ZombieVillagerEntityMCA zombieVillager && entity instanceof Zombie zombie && zombie.isBaby()) {
            zombieVillager.setBaby(true);
            zombieVillager.setAgeState(AgeState.TODDLER);
        }
        if (entity.isPersistenceRequired()) {
            villager.setPersistenceRequired();
        }
        if (entity.isInvulnerable()) {
            villager.setInvulnerable(true);
        }
        if (entity.isNoAi()) {
            villager.setNoAi(true);
        }

        for (String tag : entity.entityTags()) {
            villager.addTag(tag);
        }

        if (villager instanceof ZombieVillagerEntityMCA zombieVillager) {
            for (net.minecraft.world.entity.EquipmentSlot slot : net.minecraft.world.entity.EquipmentSlot.values()) {
                if (slot.getType() == net.minecraft.world.entity.EquipmentSlot.Type.HUMANOID_ARMOR
                        || slot.getType() == net.minecraft.world.entity.EquipmentSlot.Type.HAND) {
                    net.minecraft.world.item.ItemStack stack = entity.getItemBySlot(slot);
                    if (!stack.isEmpty()) {
                        zombieVillager.setItemSlot(slot, stack.copy());
                    }
                }
            }
        }
    }

    /** Free the vanilla villager's claimed POIs after its MCA replacement is safely in the world. */
    private static void releaseVanillaVillagerPois(Villager villager, ServerLevel world) {
        for (var memory : java.util.List.of(
                net.minecraft.world.entity.ai.memory.MemoryModuleType.HOME,
                net.minecraft.world.entity.ai.memory.MemoryModuleType.JOB_SITE,
                net.minecraft.world.entity.ai.memory.MemoryModuleType.POTENTIAL_JOB_SITE,
                net.minecraft.world.entity.ai.memory.MemoryModuleType.MEETING_POINT)) {
            villager.getBrain().getMemoryInternal(memory)
                    .filter(pos -> pos.dimension() == world.dimension())
                    .ifPresent(pos -> world.getPoiManager().release(pos.pos()));
        }
    }

    public static VillagerProfession raiderProfession(net.minecraft.world.entity.raid.Raider raider) {
        Config config = Config.getInstance();
        Class<?> type = raider.getClass();
        if (type == net.minecraft.world.entity.monster.illager.Pillager.class && config.overwriteOriginalPillagers)
            return com.ancientkira.mca.registry.ProfessionsMCA.PILLAGER;
        if (type == net.minecraft.world.entity.monster.illager.Vindicator.class && config.overwriteOriginalVindicators)
            return com.ancientkira.mca.registry.ProfessionsMCA.VINDICATOR;
        if (type == net.minecraft.world.entity.monster.illager.Evoker.class && config.overwriteOriginalEvokers)
            return com.ancientkira.mca.registry.ProfessionsMCA.EVOKER;
        if (type == net.minecraft.world.entity.monster.Witch.class && config.overwriteOriginalWitches)
            return com.ancientkira.mca.registry.ProfessionsMCA.WITCH;
        return null;
    }

    private boolean handlesSpawnReason(EntitySpawnReason reason) {
        var allowed = Config.getInstance().allowedSpawnReasons;
        return allowed.contains(reason.name().toLowerCase(Locale.ROOT))
                || reason == EntitySpawnReason.SPAWN_ITEM_USE && allowed.contains("spawn_egg");
    }
}
