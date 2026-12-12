package com.ancientkira.mca.entity.ai.brain;

import com.google.common.collect.ImmutableList;
import com.google.common.collect.ImmutableMap;
import com.google.common.collect.ImmutableSet;
import com.mojang.datafixers.util.Pair;
import com.ancientkira.mca.Config;
import com.ancientkira.mca.entity.EquipmentSet;
import com.ancientkira.mca.entity.VillagerEntityMCA;
import com.ancientkira.mca.entity.ai.ActivitiesMCA;
import com.ancientkira.mca.entity.ai.MemoryModuleTypeMCA;
import com.ancientkira.mca.entity.ai.SchedulesMCA;
import com.ancientkira.mca.entity.ai.SensorsMCA;
import com.ancientkira.mca.entity.ai.RangedWeaponHelper;
import com.ancientkira.mca.server.FamilyDefense;
import com.ancientkira.mca.entity.ai.brain.sensor.GuardEnemiesSensor;
import com.ancientkira.mca.entity.ai.brain.tasks.*;
import com.ancientkira.mca.entity.ai.brain.tasks.chore.ChoppingTask;
import com.ancientkira.mca.entity.ai.brain.tasks.chore.FishingTask;
import com.ancientkira.mca.entity.ai.brain.tasks.chore.HarvestingTask;
import com.ancientkira.mca.entity.ai.brain.tasks.chore.HuntingTask;
import com.ancientkira.mca.entity.ai.relationship.AgeState;
import com.ancientkira.mca.registry.EntitiesMCA;
import com.ancientkira.mca.registry.ProfessionsMCA;
import com.ancientkira.mca.server.world.data.VillageManager;
import com.ancientkira.mca.server.world.data.villageComponents.VillageGuardsManager;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.attribute.EnvironmentAttributes;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.entity.ai.Brain;
import net.minecraft.world.entity.ai.behavior.*;
import net.minecraft.world.entity.ai.memory.MemoryModuleType;
import net.minecraft.world.entity.ai.memory.MemoryStatus;
import net.minecraft.world.entity.ai.sensing.Sensor;
import net.minecraft.world.entity.ai.sensing.SensorType;
import net.minecraft.world.entity.ai.village.poi.PoiTypes;
import net.minecraft.world.entity.npc.villager.Villager;
import net.minecraft.world.entity.npc.villager.VillagerProfession;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.schedule.Activity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

import java.util.Optional;

public class VillagerTasksMCA {
    private static final float GRIEVING_WALK_SPEED = 0.5F;
    private static final int GRIEVING_PATH_TIMEOUT = 1200;

    public static final ImmutableList<MemoryModuleType<?>> MEMORY_TYPES = ImmutableList.of(
            MemoryModuleType.HOME,
            MemoryModuleType.JOB_SITE,
            MemoryModuleType.POTENTIAL_JOB_SITE,
            MemoryModuleType.MEETING_POINT,
            MemoryModuleType.NEAREST_LIVING_ENTITIES,
            MemoryModuleType.NEAREST_VISIBLE_LIVING_ENTITIES,
            MemoryModuleType.VISIBLE_VILLAGER_BABIES,
            MemoryModuleType.NEAREST_PLAYERS,
            MemoryModuleType.NEAREST_VISIBLE_PLAYER,
            MemoryModuleType.NEAREST_VISIBLE_ATTACKABLE_PLAYER,
            MemoryModuleType.NEAREST_VISIBLE_WANTED_ITEM,
            MemoryModuleType.WALK_TARGET,
            MemoryModuleType.LOOK_TARGET,
            MemoryModuleType.INTERACTION_TARGET,
            MemoryModuleType.BREED_TARGET,
            MemoryModuleType.PATH,
            MemoryModuleType.DOORS_TO_CLOSE,
            MemoryModuleType.NEAREST_BED,
            MemoryModuleType.HURT_BY,
            MemoryModuleType.HURT_BY_ENTITY,
            MemoryModuleType.NEAREST_HOSTILE,
            MemoryModuleType.SECONDARY_JOB_SITE,
            MemoryModuleType.HIDING_PLACE,
            MemoryModuleType.HEARD_BELL_TIME,
            MemoryModuleType.CANT_REACH_WALK_TARGET_SINCE,
            MemoryModuleType.LAST_SLEPT,
            MemoryModuleType.LAST_WOKEN,
            MemoryModuleType.LAST_WORKED_AT_POI,
            MemoryModuleType.GOLEM_DETECTED_RECENTLY,
            MemoryModuleType.ATTACK_TARGET,
            MemoryModuleType.ATTACK_COOLING_DOWN,
            MemoryModuleTypeMCA.PLAYER_FOLLOWING,
            MemoryModuleTypeMCA.STAYING,
            MemoryModuleTypeMCA.NEAREST_GUARD_ENEMY,
            MemoryModuleTypeMCA.FAMILY_DEFENSE_TARGET,
            MemoryModuleTypeMCA.WEARS_ARMOR,
            MemoryModuleTypeMCA.SMALL_BOUNTY,
            MemoryModuleTypeMCA.HIT_BY_PLAYER,
            MemoryModuleTypeMCA.LAST_GRIEVE,
            MemoryModuleTypeMCA.MOURNING_PERSON,
            MemoryModuleTypeMCA.MOURNING_SITE,
            MemoryModuleTypeMCA.MOURNING_POSITION,
            MemoryModuleTypeMCA.RECOVERING_FROM_CAPTIVITY,
            MemoryModuleTypeMCA.FORCED_HOME
    );

    public static final ImmutableList<SensorType<? extends Sensor<? super Villager>>> SENSOR_TYPES = ImmutableList.of(
            SensorType.NEAREST_PLAYERS,
            SensorType.NEAREST_ITEMS,
            SensorType.NEAREST_BED,
            SensorType.HURT_BY,
            SensorType.SECONDARY_POIS,
            SensorType.GOLEM_DETECTED,
            SensorsMCA.VILLAGER_BABIES,
            SensorsMCA.GUARD_ENEMIES
    );

    @SuppressWarnings("deprecation")
    public static Brain.Provider<VillagerEntityMCA> createProfile() {
        return Brain.provider(MEMORY_TYPES, SENSOR_TYPES, body -> java.util.List.of());
    }

    public static Brain<VillagerEntityMCA> initializeTasks(VillagerEntityMCA villager, Brain<VillagerEntityMCA> brain) {
        VillagerProfession profession = villager.isPeacefulRaider()
                ? BuiltInRegistries.VILLAGER_PROFESSION.getValueOrThrow(VillagerProfession.NONE)
                : villager.getVillagerData().profession().value();
        AgeState age = AgeState.byCurrentAge(villager.getAge());

        boolean noDefault = false;

        if (age == AgeState.BABY) {
            brain.setSchedule(EnvironmentAttributes.BABY_VILLAGER_ACTIVITY);
            return brain;
        } else if (ProfessionsMCA.isRaider(profession)) {
            brain.addActivity(Activity.CORE, getImportantCorePackage(0.5F), ImmutableSet.of(), ImmutableSet.of());
            brain.addActivity(Activity.CORE, getGuardCorePackage(villager), ImmutableSet.of(), ImmutableSet.of());
            brain.addActivity(Activity.IDLE, ImmutableList.of(Pair.of(10, new ConditionalTask<>(RandomStroll.stroll(0.5F), (VillagerEntityMCA v) -> !v.getBrain().hasMemoryValue(MemoryModuleType.ATTACK_TARGET)))), ImmutableSet.of(), ImmutableSet.of());
            noDefault = true;
        } else if (brain.getMemoryInternal(MemoryModuleTypeMCA.STAYING).isPresent()) {
            brain.addActivity(Activity.CORE, VillagerTasksMCA.getStayingPackage(), ImmutableSet.of(), ImmutableSet.of());
            brain.addActivity(Activity.CORE, VillagerTasksMCA.getImportantCorePackage(0.5f), ImmutableSet.of(), ImmutableSet.of());
            brain.addActivity(Activity.CORE, (villager.isGuard() || ProfessionsMCA.isRaider(villager.getProfession())) ? getGuardCorePackage(villager) : getSelfDefencePackage(), ImmutableSet.of(), ImmutableSet.of());
            brain.addActivity(Activity.PANIC, (villager.isGuard() || ProfessionsMCA.isRaider(villager.getProfession())) ? getGuardPanicPackage(0.5F) : getPanicPackage(0.5F), ImmutableSet.of(), ImmutableSet.of());
            noDefault = true;
        } else if (brain.getMemoryInternal(MemoryModuleTypeMCA.PLAYER_FOLLOWING).isPresent()) {
            brain.addActivity(Activity.CORE, VillagerTasksMCA.getFollowingPackage(), ImmutableSet.of(), ImmutableSet.of());
            brain.addActivity(Activity.CORE, VillagerTasksMCA.getImportantCorePackage(0.5f), ImmutableSet.of(), ImmutableSet.of());
            brain.addActivity(Activity.CORE, (villager.isGuard() || ProfessionsMCA.isRaider(villager.getProfession())) ? getGuardCorePackage(villager) : getSelfDefencePackage(), ImmutableSet.of(), ImmutableSet.of());
            brain.addActivity(Activity.PANIC, (villager.isGuard() || ProfessionsMCA.isRaider(villager.getProfession())) ? getGuardPanicPackage(0.5F) : getPanicPackage(0.5F), ImmutableSet.of(), ImmutableSet.of());
            noDefault = true;
        } else if (profession == ProfessionsMCA.MERCENARY) {
            brain.setSchedule(SchedulesMCA.GUESTS);
            brain.addActivity(Activity.CORE, VillagerTasksMCA.getImportantCorePackage(0.5F), ImmutableSet.of(), ImmutableSet.of());
            brain.addActivity(Activity.IDLE, VillagerTasksMCA.getMercenaryPackage(0.5f), ImmutableSet.of(), ImmutableSet.of());
            brain.addActivity(Activity.CORE, VillagerTasksMCA.getGuardCorePackage(villager), ImmutableSet.of(), ImmutableSet.of());
            brain.addActivity(Activity.PANIC, VillagerTasksMCA.getPanicPackage(0.5F), ImmutableSet.of(), ImmutableSet.of());
            brain.addActivity(Activity.REST, VillagerTasksMCA.getRestPackage(0.5F), ImmutableSet.of(Pair.of(MemoryModuleType.ATTACK_TARGET, MemoryStatus.VALUE_ABSENT)), ImmutableSet.of());
            brain.addActivity(ActivitiesMCA.CHORE, VillagerTasksMCA.getChorePackage(), ImmutableSet.of(), ImmutableSet.of());
            noDefault = true;
        } else if (!villager.requiresHome()) {
            brain.setSchedule(SchedulesMCA.GUESTS);
            brain.addActivity(Activity.CORE, VillagerTasksMCA.getImportantCorePackage(0.5F), ImmutableSet.of(), ImmutableSet.of());
            brain.addActivity(Activity.IDLE, VillagerTasksMCA.getAdventurerPackage(0.5f), ImmutableSet.of(), ImmutableSet.of());
            brain.addActivity(Activity.CORE, VillagerTasksMCA.getSelfDefencePackage(), ImmutableSet.of(), ImmutableSet.of());
            brain.addActivity(Activity.PANIC, VillagerTasksMCA.getPanicPackage(0.5F), ImmutableSet.of(), ImmutableSet.of());
            brain.addActivity(Activity.REST, VillagerTasksMCA.getRestPackage(0.5F), ImmutableSet.of(Pair.of(MemoryModuleType.ATTACK_TARGET, MemoryStatus.VALUE_ABSENT)), ImmutableSet.of());
            noDefault = true;
        } else if (villager.getVillagerData().profession().is(VillagerProfession.NITWIT)) {
            // The shared idle/social/safety packages below still run, but no job-site tasks do.
            brain.setSchedule(SchedulesMCA.getTypeSchedule(villager));
        } else if (villager.isGuard()) {
            brain.setSchedule(SchedulesMCA.getTypeSchedule(villager, SchedulesMCA.GUARD, SchedulesMCA.GUARD_NIGHT));
            brain.addActivity(Activity.CORE, VillagerTasksMCA.getGuardCorePackage(villager), ImmutableSet.of(), ImmutableSet.of());
            brain.addActivity(Activity.CORE, VillagerTasksMCA.getImportantCorePackage(0.5F), ImmutableSet.of(), ImmutableSet.of());
            brain.addActivity(Activity.WORK, VillagerTasksMCA.getGuardWorkPackage(), ImmutableSet.of(), ImmutableSet.of());
            brain.addActivity(Activity.PANIC, VillagerTasksMCA.getGuardPanicPackage(0.5f), ImmutableSet.of(), ImmutableSet.of());
            brain.addActivity(Activity.RAID, VillagerTasksMCA.getGuardWorkPackage(), ImmutableSet.of(), ImmutableSet.of());
        } else {
            brain.setSchedule(SchedulesMCA.getTypeSchedule(villager));
            brain.addActivity(Activity.CORE, VillagerTasksMCA.getWorkingCorePackage(profession, 0.5F), ImmutableSet.of(), ImmutableSet.of());
            brain.addActivity(
                    Activity.WORK,
                    VillagerTasksMCA.getWorkPackage(profession, 0.5F),
                    profession == BuiltInRegistries.VILLAGER_PROFESSION.getValueOrThrow(VillagerProfession.FARMER)
                            ? ImmutableSet.of()
                            : ImmutableSet.of(Pair.of(MemoryModuleType.JOB_SITE, MemoryStatus.VALUE_PRESENT)),
                    ImmutableSet.of()
            );
            brain.addActivity(Activity.CORE, VillagerTasksMCA.getSelfDefencePackage(), ImmutableSet.of(), ImmutableSet.of());
            brain.addActivity(Activity.RAID, VillagerTasksMCA.getRaidPackage(0.5F), ImmutableSet.of(), ImmutableSet.of());
        }

        brain.addActivity(ActivitiesMCA.GRIEVE, VillagerTasksMCA.getGrievingPackage(), ImmutableSet.of(), ImmutableSet.of());

        if (!noDefault) {
            brain.addActivity(Activity.CORE, VillagerTasksMCA.getImportantCorePackage(0.5F), ImmutableSet.of(), ImmutableSet.of());
            brain.addActivity(Activity.CORE, VillagerTasksMCA.getCorePackage(0.5F), ImmutableSet.of(), ImmutableSet.of());
            brain.addActivity(
                    Activity.MEET,
                    VillagerTasksMCA.getMeetPackage(0.5F),
                    ImmutableSet.of(Pair.of(MemoryModuleType.MEETING_POINT, MemoryStatus.VALUE_PRESENT)),
                    ImmutableSet.of()
            );
            brain.addActivity(Activity.REST, VillagerTasksMCA.getRestPackage(0.5F), ImmutableSet.of(Pair.of(MemoryModuleType.ATTACK_TARGET, MemoryStatus.VALUE_ABSENT)), ImmutableSet.of());
            brain.addActivity(Activity.IDLE, VillagerTasksMCA.getIdlePackage(0.5F), ImmutableSet.of(), ImmutableSet.of());
            brain.addActivity(Activity.PANIC, VillagerTasksMCA.getPanicPackage(0.5F), ImmutableSet.of(), ImmutableSet.of());
            brain.addActivity(Activity.PRE_RAID, VillagerTasksMCA.getPreRaidPackage(0.5F), ImmutableSet.of(), ImmutableSet.of());
            brain.addActivity(Activity.HIDE, VillagerTasksMCA.getHidePackage(0.5F), ImmutableSet.of(), ImmutableSet.of());
            brain.addActivity(ActivitiesMCA.CHORE, VillagerTasksMCA.getChorePackage(), ImmutableSet.of(), ImmutableSet.of());
        }

        brain.setCoreActivities(ImmutableSet.of(Activity.CORE));
        brain.setDefaultActivity(Activity.IDLE);
        brain.setActiveActivityIfPossible(Activity.IDLE);
        brain.updateActivityFromSchedule(villager.level().environmentAttributes(), villager.level().getGameTime(), villager.position());

        return brain;
    }

    public static ImmutableList<Pair<Integer, ? extends BehaviorControl<? super VillagerEntityMCA>>> getStayingPackage() {
        return ImmutableList.of(
                Pair.of(0, new StayTask()),
                getFullLookBehavior()
        );
    }

    public static ImmutableList<Pair<Integer, ? extends BehaviorControl<? super VillagerEntityMCA>>> getFollowingPackage() {
        return ImmutableList.of(
                Pair.of(0, new FollowTask()),
                getMinimalLookBehavior()
        );
    }

    @SuppressWarnings("unchecked")
    public static ImmutableList<Pair<Integer, ? extends BehaviorControl<? super VillagerEntityMCA>>> getImportantCorePackage(float speedModifier) {
        return ImmutableList.of(
                Pair.of(0, new ConditionalTask<>(new Swim(0.8F), (VillagerEntityMCA v) ->
                        com.ancientkira.mca.entity.ai.navigation.UnderwaterNavigation.canControlWater(v)
                                && !com.ancientkira.mca.server.UnderwaterVillageSupport.isAroundUnderwaterVillage(v.level(), v.blockPosition())
                                && !com.ancientkira.mca.entity.ai.navigation.UnderwaterNavigation.active(v))),
                Config.getInstance().useSmarterDoorAI ? Pair.of(0, new SmarterOpenDoorsTask()) : Pair.of(0, InteractWithDoor.create()),
                Pair.of(96, new PanicShelterTask()),
                Pair.of(98, new com.ancientkira.mca.server.VillagerHangouts.Activity()),
                Pair.of(97, new GrieveTask()),
                Pair.of(99, new com.ancientkira.mca.server.VillageMusic.Activity()),
                Pair.of(100, new com.ancientkira.mca.server.InfirmaryCare.CareActivity()),
                Pair.of(101, new com.ancientkira.mca.server.PortalHomecoming.ReturnActivity()),
                Pair.of(0, new CloseRememberedDoorsTask()),
                Pair.of(0, new ConditionalTask<>(new LookAtTargetSink(45, 90), villager -> !isInDanger(villager))),
                Pair.of(0, new ConditionalTask<>(WakeUp.create(), (VillagerEntityMCA v) -> !com.ancientkira.mca.server.InfirmaryCare.isPatient(v))),
                Pair.of(0, new DeliverMessageTask()),
                Pair.of(0, new RepairGolemTask()),
                Pair.of(95, new FarmMilkTask()),
                Pair.of(95, new ProtectPiglinTask()),
                Pair.of(1, new WanderOrTeleportToTargetTask()),
                Pair.of(3, new InteractTask(speedModifier)),
                Pair.of(10, new ExtendedFindPointOfInterestTask(registryEntry -> registryEntry.is(PoiTypes.HOME), MemoryModuleType.HOME, false, Optional.of((byte) 14), (villager) -> {
                    // update villagers home/bed position
                    villager.getResidency().seekHome();
                }, (entity, pos) -> {
                    if (com.ancientkira.mca.server.world.data.PlayerBedClaims.reserved((ServerLevel) entity.level(), pos)) return false;
                    if (com.ancientkira.mca.server.world.data.PlayerBedClaims.isBedOwnedByOther((ServerLevel) entity.level(), pos, entity.getUUID())) return false;
                    // verify that this bed is not blocked
                    VillageManager manager = VillageManager.get((ServerLevel) entity.level());
                    if (entity.requiresHome()) {
                        return manager.findNearestVillage(entity).filter(v -> {
                            return v.getBuildingAt(pos).filter(b -> b.getBuildingType().noBeds() || "inn".equals(b.getBuildingType().name()) || "infirmary".equals(b.getBuildingType().name()) || "prison".equals(b.getBuildingType().name())).isPresent();
                        }).isEmpty();
                    } else {
                        return false;
                    }
                }))
        );
    }

    public static ImmutableList<Pair<Integer, ? extends BehaviorControl<? super VillagerEntityMCA>>> getCorePackage(float speedModifier) {
        return ImmutableList.of(
                Pair.of(0, new GreetPlayerTask()),
                Pair.of(0, ReactToBell.create()),
                Pair.of(0, SetRaidStatus.create()),
                Pair.of(5, GoToWantedItem.create(speedModifier, false, 4)),
                Pair.of(10, new ExtendedFindPointOfInterestTask(registryEntry -> registryEntry.is(PoiTypes.HOME), MemoryModuleType.HOME, false, Optional.of((byte) 14), (villager) -> {
                    // update villagers home/bed position
                    villager.getResidency().seekHome();
                }, (entity, pos) -> {
                    if (com.ancientkira.mca.server.world.data.PlayerBedClaims.reserved((ServerLevel) entity.level(), pos)) return false;
                    if (com.ancientkira.mca.server.world.data.PlayerBedClaims.isBedOwnedByOther((ServerLevel) entity.level(), pos, entity.getUUID())) return false;
                    // verify that this bed is not blocked
                    VillageManager manager = VillageManager.get((ServerLevel) entity.level());
                    return manager.findNearestVillage(entity).filter(v -> {
                        return v.getBuildingAt(pos).filter(b -> b.getBuildingType().noBeds() || "inn".equals(b.getBuildingType().name()) || "infirmary".equals(b.getBuildingType().name()) || "prison".equals(b.getBuildingType().name())).isPresent();
                    }).isEmpty();
                })),
                Pair.of(10, new ExtendedFindPointOfInterestTask(registryEntry -> registryEntry.is(PoiTypes.MEETING), MemoryModuleType.MEETING_POINT, true, Optional.of((byte) 14), (villager) -> {
                    //report a town bell, the only building always added
                    villager.getBrain().getMemoryInternal(MemoryModuleType.MEETING_POINT).ifPresent(p -> {
                        if (villager.level().dimension() == p.dimension()) {
                            VillageManager manager = VillageManager.get((ServerLevel) villager.level());
                            if (!manager.cache.contains(p.pos())) {
                                manager.cache.add(p.pos());
                                manager.processBuilding(p.pos());
                            }

                            villager.getResidency().seekHome();
                        }
                    });
                }))
        );
    }

    public static ImmutableList<Pair<Integer, ? extends BehaviorControl<? super VillagerEntityMCA>>> getWorkingCorePackage(VillagerProfession profession, float speedModifier) {
        return ImmutableList.of(
                Pair.of(0, ValidateNearbyPoi.create(profession.heldJobSite(), MemoryModuleType.JOB_SITE)),
                Pair.of(0, ValidateNearbyPoi.create(profession.acquirableJobSite(), MemoryModuleType.POTENTIAL_JOB_SITE)),
                Pair.of(2, PoiCompetitorScan.create()),
                Pair.of(3, new LookAndFollowTradingPlayerSink(speedModifier)),
                Pair.of(6, LazyFindPointOfInterestTask.create(profession.acquirableJobSite(), MemoryModuleType.JOB_SITE, MemoryModuleType.POTENTIAL_JOB_SITE, true, Optional.empty())),
                Pair.of(7, new GoToPotentialJobSite(speedModifier)),
                Pair.of(8, YieldJobSite.create(speedModifier)),
                Pair.of(10, AssignProfessionFromJobSite.create()),
                Pair.of(10, LoseUnimportantJobTask.create())
        );
    }

    public static ImmutableList<Pair<Integer, ? extends BehaviorControl<? super VillagerEntityMCA>>> getSelfDefencePackage() {
        return ImmutableList.of(
                Pair.of(0, new ConditionalTask<>(new VillagerPanicTrigger(), (VillagerEntityMCA v) -> !ProfessionsMCA.isRaider(v.getProfession())
                        && !com.ancientkira.mca.server.CaptiveRescue.isHelping(v)
                        && !com.ancientkira.mca.server.ClericAid.isHelping(v)
                        && FamilyDefense.target(v).isEmpty())),
                Pair.of(1, new EquipmentTask(VillagerTasksMCA::isInDanger, v -> EquipmentSet.NAKED)),
                Pair.of(2, new ExtendedCrossbowAttackTask<VillagerEntityMCA, VillagerEntityMCA>()),
                Pair.of(3, new ExtendedMeleeAttackTask(15, MemoryModuleType.NEAREST_HOSTILE)),
                Pair.of(109, new FamilyDefenseTask())
        );
    }

    public static ImmutableList<Pair<Integer, ? extends BehaviorControl<? super VillagerEntityMCA>>> getGuardCorePackage(VillagerEntityMCA villager) {
        return ImmutableList.of(
                Pair.of(0, new ConditionalTask<>(
                        new VillagerPanicTrigger(),
                        VillagerTasksMCA::guardTooHurt
                )),
                Pair.of(0,
                        new SayTask("villager.retreat", 100, e -> VillagerTasksMCA.guardTooHurt(e) && e.getVillagerBrain().isPanicking())
                ),
                Pair.of(0,
                        new SayTask("villager.attack", 160, e -> !VillagerTasksMCA.guardTooHurt(e) && VillagerTasksMCA.getPreferredTarget(e).isPresent())
                ),
                // self-defence while fleeing
                Pair.of(0, new ConditionalTask<>(
                        new ExtendedMeleeAttackTask(15, MemoryModuleType.NEAREST_HOSTILE),
                        VillagerTasksMCA::guardTooHurt
                )),
                Pair.of(1, new EquipmentTask(v -> ProfessionsMCA.isRaider(v.getProfession()) || isOnDuty(v), v -> ProfessionsMCA.isRaider(v.getProfession()) ? com.ancientkira.mca.server.RaiderCombat.equipment(v.getProfession()) : v.getResidency().getEquipmentVillage()
                        .map(village -> village.getVillageGuardsManager().getGuardEquipment(v.getProfession()))
                        .orElseGet(() -> v.getProfession() == ProfessionsMCA.ARCHER
                                ? VillageGuardsManager.getArcherEquipmentForLevel(0)
                                : VillageGuardsManager.getGuardEquipmentForLevel(0)))),
                Pair.of(2, StartAttacking.create((level, body) -> true, (level, body) -> VillagerTasksMCA.getPreferredTarget(body))),
                Pair.of(3, StopAttackingIfTargetInvalid.create(
                        (level, livingEntity) -> !VillagerTasksMCA.isPreferredTarget(villager, livingEntity),
                        VillagerTasksMCA::onGuardTargetErased,
                        false
                )),
                Pair.of(4, new ArcherMovementTask<>(15)),
                Pair.of(5, new GunAttackTask()),
                Pair.of(5, new TridentAttackTask()),
                Pair.of(5, new BowTask<>(20, 15)),
                Pair.of(7, new ConditionalTask<>(
                        SetWalkTargetFromAttackTargetIfTargetOutOfReach.create(0.75F),
                        (VillagerEntityMCA v) -> (!hasMovementOrder(v) || FamilyDefense.target(v).isPresent())
                                && !isHoldingRangedWeapon(v) && !ProfessionsMCA.isSpellcaster(v.getProfession())
                )),
                Pair.of(8, new ConditionalTask<>(
                        new ExtendedMeleeAttackTask(20),
                        (VillagerEntityMCA v) -> !VillagerTasksMCA.isHoldingRangedWeapon(v) && !ProfessionsMCA.isSpellcaster(v.getProfession())
                )),
                Pair.of(9, new ExtendedCrossbowAttackTask<VillagerEntityMCA, VillagerEntityMCA>())
        );
    }

    public static ImmutableList<Pair<Integer, ? extends BehaviorControl<? super VillagerEntityMCA>>> getGuardWorkPackage() {
        return ImmutableList.of(
                Pair.of(10, new PatrolVillageTask(4, 0.4f)),
                Pair.of(10, new ConditionalTask<>(
                        RandomStroll.stroll(0.4f),
                        VillagerTasksMCA::shouldUseHomelessGuardStroll
                )),
                Pair.of(99, UpdateActivityFromSchedule.create())
        );
    }

    private static boolean shouldUseHomelessGuardStroll(VillagerEntityMCA villager) {
        return villager.getResidency().getEquipmentVillage().isEmpty()
               && villager.getBrain().getMemoryInternal(MemoryModuleType.ATTACK_TARGET).isEmpty()
               && villager.getBrain().getMemoryInternal(MemoryModuleType.INTERACTION_TARGET).isEmpty();
    }

    public static ImmutableList<Pair<Integer, ? extends BehaviorControl<? super VillagerEntityMCA>>> getGuardPanicPackage(float speedModifier) {
        float f = speedModifier * 1.5F;
        return ImmutableList.of(
                Pair.of(1, VillagerCalmDown.create()),
                Pair.of(2, new ConditionalTask<>(SetWalkTargetAwayFrom.entity(MemoryModuleType.NEAREST_HOSTILE, f, 6, false), (VillagerEntityMCA v) -> !hasMovementOrder(v) && !com.ancientkira.mca.server.VillageWarfare.isFunFighting(v))),
                Pair.of(2, new ConditionalTask<>(SetWalkTargetAwayFrom.entity(MemoryModuleType.HURT_BY_ENTITY, f, 6, false), (VillagerEntityMCA v) -> !hasMovementOrder(v) && !com.ancientkira.mca.server.VillageWarfare.isFunFighting(v))),
                Pair.of(3, new ConditionalTask<>(VillageBoundRandomStroll.create(f, 2, 2), (VillagerEntityMCA v) -> !hasMovementOrder(v) && !com.ancientkira.mca.server.VillageWarfare.isFunFighting(v))),
                // Fall back to omni-directional safe-ground escape when the narrow village-biased stroll cannot clear a local hazard.
                Pair.of(4, RandomStroll.stroll(f, 6, 4)),
                getMinimalLookBehavior()
        );
    }

    private static boolean guardTooHurt(VillagerEntityMCA villager) {
        return !com.ancientkira.mca.server.VillageWarfare.isFunFighting(villager) && !ProfessionsMCA.isRaider(villager.getProfession()) && villager.getHealth() < villager.getMaxHealth() * 0.25;
    }

    private static Optional<? extends LivingEntity> getPreferredTarget(VillagerEntityMCA villager) {
        if (ProfessionsMCA.isRaider(villager.getProfession())) {
            return com.ancientkira.mca.server.PillagerRaids.findTarget(villager);
        } else if (guardTooHurt(villager)) {
            return Optional.empty();
        } else {
            Optional<LivingEntity> familyThreat = FamilyDefense.target(villager);
            if (familyThreat.isPresent()) return familyThreat;
            Optional<LivingEntity> current = villager.getBrain().getMemoryInternal(MemoryModuleType.ATTACK_TARGET);
            Optional<LivingEntity> primary = villager.getBrain().getMemoryInternal(MemoryModuleTypeMCA.NEAREST_GUARD_ENEMY)
                    .filter(target -> shouldRespondToGuardEnemy(villager, target));
            if (current.isPresent() && shouldKeepAttackTarget(villager, current.get())) {
                if (villager.getSensing().hasLineOfSight(current.get())) return current;
                // A hidden, unreachable enemy must not monopolize combat while visible enemies approach.
                if (primary.isPresent() && villager.getSensing().hasLineOfSight(primary.get())) return primary;
                Optional<LivingEntity> visible = findVisibleGuardEnemy(villager);
                return visible.isPresent() ? visible : current;
            }
            if (primary.isPresent()) return primary;
            return findVisibleGuardEnemy(villager);
        }
    }

    private static Optional<LivingEntity> findVisibleGuardEnemy(VillagerEntityMCA villager) {
        // Reuse the existing sensor scan; no additional world entity search.
        return villager.getBrain().getMemoryInternal(MemoryModuleType.NEAREST_LIVING_ENTITIES)
                .stream().flatMap(java.util.Collection::stream)
                .filter(target -> shouldRespondToGuardEnemy(villager, target))
                .filter(target -> villager.distanceToSqr(target) <= 48 * 48)
                .filter(target -> villager.getSensing().hasLineOfSight(target))
                .min(java.util.Comparator.comparingDouble(villager::distanceToSqr));
    }

    public static boolean hasMovementOrder(VillagerEntityMCA villager) {
        return villager.getBrain().hasMemoryValue(MemoryModuleTypeMCA.STAYING) || isFollowingPlayer(villager);
    }

    public static boolean canPursueFromVillage(VillagerEntityMCA villager, LivingEntity target) {
        if (villager.getProfession()!=ProfessionsMCA.GUARD && villager.getProfession()!=ProfessionsMCA.ARCHER) return true;
        if (FamilyDefense.target(villager).filter(target::equals).isPresent()) return true;
        if (hasMovementOrder(villager))
            return GuardEnemiesSensor.isGuardEnemy(target, villager)
                    && villager.distanceToSqr(target) <= (isHoldingRangedWeapon(villager) ? 15.0 * 15.0 : 4.0 * 4.0);
        if (isFollowingPlayer(villager) || com.ancientkira.mca.server.VillageWarfare.isFighting(villager)
                || com.ancientkira.mca.server.CaptiveRescue.isHelping(villager)) return true;
        return villager.getResidency().getEquipmentVillage().map(home ->
                home.isWithinBorder(villager.blockPosition(),16) && home.isWithinBorder(target.blockPosition(),16)).orElse(true);
    }

    private static boolean shouldKeepAttackTarget(VillagerEntityMCA villager, LivingEntity target) {
        return com.ancientkira.mca.entity.ai.GuardPerception.canLocate(villager,target)
               && !com.ancientkira.mca.server.GolemPolice.prisoner(target)
               && canPursueFromVillage(villager,target) && target != villager && !target.getUUID().equals(villager.getUUID())
               && !(target instanceof VillagerEntityMCA person && person.isPeacefulRaider())
               && !(target.isSleeping() && (target instanceof net.minecraft.world.entity.monster.zombie.Zombie || target instanceof com.ancientkira.mca.entity.ZombieVillagerEntityMCA))
               && !(target instanceof com.ancientkira.mca.entity.ZombieVillagerEntityMCA z && com.ancientkira.mca.server.InfirmaryCare.isZombiePatient(z))
               && target.isAlive()
               && !target.isRemoved()
               && target.level() == villager.level()
               && villager.canAttack(target);
    }

    private static boolean shouldRespondToGuardEnemy(VillagerEntityMCA villager, LivingEntity target) {
        return shouldKeepAttackTarget(villager, target)
               && GuardEnemiesSensor.isGuardEnemy(target, villager)
               && shouldRespondToAttackTarget(villager, target);
    }

    private static boolean shouldRespondToAttackTarget(VillagerEntityMCA villager, LivingEntity target) {
        return com.ancientkira.mca.server.VillageWarfare.isFighting(villager) || isFollowingPlayer(villager)
               || getActivity(villager) != Activity.REST
               || target.distanceTo(villager) < 8.0
               || villager.getResidency().getHomeVillage().filter(village -> village.isWithinBorder(villager)).isEmpty();
    }

    private static boolean isFollowingPlayer(VillagerEntityMCA villager) {
        return villager.getBrain().getMemoryInternal(MemoryModuleTypeMCA.PLAYER_FOLLOWING).isPresent();
    }

    private static void onGuardTargetErased(ServerLevel level, VillagerEntityMCA villager, LivingEntity target) {
        if (target instanceof Player && !target.isAlive()) {
            villager.pardonPlayers(Integer.MAX_VALUE);
        }
    }
    private static boolean isPreferredTarget(VillagerEntityMCA villager, LivingEntity entity) {
        Optional<? extends LivingEntity> target = getPreferredTarget(villager);
        return target.filter(livingEntity -> livingEntity == entity).isPresent();
    }

    public static boolean isOnDuty(VillagerEntityMCA villager) {
        return !villager.isKidnapped() && !villager.isSleeping() && (getActivity(villager) == Activity.WORK
               || com.ancientkira.mca.server.VillageWarfare.isFighting(villager)
               || villager.isGuard() && villager.getVillagerBrain().getCurrentJob() != com.ancientkira.mca.entity.ai.Chore.NONE
               || villager.isGuard() && (isFollowingPlayer(villager)
                   || villager.getBrain().hasMemoryValue(MemoryModuleTypeMCA.STAYING)
                   || villager.getBrain().isActive(ActivitiesMCA.GRIEVE))
               || villager.getBrain().hasMemoryValue(MemoryModuleType.ATTACK_TARGET)
               || getPreferredTarget(villager).isPresent()
               || needsDefensiveEquipment(villager));
    }

    public static boolean needsDefensiveEquipment(VillagerEntityMCA villager) {
        return villager.isGuard() && !villager.isKidnapped()
                && (isInDanger(villager) || villager.getLastHurtByMob() != null
                    && villager.getLastHurtByMob().isAlive()
                    && villager.tickCount - villager.getLastHurtByMobTimestamp() <= 200);
    }

    private static boolean isHoldingRangedWeapon(VillagerEntityMCA villager) {
        return RangedWeaponHelper.isHoldingSupportedWeapon(villager);
    }

    public static boolean isInDanger(VillagerEntityMCA villager) {
        return villager.getBrain().getMemoryInternal(MemoryModuleType.ATTACK_TARGET)
                    .filter(target -> isNearbyLivingThreat(villager, target, 32)).isPresent()
               || villager.getBrain().getMemoryInternal(MemoryModuleType.NEAREST_HOSTILE)
                    .filter(target -> isNearbyLivingThreat(villager, target, 24)).isPresent()
               || villager.getBrain().getMemoryInternal(MemoryModuleType.HURT_BY_ENTITY)
                    .filter(target -> isNearbyLivingThreat(villager, target, 24)).isPresent()
               || (villager.getLastHurtByMob() != null
                    && isNearbyLivingThreat(villager, villager.getLastHurtByMob(), 24)
                    && villager.tickCount - villager.getLastHurtByMobTimestamp() <= 200)
               || villager.getBrain().hasMemoryValue(MemoryModuleType.HURT_BY);
    }

    private static boolean isNearbyLivingThreat(VillagerEntityMCA villager, LivingEntity target, double range) {
        return target.isAlive() && !target.isRemoved() && target.level() == villager.level()
                && villager.distanceToSqr(target) <= range * range;
    }

    private static Activity getActivity(VillagerEntityMCA villager) {
        return villager.getBrain().getActiveNonCoreActivity().orElse(Activity.IDLE);
    }

    public static ImmutableList<Pair<Integer, ? extends BehaviorControl<? super VillagerEntityMCA>>> getGrievingPackage() {
        MournAtGraveTask mournAtGrave = new MournAtGraveTask();
        return ImmutableList.of(
                Pair.of(2, ExtendedWalkTowardsTask.create(
                        MemoryModuleTypeMCA.MOURNING_POSITION,
                        GRIEVING_WALK_SPEED,
                        0,
                        Config.getInstance().getVillagerPathfindingDistance(),
                        GRIEVING_PATH_TIMEOUT,
                        villager -> true,
                        villager -> { },
                        villager -> !mournAtGrave.hasArrived()
                )),
                Pair.of(0, new SequenceTask<>(
                        ImmutableMap.of(MemoryModuleType.WALK_TARGET, MemoryStatus.VALUE_ABSENT),
                        ImmutableList.of(
                                new EnterGraveyardTask(GRIEVING_WALK_SPEED),
                                mournAtGrave,
                                new LambdaTask<>((v) -> {
                                    boolean completed = mournAtGrave.hasCompleted();
                                    boolean hadAssignedSite = v.getBrain().getMemoryInternal(MemoryModuleTypeMCA.MOURNING_SITE).isPresent();
                                    boolean targetStillMournable = EnterGraveyardTask.hasMournableSite(v);
                                    boolean periodicCandidateStillExists = !hadAssignedSite && EnterGraveyardTask.hasPeriodicMourningCandidate(v);
                                    v.getBrain().eraseMemory(MemoryModuleTypeMCA.MOURNING_SITE);
                                    v.getBrain().eraseMemory(MemoryModuleTypeMCA.MOURNING_POSITION);
                                    if (completed || (!targetStillMournable && !periodicCandidateStillExists)) {
                                        v.getVillagerBrain().justGrieved();
                                    } else {
                                        v.getVillagerBrain().retryGrievingLater();
                                    }
                                    v.getBrain().updateActivityFromSchedule(v.level().environmentAttributes(), v.level().getGameTime(), v.position());
                                })

                        )
                ))
        );
    }

    public static ImmutableList<Pair<Integer, ? extends BehaviorControl<? super VillagerEntityMCA>>> getWorkPackage(VillagerProfession profession, float speedModifier) {
        ImmutableList.Builder<Pair<Integer, ? extends BehaviorControl<? super VillagerEntityMCA>>> tasks = ImmutableList.builder();
        if (profession == ProfessionsMCA.MINER) {
            tasks.add(Pair.of(0, new com.ancientkira.mca.entity.ai.brain.tasks.chore.MiningTask(true)));
            tasks.add(Pair.of(99, UpdateActivityFromSchedule.create()));
            tasks.add(Pair.of(2, new ConditionalTask<VillagerEntityMCA>(new WorkAtPoi(),
                    v -> v.getInteractions().getInteractingPlayer().isEmpty() && !v.isTrading()
                            && v.getBrain().getMemory(MemoryModuleType.JOB_SITE)
                            .filter(site -> site.dimension() == v.level().dimension()
                                    && v.blockPosition().distSqr(site.pos()) <= 9).isPresent())));
            for (Pair<Integer, ? extends BehaviorControl<? super Villager>> task : VillagerGoalPackages.getWorkPackage(
                    BuiltInRegistries.VILLAGER_PROFESSION.wrapAsHolder(profession), speedModifier)) {
                tasks.add(Pair.of(task.getFirst(), new ConditionalTask<VillagerEntityMCA>(task.getSecond(),
                        v -> !((ServerLevel) v.level()).getGameRules().get(net.minecraft.world.level.gamerules.GameRules.MOB_GRIEFING))));
            }
            return tasks.build();
        }
        if (profession == BuiltInRegistries.VILLAGER_PROFESSION.getValueOrThrow(VillagerProfession.FISHERMAN)) {
            FishingTask fishing = new FishingTask(true);
            tasks.add(Pair.of(0, fishing));
            tasks.add(Pair.of(99, UpdateActivityFromSchedule.create()));
            for (Pair<Integer, ? extends BehaviorControl<? super Villager>> task : VillagerGoalPackages.getWorkPackage(
                    BuiltInRegistries.VILLAGER_PROFESSION.wrapAsHolder(profession), speedModifier)) {
                tasks.add(Pair.of(task.getFirst(), new ConditionalTask<VillagerEntityMCA>(task.getSecond(),
                        v -> !fishing.isFishing())));
            }
            return tasks.build();
        }
        boolean farmer = profession == BuiltInRegistries.VILLAGER_PROFESSION.getValueOrThrow(VillagerProfession.FARMER);
        FarmerWorkTask cropWork = farmer ? new FarmerWorkTask() : null;
        if (cropWork != null) tasks.add(Pair.of(0, cropWork));
        for (Pair<Integer, ? extends BehaviorControl<? super Villager>> task : VillagerGoalPackages.getWorkPackage(
                BuiltInRegistries.VILLAGER_PROFESSION.wrapAsHolder(profession), speedModifier)) {
            int priority = task.getFirst();
            // Vanilla work routines at these priorities can replace the route to the field.
            if (cropWork != null) {
                tasks.add(Pair.of(priority, new ConditionalTask<VillagerEntityMCA>(task.getSecond(), v -> !cropWork.isTendingCrops())));
            } else {
                tasks.add(task);
            }
        }
        return tasks.build();
    }

    public static ImmutableList<Pair<Integer, ? extends BehaviorControl<? super VillagerEntityMCA>>> getPlayPackage(float speedModifier) {
        return ImmutableList.of(
                Pair.of(0, new MoveToTargetSink(80, 120)),
                getFullLookBehavior(),
                Pair.of(2, new com.ancientkira.mca.entity.ai.brain.tasks.StayWithFamilyTask(speedModifier)),
                Pair.of(5, PlayTagWithOtherKids.create()),
                Pair.of(5, new RunOne<>(
                        ImmutableMap.of(MemoryModuleType.VISIBLE_VILLAGER_BABIES, MemoryStatus.VALUE_ABSENT),
                        ImmutableList.of(
                                Pair.of(InteractWith.of(EntityType.VILLAGER, 8, MemoryModuleType.INTERACTION_TARGET, speedModifier, 2), 2),
                                Pair.of(InteractWith.of(EntityType.CAT, 8, MemoryModuleType.INTERACTION_TARGET, speedModifier, 2), 1),
                                Pair.of(VillageBoundRandomStroll.create(speedModifier), 1),
                                Pair.of(SetWalkTargetFromLookTarget.create(speedModifier, 2), 1),
                                Pair.of(new JumpOnBed(speedModifier), 2),
                                Pair.of(new DoNothing(20, 40), 2)
                        ))),
                Pair.of(99, UpdateActivityFromSchedule.create())
        );
    }

    public static ImmutableList<Pair<Integer, ? extends BehaviorControl<? super VillagerEntityMCA>>> getRestPackage(float speed) {
        return ImmutableList.of(
                // try to reach the bed, and if not a set home, forget if out of range
                Pair.of(2, ExtendedWalkTowardsTask.create(MemoryModuleType.HOME, speed, 1, Config.getInstance().getVillagerPathfindingDistance(), 1200, (v) -> {
                    Optional<Boolean> memory = v.getBrain().getMemoryInternal(MemoryModuleTypeMCA.FORCED_HOME);
                    boolean forced = memory != null && memory.isPresent();
                    if (forced) {
                        v.sendChatToAllAround("villager.cant_find_bed");
                    }
                    return !forced;
                }, v -> {
                    v.getResidency().seekHome();
                })),
                //verify the bed, occupancies state and similar
                Pair.of(3, new ConditionalSingleTickTask<>(ExtendedForgetCompletedPointOfInterestTask.create(
                        registryEntry -> registryEntry.is(PoiTypes.HOME), MemoryModuleType.HOME, (entity) -> {
                            // update villagers home/bed position
                            if (entity instanceof VillagerEntityMCA villager) {
                                villager.getResidency().seekHome();
                            }
                        }), (v) -> {
                    Optional<Boolean> memory = v.getBrain().getMemoryInternal(MemoryModuleTypeMCA.FORCED_HOME);
                    //noinspection OptionalAssignedToNull
                    return memory == null || memory.isEmpty();
                })),
                Pair.of(3, new SleepInBed()),
                Pair.of(5, new RunOne<>(ImmutableMap.of(MemoryModuleType.HOME, MemoryStatus.VALUE_ABSENT), ImmutableList.of(
                        Pair.of(SetClosestHomeAsWalkTarget.create(speed), 1),
                        Pair.of(InsideBrownianWalk.create(speed), 4),
                        Pair.of(GoToClosestVillage.create(speed, 4), 2),
                        Pair.of(new DoNothing(20, 40), 2)))),
                Pair.of(99, UpdateActivityFromSchedule.create()));
    }

    public static ImmutableList<Pair<Integer, ? extends BehaviorControl<? super VillagerEntityMCA>>> getMeetPackage(float speedModifier) {
        return ImmutableList.of(
                Pair.of(2, SetWalkTargetFromBlockMemory.create(MemoryModuleType.MEETING_POINT, speedModifier, 6, 100, 200)),
                Pair.of(2, new RunOne<>(ImmutableList.of(
                        Pair.of(StrollAroundPoi.create(MemoryModuleType.MEETING_POINT, 0.4F, 40), 2),
                        Pair.of(SocializeAtBell.create(), 2))
                )),
                Pair.of(3, new com.ancientkira.mca.entity.ai.brain.tasks.StayWithFamilyTask(speedModifier)),
                Pair.of(10, new ShowTradesToPlayer(400, 1600)),
                Pair.of(10, SetLookAndInteract.create(EntityType.PLAYER, 4)),
                Pair.of(3, new GiveGiftToHero(100)),
                Pair.of(3, ValidateNearbyPoi.create(registryEntry -> registryEntry.is(PoiTypes.MEETING), MemoryModuleType.MEETING_POINT)),
                Pair.of(3, new GateBehavior<>(
                        ImmutableMap.of(),
                        ImmutableSet.of(MemoryModuleType.INTERACTION_TARGET),
                        GateBehavior.OrderPolicy.ORDERED,
                        GateBehavior.RunningPolicy.RUN_ONE,
                        ImmutableList.of(Pair.of(new TradeWithVillager(), 1)) // GOSSIP TASK
                )),
                getFullLookBehavior(),
                Pair.of(99, UpdateActivityFromSchedule.create())
        );
    }

    public static ImmutableList<Pair<Integer, ? extends BehaviorControl<? super VillagerEntityMCA>>> getIdlePackage(float speedModifier) {
        return ImmutableList.of(
                Pair.of(1, new EnterFavoredBuildingTask(0.5f)),
                Pair.of(2, new com.ancientkira.mca.entity.ai.brain.tasks.StayWithFamilyTask(speedModifier)),
                Pair.of(3, new HotTubTask()),
                Pair.of(3, new RunOne<>(ImmutableList.of(
                        Pair.of(InteractWith.of(EntitiesMCA.PERSON, 8, MemoryModuleType.INTERACTION_TARGET, speedModifier, 2), 4),
                        Pair.of(InteractWith.of(EntityType.CAT, 8, MemoryModuleType.INTERACTION_TARGET, speedModifier, 2), 1),
                        Pair.of(VillageBoundRandomStroll.create(speedModifier), 1),
                        Pair.of(SetWalkTargetFromLookTarget.create(speedModifier, 2), 1),
                        Pair.of(new JumpOnBed(speedModifier), 1),
                        Pair.of(new DoNothing(30, 60), 1))
                )),
                Pair.of(3, new GiveGiftToHero(100)),
                Pair.of(3, SetLookAndInteract.create(EntityType.PLAYER, 4)),
                Pair.of(3, new ShowTradesToPlayer(400, 1600)),
                Pair.of(3, new GateBehavior<>(ImmutableMap.of(),
                        ImmutableSet.of(MemoryModuleType.INTERACTION_TARGET),
                        GateBehavior.OrderPolicy.ORDERED,
                        GateBehavior.RunningPolicy.RUN_ONE,
                        ImmutableList.of(
                                Pair.of(new TradeWithVillager(), 1))
                )),
                getFullLookBehavior(),
                Pair.of(99, UpdateActivityFromSchedule.create())
        );
    }

    public static ImmutableList<Pair<Integer, ? extends BehaviorControl<? super VillagerEntityMCA>>> getPanicPackage(float speedModifier) {
        float f = speedModifier * 1.5F;
        return ImmutableList.of(
                Pair.of(0, VillagerCalmDown.create()),
                Pair.of(1, SetWalkTargetAwayFrom.entity(MemoryModuleType.NEAREST_HOSTILE, f, 6, false)),
                Pair.of(1, SetWalkTargetAwayFrom.entity(MemoryModuleType.HURT_BY_ENTITY, f, 6, false)),
                Pair.of(3, VillageBoundRandomStroll.create(f, 2, 2)),
                // Fall back to omni-directional safe-ground escape when the narrow village-biased stroll cannot clear a local hazard.
                Pair.of(4, RandomStroll.stroll(f, 6, 4)),
                getMinimalLookBehavior()
        );
    }

    public static ImmutableList<Pair<Integer, ? extends BehaviorControl<? super VillagerEntityMCA>>> getPreRaidPackage(float speedModifier) {
        return ImmutableList.of(
                Pair.of(0, RingBell.create()),
                Pair.of(0, new RunOne<>(ImmutableList.of(
                        Pair.of(SetWalkTargetFromBlockMemory.create(MemoryModuleType.MEETING_POINT, speedModifier * 1.5F, 2, 150, 200), 6),
                        Pair.of(VillageBoundRandomStroll.create(speedModifier * 1.5F), 2))
                )),
                getMinimalLookBehavior(),
                Pair.of(99, ResetRaidStatus.create())
        );
    }

    public static ImmutableList<Pair<Integer, ? extends BehaviorControl<? super VillagerEntityMCA>>> getRaidPackage(float speedModifier) {
        return ImmutableList.of(
                Pair.of(0, new RunOne<>(ImmutableList.of(
                        Pair.of(MoveToSkySeeingSpot.create(speedModifier), 5),
                        Pair.of(VillageBoundRandomStroll.create(speedModifier * 1.1F), 2)
                ))),
                Pair.of(0, new CelebrateVillagersSurvivedRaid(600, 600)),
                Pair.of(2, LocateHidingPlace.create(24, speedModifier * 1.4F, 1)),
                getMinimalLookBehavior(),
                Pair.of(99, ResetRaidStatus.create())
        );
    }

    public static ImmutableList<Pair<Integer, ? extends BehaviorControl<? super VillagerEntityMCA>>> getHidePackage(float speedModifier) {
        return ImmutableList.of(
                Pair.of(0, SetHiddenState.create(15, 3)),
                Pair.of(1, LocateHidingPlace.create(32, speedModifier * 1.25F, 2)),
                getMinimalLookBehavior()
        );
    }

    public static ImmutableList<Pair<Integer, ? extends BehaviorControl<? super VillagerEntityMCA>>> getChorePackage() {
        return ImmutableList.of(
                Pair.of(0, new com.ancientkira.mca.entity.ai.brain.tasks.chore.MiningTask()),
                Pair.of(0, new ChoppingTask()),
                Pair.of(0, new FishingTask()),
                Pair.of(0, new HarvestingTask()),
                Pair.of(0, new HuntingTask())
        );
    }

    private static ImmutableList<Pair<Integer, ? extends BehaviorControl<? super VillagerEntityMCA>>> getAdventurerPackage(float speedModifier) {
        return ImmutableList.of(
                Pair.of(5, InteractWith.of(EntitiesMCA.PERSON, 8, MemoryModuleType.INTERACTION_TARGET, speedModifier, 2)),
                Pair.of(5, InteractWith.of(EntityType.CAT, 8, MemoryModuleType.INTERACTION_TARGET, speedModifier, 2)),
                Pair.of(5, VillageBoundRandomStroll.create(speedModifier)),
                Pair.of(5, SetWalkTargetFromLookTarget.create(speedModifier, 2)),
                Pair.of(5, new EnterBuildingTask("inn", 0.5f))
        );
    }

    private static ImmutableList<Pair<Integer, ? extends BehaviorControl<? super VillagerEntityMCA>>> getMercenaryPackage(float speedModifier) {
        return ImmutableList.of(
                Pair.of(5, VillageBoundRandomStroll.create(speedModifier)),
                Pair.of(5, SetWalkTargetFromLookTarget.create(speedModifier, 2))
        );
    }

    // Reference: VillagerTaskListProvider#createFreeFollowTask
    private static Pair<Integer, BehaviorControl<LivingEntity>> getFullLookBehavior() {
        return Pair.of(5, new RunOne<>(ImmutableList.of(
                Pair.of(SetEntityLookTarget.create(EntityType.CAT, 8.0F), 8),
                Pair.of(SetEntityLookTarget.create(EntityType.VILLAGER, 8.0F), 2),
                Pair.of(SetEntityLookTarget.create(EntityType.PLAYER, 8.0F), 2),
                Pair.of(SetEntityLookTarget.create(MobCategory.CREATURE, 8.0F), 1),
                Pair.of(SetEntityLookTarget.create(MobCategory.WATER_CREATURE, 8.0F), 1),
                Pair.of(SetEntityLookTarget.create(MobCategory.WATER_AMBIENT, 8.0F), 1),
                Pair.of(SetEntityLookTarget.create(MobCategory.MONSTER, 8.0F), 1),
                Pair.of(new DoNothing(30, 60), 2)))
        );
    }

    // Reference: VillagerTaskListProvider#createBusyFollowTask
    private static Pair<Integer, BehaviorControl<LivingEntity>> getMinimalLookBehavior() {
        return Pair.of(5, new RunOne<>(ImmutableList.of(
                Pair.of(SetEntityLookTarget.create(EntityType.VILLAGER, 8.0F), 2),
                Pair.of(SetEntityLookTarget.create(EntityType.PLAYER, 8.0F), 2),
                Pair.of(new DoNothing(30, 60), 8)))
        );
    }
}
