package com.ancientkira.mca.entity.ai.chatAI.modules;

import com.ancientkira.mca.entity.VillagerEntityMCA;
import com.ancientkira.mca.entity.VillagerLike;
import com.ancientkira.mca.entity.ai.Genetics;
import com.ancientkira.mca.entity.ai.Messenger;
import com.ancientkira.mca.server.world.data.PlayerSaveData;
import com.ancientkira.mca.util.InventoryUtils;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.animal.sheep.Sheep;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

public final class PerceptionModule {
    private static final int BLOCK_RADIUS = 8;
    private static final int ENTITY_RADIUS = 16;
    private static final int MAX_BLOCK_TYPES = 18;
    private static final int MAX_BLOCK_CHECKS = 384;

    private PerceptionModule() {
    }

    public static void apply(List<String> input, VillagerEntityMCA villager, ServerPlayer player) {
        if (!(villager.level() instanceof ServerLevel level)) return;
        Map<String, Long> inventory = new LinkedHashMap<>();
        InventoryUtils.stream(villager.getInventory()).filter(stack -> !stack.isEmpty())
                .forEach(stack -> inventory.merge(itemId(stack), (long) stack.getCount(), Long::sum));
        input.add("Your inventory, excluding equipped items: " + (inventory.isEmpty() ? "empty"
                : String.join(", ", inventory.entrySet().stream()
                        .map(entry -> entry.getValue() + " × " + entry.getKey()).toList())) + ".");
        input.add("Your appearance: " + appearance(villager, true) + ".");
        input.add("You recognize all visible items and blocks by their exact Minecraft names (including command blocks, redstone, and technical blocks); when asked what someone is holding or looking at, state its plain name directly.");

        BlockPos origin = villager.blockPosition();
        BlockPos floor = villager.getBlockPosBelowThatAffectsMyMovement();
        if (villager.onGround() && level.hasChunkAt(floor)) {
            input.add("Block directly underfoot: " + BuiltInRegistries.BLOCK.getKey(level.getBlockState(floor).getBlock()) + ".");
        }
        List<String> blocks = visibleBlocks(level, villager, origin);
        input.add("Nearby visible block sample (offsets are east, up, south): "
                + (blocks.isEmpty() ? "none observed" : String.join(", ", blocks)) + ".");

        var entities = level.getEntities(villager, villager.getBoundingBox().inflate(ENTITY_RADIUS),
                other -> other.isAlive() && !other.isSpectator() && !other.isInvisible()
                        && villager.distanceToSqr(other) <= ENTITY_RADIUS * ENTITY_RADIUS);
        var visible = entities.stream()
                .sorted(Comparator.<Entity, Boolean>comparing(entity -> entity != player)
                        .thenComparingDouble(villager::distanceToSqr))
                .limit(48)
                .filter(entity -> villager.hasLineOfSight(entity))
                .limit(12).toList();
        input.add("Nearby visible entities: " + (visible.isEmpty() ? "none observed" : ""));
        for (Entity entity : visible) {
            String name = entity instanceof ServerPlayer nearbyPlayer ? Messenger.getName(nearbyPlayer)
                    : entity.getName().getString();
            input.add("- " + name + " (" + BuiltInRegistries.ENTITY_TYPE.getKey(entity.getType()) + ") at "
                    + offset(origin, entity.blockPosition()) + ": " + appearance(entity, false) + ".");
        }
    }

    private static List<String> visibleBlocks(ServerLevel level, VillagerEntityMCA villager, BlockPos origin) {
        Vec3 eye = villager.getEyePosition();
        var candidates = BlockPos.betweenClosedStream(origin.offset(-BLOCK_RADIUS, -4, -BLOCK_RADIUS),
                        origin.offset(BLOCK_RADIUS, 4, BLOCK_RADIUS))
                .filter(pos -> eye.distanceToSqr(Vec3.atCenterOf(pos)) <= BLOCK_RADIUS * BLOCK_RADIUS)
                .map(BlockPos::immutable)
                .sorted(Comparator.comparingDouble(pos -> eye.distanceToSqr(Vec3.atCenterOf(pos))))
                .iterator();
        Map<String, String> observed = new LinkedHashMap<>();
        int checks = 0;
        while (candidates.hasNext() && checks < MAX_BLOCK_CHECKS && observed.size() < MAX_BLOCK_TYPES) {
            BlockPos pos = candidates.next();
            if (!level.hasChunkAt(pos)) continue;
            var state = level.getBlockState(pos);
            if (state.isAir()) continue;
            String id = BuiltInRegistries.BLOCK.getKey(state.getBlock()).toString();
            if (observed.containsKey(id)) continue;
            checks++;
            var hit = level.clip(new ClipContext(eye, Vec3.atCenterOf(pos), ClipContext.Block.COLLIDER,
                    ClipContext.Fluid.NONE, villager));
            if (hit.getType() == HitResult.Type.MISS || hit.getBlockPos().equals(pos)) {
                observed.put(id, id + " at " + offset(origin, pos));
            }
        }
        return List.copyOf(observed.values());
    }

    private static String appearance(Entity entity, boolean villagerSelf) {
        List<String> details = new ArrayList<>();
        details.add(String.format(Locale.ROOT, "%.2f blocks tall", entity.getBbHeight()));
        if (entity instanceof VillagerLike<?> person) {
            details.add(person.getAgeState().name().toLowerCase(Locale.ROOT));
            details.add("presentation " + person.getGenetics().getGender().name().toLowerCase(Locale.ROOT));
            addAsset(details, "skin", person.getSkin());
            if (person.getSkin().isBlank()) {
                details.add(String.format(Locale.ROOT, "natural skin melanin %.2f",
                        person.getGenetics().getGene(Genetics.MELANIN)));
            }
            addAsset(details, "clothes", person.getClothes());
            addAsset(details, "classic skin", person.getClassicSkin());
            addAsset(details, "hat", person.getAccessory(0));
            addAsset(details, "glasses", person.getAccessory(1));
            addAsset(details, "face accessory", person.getAccessory(2));
            addAsset(details, "back accessory", person.getAccessory(3));
            addAsset(details, "hair", person.getHairStyleId().isBlank() ? person.getHair() : person.getHairStyleId());
            addDye(details, "skin dye", person.getSkinDye(), 0xFF000000);
            addDye(details, "hair dye", person.getHairDye(), 0xFF000000);
            addDye(details, "right eye dye", person.getEyeDye(), 0xFFFFFFFF);
            addDye(details, "left eye dye", person.getEyeLeftDye(), 0xFFFFFFFF);
        } else if (entity instanceof ServerPlayer player) {
            var profile = PlayerSaveData.get(player).getEntityData();
            var mca = profile.getCompound(VillagerEntityMCA.MCA_DATA_KEY).orElse(profile);
            var model = VillagerLike.PlayerModel.byId(mca.getIntOr("PlayerModel",
                    profile.getIntOr("PlayerModel", VillagerLike.PlayerModel.VANILLA.ordinal())));
            details.add("model " + model.name().toLowerCase(Locale.ROOT));
            if (model != VillagerLike.PlayerModel.VANILLA) {
                addAsset(details, "MCA skin", mca.getStringOr("Skin", ""));
                addAsset(details, "MCA classic skin", mca.getStringOr("ClassicSkin", ""));
                addAsset(details, "MCA clothes", mca.getStringOr("Clothes", ""));
                addAsset(details, "MCA hair", mca.getStringOr("HairStyle", mca.getStringOr("Hair", "")));
                addDye(details, "MCA skin dye", mca.getIntOr("SkinColor", 0xFF000000), 0xFF000000);
                addDye(details, "MCA hair dye", mca.getIntOr("HairColor", 0xFF000000), 0xFF000000);
                addDye(details, "MCA eye dye", mca.getIntOr("EyeColor", 0xFFFFFFFF), 0xFFFFFFFF);
            }
        } else if (entity instanceof Sheep sheep) {
            details.add(sheep.isSheared() ? "sheared" : sheep.getColor().getName() + " fleece");
        } else if (entity instanceof ItemEntity item) {
            details.add("dropped " + stack(item.getItem()));
        }
        if (entity instanceof LivingEntity living) {
            if (living.isBaby() && !(living instanceof VillagerLike<?>)) details.add("young");
            if (living.isSleeping()) details.add("sleeping");
            details.add(equipment(living, entity instanceof VillagerEntityMCA && villagerSelf));
        }
        return String.join(", ", details);
    }

    private static void addAsset(List<String> details, String label, String id) {
        if (!id.isBlank()) details.add(label + " asset " + id);
    }

    private static void addDye(List<String> details, String label, int color, int defaultColor) {
        if (color != defaultColor) details.add(label + " #" + java.util.HexFormat.of().toHexDigits(color & 0xFFFFFF, 6));
    }

    private static String equipment(LivingEntity entity, boolean showEmptySlots) {
        List<String> slots = new ArrayList<>();
        addEquipment(slots, "main hand", entity.getMainHandItem(), showEmptySlots);
        addEquipment(slots, "offhand", entity.getOffhandItem(), showEmptySlots);
        addEquipment(slots, "head", entity.getItemBySlot(EquipmentSlot.HEAD), showEmptySlots);
        addEquipment(slots, "chest", entity.getItemBySlot(EquipmentSlot.CHEST), showEmptySlots);
        addEquipment(slots, "legs", entity.getItemBySlot(EquipmentSlot.LEGS), showEmptySlots);
        addEquipment(slots, "feet", entity.getItemBySlot(EquipmentSlot.FEET), showEmptySlots);
        addEquipment(slots, "body", entity.getItemBySlot(EquipmentSlot.BODY), false);
        return "equipment: " + (slots.isEmpty() ? "none visible" : String.join(", ", slots));
    }

    private static void addEquipment(List<String> slots, String slot, ItemStack stack, boolean showEmptySlots) {
        if (showEmptySlots || !stack.isEmpty()) slots.add(slot + " " + stack(stack));
    }

    private static String stack(ItemStack stack) {
        return stack.isEmpty() ? "empty" : stack.getCount() + " × " + itemId(stack);
    }

    private static String itemId(ItemStack stack) {
        return BuiltInRegistries.ITEM.getKey(stack.getItem()).toString();
    }

    private static String offset(BlockPos origin, BlockPos pos) {
        return "(" + (pos.getX() - origin.getX()) + ", " + (pos.getY() - origin.getY()) + ", "
                + (pos.getZ() - origin.getZ()) + ")";
    }
}
