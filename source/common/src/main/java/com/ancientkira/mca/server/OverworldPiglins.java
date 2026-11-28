package com.ancientkira.mca.server;

import com.ancientkira.mca.Config;
import com.ancientkira.mca.block.TombstoneBlock;
import com.ancientkira.mca.entity.VillagerEntityMCA;
import com.ancientkira.mca.server.world.data.FamilyTree;
import com.ancientkira.mca.server.world.data.GraveyardManager;
import com.ancientkira.mca.entity.ai.brain.sensor.GuardEnemiesSensor;
import com.ancientkira.mca.network.Network;
import com.ancientkira.mca.network.s2c.VillagerMessage;
import com.ancientkira.mca.server.world.data.Village;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ItemParticleOption;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.npc.villager.Villager;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.ConversionParams;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.memory.MemoryModuleType;
import net.minecraft.world.entity.ai.memory.WalkTarget;
import net.minecraft.world.entity.ai.util.LandRandomPos;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.entity.monster.Zoglin;
import net.minecraft.world.entity.monster.hoglin.Hoglin;
import net.minecraft.world.entity.monster.piglin.AbstractPiglin;
import net.minecraft.world.entity.monster.piglin.Piglin;
import net.minecraft.world.entity.monster.piglin.PiglinBrute;
import net.minecraft.world.entity.animal.golem.IronGolem;
import net.minecraft.world.entity.monster.zombie.Zombie;
import net.minecraft.world.entity.monster.zombie.ZombifiedPiglin;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;

import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.WeakHashMap;

public final class OverworldPiglins {
    public static final String HOME_TAG_PREFIX = "mca_piglin_home:";
    private static final String OVERWORLD_ORIGIN = "mca_piglin_overworld_origin";
    private static final String NETHER_ORIGIN = "mca_piglin_nether_origin";
    private static final String CURED = "mca_cured_piglin";
    private static final String VILLAGE_TAG_PREFIX = "mca_piglin_village:";
    private static final String PIG_ORIGIN = "mca_zombified_from_pig";
    private static final String BRUTE_ORIGIN = "mca_zombified_from_brute";
    private static final String CURED_HOGLIN = "mca_cured_hoglin";
    private static final String CURE_TIMER = "mca_piglin_cure:";

    public static BlockPos getHome(AbstractPiglin piglin) {
        for (String tag : piglin.entityTags()) {
            if (isLocalHomeTag(piglin.level(), tag)) {
                String[] parts = tag.substring(Math.max(HOME_TAG_PREFIX.length(), tag.lastIndexOf('|') + 1)).split(",");
                if (parts.length == 3) {
                    try {
                        return new BlockPos(Integer.parseInt(parts[0]), Integer.parseInt(parts[1]), Integer.parseInt(parts[2]));
                    } catch (NumberFormatException ignored) {}
                }
            }
        }
        return null;
    }

    private static String localHomePrefix(Level level) {
        return HOME_TAG_PREFIX + level.dimension().identifier() + "|";
    }

    private static boolean isLocalHomeTag(Level level, String tag) {
        return tag.startsWith(localHomePrefix(level)) || level.dimension() == Level.OVERWORLD
                && tag.startsWith(HOME_TAG_PREFIX) && !tag.contains("|");
    }

    public static boolean setHome(ServerPlayer player, AbstractPiglin piglin) {
        if (!(piglin.level() instanceof ServerLevel world) || !resident(piglin)) return false;
        var poiManager = world.getPoiManager();
        BlockPos oldHome = getHome(piglin);
        var claimed = poiManager.take(
                poi -> poi.is(net.minecraft.world.entity.ai.village.poi.PoiTypes.HOME),
                (poi, pos) -> PiglinSleep.freeBed(world, pos) && !com.ancientkira.mca.server.world.data.PlayerBedClaims.isBedOwnedByOther(world, pos, piglin.getUUID()) && com.ancientkira.mca.server.world.data.VillageManager.get(world).findNearestVillage(pos, 64)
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
        BlockPos newHome = claimed.get();
        if (oldHome != null && !oldHome.equals(newHome)) {
            poiManager.release(oldHome);
        }
        for (String tag : new java.util.ArrayList<>(piglin.entityTags())) {
            if (isLocalHomeTag(world, tag)) piglin.removeTag(tag);
        }
        piglin.addTag(localHomePrefix(world) + newHome.getX() + "," + newHome.getY() + "," + newHome.getZ());
        world.playSound(null, player.getX(), player.getY(), player.getZ(),
                SoundEvents.PLAYER_LEVELUP, net.minecraft.sounds.SoundSource.PLAYERS, 0.5F, 1.2F);
        player.sendSystemMessage(Component.translatable("interaction.sethome.success"));
        return true;
    }

    private static final Map<AbstractPiglin, Warning> WARNINGS = new WeakHashMap<>();

    private static final Map<AbstractPiglin, PlayerAlert> PLAYER_ALERTS = new com.google.common.collect.MapMaker().weakKeys().makeMap();
    private static final Map<AbstractPiglin, Long> LAST_COMBAT_SPEECH = new WeakHashMap<>();

    public static void sayGuardStuff(AbstractPiglin piglin, String phrase, Object... params) {
        if (!resident(piglin) || !piglin.isAlive() || piglin.level().isClientSide() || !(piglin.level() instanceof ServerLevel level)) return;
        MutableComponent prefix = Component.literal(Config.getInstance().villagerChatPrefix)
                .append(piglin.getDisplayName())
                .append(": ");
        for (Player player : level.getEntitiesOfClass(Player.class, piglin.getBoundingBox().inflate(20))) {
            float dist = player.distanceTo(piglin);
            Component message = Component.translatable(phrase, params).withStyle(dist < 10 ? net.minecraft.ChatFormatting.WHITE : net.minecraft.ChatFormatting.GRAY);
            VillagerMessage msg = new VillagerMessage(prefix, message, piglin.getUUID(), false, java.util.concurrent.ThreadLocalRandom.current().nextLong());
            if (player instanceof ServerPlayer serverPlayer) {
                Network.sendToPlayer(msg, serverPlayer);
            }
        }
    }

    public static void tickRegeneration(AbstractPiglin piglin) {
        if (!resident(piglin) || !piglin.isAlive()) return;
        if (piglin.getHealth() < piglin.getMaxHealth()) {
            if (piglin.isSleeping()) {
                if (piglin.tickCount % 40 == 0) {
                    piglin.heal(1.0F);
                }
            } else {
                if (piglin.tickCount % 200 == 0) {
                    piglin.heal(1.0F);
                }
            }
        }
    }

    public static void tickCombatSpeech(AbstractPiglin piglin) {
        if (!resident(piglin) || !piglin.isAlive() || !(piglin.level() instanceof ServerLevel world)) return;
        boolean inCombat = piglin.getTarget() != null || piglin.getBrain().hasMemoryValue(net.minecraft.world.entity.ai.memory.MemoryModuleType.ATTACK_TARGET);
        if (!inCombat) return;

        long now = world.getGameTime();
        Long last = LAST_COMBAT_SPEECH.get(piglin);
        if (last != null && now - last < 120) return;

        boolean isBrute = piglin instanceof PiglinBrute;
        float retreatThreshold = isBrute ? 0.15F : 0.35F;

        if (piglin.getHealth() <= piglin.getMaxHealth() * retreatThreshold) {
            sayGuardStuff(piglin, "villager.retreat");
            LAST_COMBAT_SPEECH.put(piglin, now);
        } else if (piglin.getRandom().nextFloat() < (isBrute ? 0.4F : 0.25F)) {
            sayGuardStuff(piglin, "villager.attack");
            LAST_COMBAT_SPEECH.put(piglin, now);
        }
    }

    private record Warning(UUID offender, int count) {}
    private record PlayerAlert(UUID offender, long expires) {}

    private OverworldPiglins() {
    }

    public static boolean usesVillageRules(Level level) {
        return level.dimension() == Level.OVERWORLD || isSift(level);
    }

    private static boolean isSift(Level level) {
        var id = level.dimension().identifier();
        return id.getNamespace().equals("the_sift")
                || id.getNamespace().equals("minecraft") && id.getPath().equals("the_sift");
    }

    public static boolean rotsInSift(AbstractPiglin piglin) {
        return isSift(piglin.level()) && fromNether(piglin);
    }

    public static boolean resident(LivingEntity entity) {
        return entity instanceof AbstractPiglin piglin && usesVillageRules(entity.level()) && fromOverworld(piglin);
    }

    public static void rememberOrigin(AbstractPiglin piglin) {
        if (piglin.level().isClientSide() || piglin.entityTags().contains(OVERWORLD_ORIGIN)
                || piglin.entityTags().contains(NETHER_ORIGIN)) return;
        if (usesVillageRules(piglin.level())) {
            piglin.addTag(OVERWORLD_ORIGIN);
            grantZombificationProtection(piglin);
        } else if (piglin.level().dimension() == Level.NETHER) {
            piglin.addTag(NETHER_ORIGIN);
        }
    }

    public static boolean rival(AbstractPiglin piglin, LivingEntity target) {
        if (!(target instanceof AbstractPiglin other) || piglin.level() != other.level()) return false;
        return fromOverworld(piglin) && fromNether(other) || fromNether(piglin) && fromOverworld(other);
    }

    private static boolean fromOverworld(AbstractPiglin piglin) {
        return piglin.entityTags().contains(OVERWORLD_ORIGIN)
                || !piglin.entityTags().contains(NETHER_ORIGIN) && usesVillageRules(piglin.level());
    }

    private static boolean fromNether(AbstractPiglin piglin) {
        return piglin.entityTags().contains(NETHER_ORIGIN)
                || !piglin.entityTags().contains(OVERWORLD_ORIGIN) && piglin.level().dimension() == Level.NETHER;
    }

    public static Optional<LivingEntity> visibleRival(AbstractPiglin piglin) {
        if (piglin.isBaby() || piglin.isSleeping()) return Optional.empty();
        return Optional.ofNullable(piglin.getBrain().getMemoryInternal(
                        net.minecraft.world.entity.ai.memory.MemoryModuleType.NEAREST_VISIBLE_LIVING_ENTITIES))
                .flatMap(memory -> memory.flatMap(visible -> visible.findClosest(
                        target -> rival(piglin, target) && piglin.canAttack(target))));
    }

    public static boolean hasAppleImmunity(AbstractPiglin piglin) {
        return piglin.entityTags().contains(CURED);
    }

    public static boolean grantZombificationProtection(Mob mob) {
        if (!(mob instanceof AbstractPiglin piglin) || !piglin.addTag(CURED)) return false;
        piglin.setPersistenceRequired();
        piglin.setImmuneToZombification(true);
        return true;
    }

    public static boolean feedGoldenApple(ServerLevel world, AbstractPiglin piglin) {
        if (!piglin.isAlive() || piglin.level() != world || !grantZombificationProtection(piglin)) return false;
        piglin.playSound(SoundEvents.GENERIC_EAT.value(), 1.0F, 1.0F);
        world.sendParticles(new ItemParticleOption(ParticleTypes.ITEM, Items.GOLDEN_APPLE),
                piglin.getX(), piglin.getEyeY(), piglin.getZ(), 8, 0.15, 0.12, 0.15, 0.02);
        return true;
    }

    public static boolean warm(ServerLevel world, AbstractPiglin piglin) {
        var village = Village.findNearest(piglin).filter(v -> v.isWithinBorder(piglin)).orElse(null);
        if (village == null) return false;
        BlockPos feet = piglin.blockPosition();
        for (BlockPos pos : BlockPos.betweenClosed(feet.offset(-10, -4, -10), feet.offset(10, 4, 10))) {
            if (!world.hasChunkAt(pos) || !village.isWithinBorder(pos, 0)) continue;
            var state = world.getBlockState(pos);
            if (state.getFluidState().is(FluidTags.LAVA) || state.is(Blocks.FIRE)
                    || state.is(Blocks.SOUL_FIRE) || state.is(Blocks.MAGMA_BLOCK)
                    || state.hasProperty(BlockStateProperties.LIT) && state.getValue(BlockStateProperties.LIT)
                    && (state.is(Blocks.CAMPFIRE) || state.is(Blocks.SOUL_CAMPFIRE)
                    || state.is(Blocks.FURNACE) || state.is(Blocks.SMOKER) || state.is(Blocks.BLAST_FURNACE))) return true;
        }
        return false;
    }

    public static void recordDeath(ServerLevel world, AbstractPiglin piglin) {
        NativeSocial.name(piglin);
        var node = FamilyTree.get(world).getOrCreate(piglin);
        if (node.isDeceased()) return;

        Corpses.beginDeath(piglin);
        node.setRevivalData(piglin);
        node.setDeceased(true);
        GraveyardManager.get(world).findNearest(piglin.blockPosition(), GraveyardManager.TombstoneState.EMPTY, 10)
                .ifPresent(pos -> {
                    if (world.getBlockEntity(pos) instanceof TombstoneBlock.Data grave && !grave.hasEntity()) {
                        grave.setEntity(piglin);
                    }
                });
    }

    public static void rememberLightningPig(Mob converted) {
        converted.addTag(PIG_ORIGIN);
    }

    public static void rememberZombifiedType(AbstractPiglin piglin) {
        if (piglin instanceof PiglinBrute) piglin.addTag(BRUTE_ORIGIN);
        else piglin.removeTag(BRUTE_ORIGIN);
    }

    public static void onHurt(ServerLevel world, LivingEntity victim, LivingEntity attacker) {

        if (!(victim instanceof Villager || resident(victim))
                || victim instanceof com.ancientkira.mca.entity.VillagerEntityMCA person && person.isHostile()) return;

        if (!(victim instanceof VillagerEntityMCA)) {
            VillagerEntityMCA.notifyNearbyGuards(world, victim, attacker, 0);
        }
        AbstractPiglin speaker = null;
        for (AbstractPiglin guard : world.getEntitiesOfClass(AbstractPiglin.class, victim.getBoundingBox().inflate(32),
                piglin -> resident(piglin) && piglin.isAlive() && !piglin.isBaby() && !piglin.isNoAi()
                        && piglin.distanceToSqr(victim) <= 32 * 32)) {
            if (attacker instanceof ServerPlayer player) {
                if (player.isCreative() || player.isSpectator() || family(guard, player)) continue;
                Warning previous = WARNINGS.get(guard);
                int count = previous != null && previous.offender().equals(player.getUUID()) ? previous.count() + 1 : 1;
                // Piglin brutes are more strict than piglins like in vanilla: zero tolerance for attacks on villagers/piglins!
                if (!victim.isAlive() || guard instanceof PiglinBrute) count = Math.max(count, 3);
                WARNINGS.put(guard, new Warning(player.getUUID(), Math.min(count, 3)));
                if (count > 2) alert(guard, player);
                else if (speaker == null || guard.distanceToSqr(player) < speaker.distanceToSqr(player)) speaker = guard;
            } else if (guardEnemy(guard, attacker)) {
                alert(guard, attacker);
            }
        }
        if (speaker != null && attacker instanceof ServerPlayer player) {
            sayGuardStuff(speaker, "villager.warning");
        }
    }

    public static void alert(AbstractPiglin piglin, LivingEntity offender) {
        if (!resident(piglin) || piglin.isBaby() || !offender.isAlive() || offender.level() != piglin.level()
                || piglin.isAlliedTo(offender) || GolemPolice.prisoner(offender) || family(piglin, offender)) return;
        if (offender instanceof ZombifiedPiglin zp && InfirmaryCare.isZombifiedPiglinPatient(zp)) return;
        if (offender instanceof Player player) {
            if (player.isCreative() || player.isSpectator()) return;
            PLAYER_ALERTS.put(piglin, new PlayerAlert(player.getUUID(), piglin.level().getGameTime() + 600));
        } else if (!piglin.canAttack(offender)) {
            return;
        }
        Long last = LAST_COMBAT_SPEECH.get(piglin);
        long now = piglin.level().getGameTime();
        if (last == null || now - last >= 100) {
            sayGuardStuff(piglin, "villager.attack");
            LAST_COMBAT_SPEECH.put(piglin, now);
        }
        piglin.getBrain().setMemoryWithExpiry(net.minecraft.world.entity.ai.memory.MemoryModuleType.ANGRY_AT,
                offender.getUUID(), 600);
    }

    public static boolean blocksAttack(LivingEntity attacker, LivingEntity target) {
        if (target == null) return false;
        if (resident(target) && friendlyGolem(attacker)) return true;
        if (!(attacker instanceof AbstractPiglin piglin) || !resident(piglin)) return false;
        if (target instanceof Player player) {
            PlayerAlert alert = PLAYER_ALERTS.get(piglin);
            return alert == null || alert.expires() <= piglin.level().getGameTime()
                    || !alert.offender().equals(player.getUUID()) || player.isCreative() || player.isSpectator();
        }
        return friendlyGolem(target) || resident(target) && !rival(piglin, target) || target instanceof Villager
                && !(target instanceof com.ancientkira.mca.entity.VillagerEntityMCA person && person.isHostile());
    }

    private static boolean friendlyGolem(LivingEntity entity) {
        return entity instanceof IronGolem golem && !GolemAllies.raider(golem)
                && !com.ancientkira.mca.compat.HostileGolemCompat.hostile(golem);
    }

    private static boolean family(AbstractPiglin piglin, LivingEntity other) {
        return piglin.level() instanceof ServerLevel world
                && com.ancientkira.mca.server.world.data.FamilyTree.get(world).getOrEmpty(piglin.getUUID())
                .filter(family -> family.isFamilyMember(other.getUUID())).isPresent();
    }

    public static boolean guardEnemy(AbstractPiglin piglin, LivingEntity entity) {
        if (rival(piglin, entity)) return !piglin.isBaby() && piglin.canAttack(entity);
        if (entity instanceof ZombifiedPiglin zp && InfirmaryCare.isZombifiedPiglinPatient(zp)) return false;
        return entity != piglin && !(entity instanceof Player) && !resident(entity)
                && !(entity instanceof net.minecraft.world.entity.npc.villager.Villager
                && !(entity instanceof com.ancientkira.mca.entity.VillagerEntityMCA person && person.isHostile()))
                && GuardEnemiesSensor.isGuardEnemy(entity, piglin) && piglin.canAttack(entity);
    }

    private static String cureTimer(Mob mob) {
        return mob.entityTags().stream().filter(tag -> tag.startsWith(CURE_TIMER)).findFirst().orElse(null);
    }

    public static boolean interact(Mob mob, Player player, InteractionHand hand) {
        var apple = player.getItemInHand(hand);
        if (!apple.is(Items.GOLDEN_APPLE)) return false;
        if (mob instanceof AbstractPiglin piglin && piglin.isAlive()) {
            if (piglin.level() instanceof ServerLevel world && feedGoldenApple(world, piglin)) {
                apple.consume(1, player);
            }
            return true;
        }
        if (mob instanceof Hoglin hoglin && hoglin.isAlive()) {
            if (mob.level() instanceof ServerLevel world && protectHoglin(hoglin)) {
                apple.consume(1, player);
                hoglin.playSound(SoundEvents.GENERIC_EAT.value(), 1.0F, 1.0F);
                world.sendParticles(new ItemParticleOption(ParticleTypes.ITEM, Items.GOLDEN_APPLE),
                        hoglin.getX(), hoglin.getEyeY(), hoglin.getZ(), 8, 0.15, 0.12, 0.15, 0.02);
            }
            return true;
        }
        if (!(mob instanceof ZombifiedPiglin || mob instanceof Zoglin) || !mob.isAlive()) return false;
        if (cureTimer(mob) != null) return true;
        if (!mob.hasEffect(MobEffects.WEAKNESS)) return false;
        if (mob.level() instanceof ServerLevel world) {
            int duration = 3600 + mob.getRandom().nextInt(2401);
            mob.addTag(CURE_TIMER + (world.getServer().overworld().getGameTime() + duration));
            mob.setPersistenceRequired();
            mob.removeEffect(MobEffects.WEAKNESS);
            mob.addEffect(new MobEffectInstance(MobEffects.STRENGTH, duration, Math.max(0, world.getDifficulty().getId() - 1)));
            apple.consume(1, player);
            world.levelEvent(1027, mob.blockPosition(), 0);
        }
        return true;
    }

    private static boolean protectHoglin(Hoglin hoglin) {
        if (!hoglin.addTag(CURED_HOGLIN)) return false;
        hoglin.setImmuneToZombification(true);
        hoglin.setPersistenceRequired();
        return true;
    }

    public static boolean onLethalZombieHit(LivingEntity victim, net.minecraft.world.damagesource.DamageSource source) {
        if (!(victim instanceof AbstractPiglin piglin) || !(piglin.level() instanceof ServerLevel world)
                || !(source.getEntity() instanceof Zombie) || piglin.isRemoved()) return false;
        if (!resident(piglin) && !hasAppleImmunity(piglin)) return false;
        rememberZombifiedType(piglin);
        var converted = piglin.convertTo(EntityType.ZOMBIFIED_PIGLIN, ConversionParams.single(piglin, true, true), zombie -> {
            zombie.removeTag(CURED);
            zombie.setBaby(piglin.isBaby());
            zombie.setHealth(zombie.getMaxHealth());
            zombie.setPersistenceRequired();
            world.levelEvent(1026, zombie.blockPosition(), 0);
        });
        return converted != null;
    }

    private static void keepNearVillage(ServerLevel world, AbstractPiglin piglin) {
        if (!resident(piglin) || !piglin.isAlive() || piglin.isSleeping() || piglin.isNoAi()
                || piglin.isPassenger() || piglin.isLeashed() || NativeSocial.hasMovementOrConversation(piglin)
                || piglin.getBrain().hasMemoryValue(MemoryModuleType.ATTACK_TARGET)
                || piglin.getBrain().hasMemoryValue(MemoryModuleType.AVOID_TARGET)) return;

        String prefix = VILLAGE_TAG_PREFIX + world.dimension().identifier() + "|";
        String binding = piglin.entityTags().stream().filter(tag -> tag.startsWith(prefix)).findFirst().orElse(null);
        var villages = com.ancientkira.mca.server.world.data.VillageManager.get(world);
        BlockPos feet = piglin.blockPosition();
        BlockPos home = getHome(piglin);
        Village village = home == null ? null : villages.findNearestVillage(home, 0).orElse(null);
        if (village == null && binding != null) {
            String savedId = binding.substring(prefix.length());
            village = villages.findVillages(candidate -> Integer.toString(candidate.getId()).equals(savedId)).findFirst().orElse(null);
        }
        if (village == null) village = villages.findNearestVillage(feet, 16).orElse(null);
        if (village == null) return;

        String currentBinding = prefix + village.getId();
        if (!currentBinding.equals(binding)) {
            if (binding != null) piglin.removeTag(binding);
            piglin.addTag(currentBinding);
        }

        var brain = piglin.getBrain();
        var walk = brain.getMemory(MemoryModuleType.WALK_TARGET).orElse(null);
        boolean inside = village.isWithinBorder(feet, 4);
        if (walk != null) {
            BlockPos destination = walk.getTarget().currentBlockPosition();
            if (village.isWithinBorder(destination, 4)
                    || !inside && destination.distSqr(village.getCenter()) < feet.distSqr(village.getCenter())) return;
            brain.eraseMemory(MemoryModuleType.WALK_TARGET);
            piglin.getNavigation().stop();
        }
        if (inside) return;

        Vec3 center = Vec3.atBottomCenterOf(home != null ? home : village.getCenter());
        Vec3 step = LandRandomPos.getPosTowards(piglin, 12, 5, center);
        if (step != null && step.distanceToSqr(center) < piglin.position().distanceToSqr(center)) {
            brain.setMemory(MemoryModuleType.WALK_TARGET, new WalkTarget(step, 0.65F, 1));
        }
    }

    public static void tick(Mob mob) {
        if (mob instanceof AbstractPiglin piglin && !mob.level().isClientSide()) {
            rememberOrigin(piglin);
            if (piglin.isAlive() && piglin.level().dimension() == Level.NETHER
                    && fromOverworld(piglin) && piglin.getRemainingFireTicks() <= 20) {
                // Renew the flame without resetting Minecraft's fire damage interval every tick.
                piglin.setRemainingFireTicks(40);
            }
            if (resident(piglin) && !piglin.isPersistenceRequired()) {
                piglin.setPersistenceRequired();
            }
            if (hasAppleImmunity(piglin)) {
                piglin.setImmuneToZombification(true);
            }
            if (mob.tickCount % 10 == 0 && mob.level() instanceof ServerLevel world) {
                keepNearVillage(world, piglin);
            }
            tickRegeneration(piglin);
            tickCombatSpeech(piglin);
        }
        if (mob instanceof ZombifiedPiglin zombified && mob.isAlive() && mob.level() instanceof ServerLevel) {
            InfirmaryCare.tickZombifiedPiglin(zombified);
        }
        if (!(mob instanceof ZombifiedPiglin || mob instanceof Zoglin) || !mob.isAlive() || !(mob.level() instanceof ServerLevel world)) return;
        String timer = cureTimer(mob);
        if (timer == null) return;
        long end;
        try {
            end = Long.parseLong(timer.substring(CURE_TIMER.length()));
        } catch (NumberFormatException invalid) {
            mob.removeTag(timer);
            return;
        }
        if (world.getServer().overworld().getGameTime() < end) return;
        if (mob instanceof ZombifiedPiglin zombified) InfirmaryCare.dischargeZombifiedPiglin(zombified);
        boolean wasPig = mob.entityTags().contains(PIG_ORIGIN);
        EntityType<? extends Mob> type;
        if (mob instanceof Zoglin) type = EntityType.HOGLIN;
        else if (wasPig) type = EntityType.PIG;
        else type = mob.entityTags().contains(BRUTE_ORIGIN) ? EntityType.PIGLIN_BRUTE : EntityType.PIGLIN;

        boolean baby = mob.isBaby();
        mob.convertTo(type, ConversionParams.single(mob, !wasPig, true), cured -> {
            cured.removeTag(timer);
            cured.removeTag(BRUTE_ORIGIN);
            cured.removeTag(PIG_ORIGIN);
            cured.setBaby(baby);
            if (cured instanceof Hoglin hoglin) protectHoglin(hoglin);
            else grantZombificationProtection(cured);
            cured.removeEffect(MobEffects.STRENGTH);
            cured.addEffect(new MobEffectInstance(MobEffects.NAUSEA, 200));
            cured.setPersistenceRequired();
            world.levelEvent(1027, cured.blockPosition(), 0);
        });
    }
}
