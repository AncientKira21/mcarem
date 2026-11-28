package com.ancientkira.mcarem.server;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Ageable;
import org.bukkit.entity.Entity;
import org.bukkit.entity.IronGolem;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Mob;
import org.bukkit.entity.PiglinAbstract;
import org.bukkit.entity.Player;
import org.bukkit.entity.Villager;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataContainer;
import org.bukkit.persistence.PersistentDataType;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Random;
import java.util.UUID;

public final class VillagerProfileManager {
    private static final String[] FIRST_NAMES = {
            "Arthur", "Clara", "Edmund", "Evelyn", "Felix", "Grace", "Henry", "Iris",
            "Julian", "Lydia", "Miles", "Nora", "Oliver", "Rowan", "Silas", "Violet"
    };
    private static final String[] LAST_NAMES = {
            "Ashford", "Blackwood", "Cromwell", "Dunbar", "Fairchild", "Hawthorne",
            "Kingsley", "Mercer", "Oakley", "Sterling", "Thornton", "Winslow"
    };
    private static final String[] PERSONALITIES = {
            "Friendly", "Witty", "Athletic", "Confident", "Gentle", "Sensitive", "Greedy", "Odd"
    };
    private static final String[] FAVORITE_FOODS = {
            "BREAD", "COOKIE", "APPLE", "GOLDEN_APPLE", "CAKE", "PUMPKIN_PIE", "COOKED_BEEF"
    };

    private final MCAremServerPlugin plugin;
    private final File dataFile;
    private final YamlConfiguration dataConfig;
    private final Map<String, Map<String, Boolean>> villagePolicies = new HashMap<>();
    private final Map<UUID, Integer> playerRanks = new HashMap<>(); // 0=Villager, 1=Merchant, 2=Noble, 3=Mayor, 4=Ruler
    private final Map<UUID, List<ItemStack>> sharedInventories = new HashMap<>();
    private final Random random = new Random();
    private long tickCounter;

    public VillagerProfileManager(MCAremServerPlugin plugin) {
        this.plugin = plugin;
        this.dataFile = new File(plugin.getDataFolder(), "mca-lite-data.yml");
        this.dataConfig = YamlConfiguration.loadConfiguration(dataFile);
        loadPolicies();
    }

    private void loadPolicies() {
        var section = dataConfig.getConfigurationSection("policies");
        if (section != null) {
            for (String worldKey : section.getKeys(false)) {
                var worldSec = section.getConfigurationSection(worldKey);
                if (worldSec != null) {
                    Map<String, Boolean> map = new HashMap<>();
                    for (String k : worldSec.getKeys(false)) {
                        map.put(k, worldSec.getBoolean(k));
                    }
                    villagePolicies.put(worldKey, map);
                }
            }
        }
        var ranks = dataConfig.getConfigurationSection("ranks");
        if (ranks != null) {
            for (String uuidStr : ranks.getKeys(false)) {
                try {
                    playerRanks.put(UUID.fromString(uuidStr), ranks.getInt(uuidStr, 0));
                } catch (IllegalArgumentException ignored) {
                }
            }
        }
    }

    public void saveAll() {
        for (var entry : villagePolicies.entrySet()) {
            for (var policy : entry.getValue().entrySet()) {
                dataConfig.set("policies." + entry.getKey() + "." + policy.getKey(), policy.getValue());
            }
        }
        for (var entry : playerRanks.entrySet()) {
            dataConfig.set("ranks." + entry.getKey(), entry.getValue());
        }
        try {
            dataConfig.save(dataFile);
        } catch (IOException e) {
            plugin.getLogger().warning("Could not save mca-lite-data.yml: " + e.getMessage());
        }
    }

    public String pickRandomFirstName() {
        return FIRST_NAMES[random.nextInt(FIRST_NAMES.length)];
    }

    public boolean isSupportedSocialEntity(Entity entity) {
        return entity instanceof Villager || entity instanceof PiglinAbstract || entity instanceof IronGolem;
    }

    public void ensureProfile(LivingEntity entity) {
        PersistentDataContainer pdc = entity.getPersistentDataContainer();
        if (!pdc.has(plugin.key("first_name"), PersistentDataType.STRING)) {
            Random rng = new Random(entity.getUniqueId().getLeastSignificantBits());
            String first = FIRST_NAMES[Math.floorMod(rng.nextInt(), FIRST_NAMES.length)];
            String last = LAST_NAMES[Math.floorMod(rng.nextInt(), LAST_NAMES.length)];
            String gender = rng.nextBoolean() ? "MALE" : "FEMALE";
            String personality = PERSONALITIES[Math.floorMod(rng.nextInt(), PERSONALITIES.length)];
            String favFood = FAVORITE_FOODS[Math.floorMod(rng.nextInt(), FAVORITE_FOODS.length)];
            boolean dwarfism = rng.nextInt(16) == 0;
            pdc.set(plugin.key("first_name"), PersistentDataType.STRING, first);
            pdc.set(plugin.key("last_name"), PersistentDataType.STRING, last);
            pdc.set(plugin.key("gender"), PersistentDataType.STRING, gender);
            pdc.set(plugin.key("personality"), PersistentDataType.STRING, personality);
            pdc.set(plugin.key("favorite_food"), PersistentDataType.STRING, favFood);
            pdc.set(plugin.key("mood"), PersistentDataType.INTEGER, rng.nextInt(15));
            pdc.set(plugin.key("dwarfism"), PersistentDataType.BYTE, (byte) (dwarfism ? 1 : 0));
            pdc.set(plugin.key("move_state"), PersistentDataType.STRING, "MOVE");
            pdc.set(plugin.key("chore"), PersistentDataType.STRING, "NONE");
            pdc.set(plugin.key("custom_role"), PersistentDataType.STRING, "NONE");
            pdc.set(plugin.key("wear_armor"), PersistentDataType.BYTE, (byte) 0);
            pdc.set(plugin.key("outlaw"), PersistentDataType.BYTE, (byte) 0);
            pdc.set(plugin.key("guard"), PersistentDataType.BYTE, (byte) 0);
            updateDisplayName(entity);
        }
    }

    public String getFullName(LivingEntity entity) {
        ensureProfile(entity);
        PersistentDataContainer pdc = entity.getPersistentDataContainer();
        String first = pdc.getOrDefault(plugin.key("first_name"), PersistentDataType.STRING, "Villager");
        String last = pdc.getOrDefault(plugin.key("last_name"), PersistentDataType.STRING, "");
        return last.isBlank() ? first : first + " " + last;
    }

    public void setNameParts(LivingEntity entity, String first, String last) {
        PersistentDataContainer pdc = entity.getPersistentDataContainer();
        pdc.set(plugin.key("first_name"), PersistentDataType.STRING, first.strip());
        pdc.set(plugin.key("last_name"), PersistentDataType.STRING, last.strip());
        updateDisplayName(entity);
    }

    public String getPersonality(LivingEntity entity) {
        ensureProfile(entity);
        return entity.getPersistentDataContainer().getOrDefault(plugin.key("personality"), PersistentDataType.STRING, "Friendly");
    }

    public void cyclePersonality(LivingEntity entity) {
        String current = getPersonality(entity);
        int idx = List.of(PERSONALITIES).indexOf(current);
        String next = PERSONALITIES[(idx + 1) % PERSONALITIES.length];
        entity.getPersistentDataContainer().set(plugin.key("personality"), PersistentDataType.STRING, next);
    }

    public String getFavoriteFood(LivingEntity entity) {
        ensureProfile(entity);
        return entity.getPersistentDataContainer().getOrDefault(plugin.key("favorite_food"), PersistentDataType.STRING, "BREAD");
    }

    public String getMoveState(LivingEntity entity) {
        return entity.getPersistentDataContainer().getOrDefault(plugin.key("move_state"), PersistentDataType.STRING, "MOVE");
    }

    public void setMoveState(LivingEntity entity, String moveState, Player leader) {
        PersistentDataContainer pdc = entity.getPersistentDataContainer();
        pdc.set(plugin.key("move_state"), PersistentDataType.STRING, moveState);
        if ("FOLLOW".equals(moveState) && leader != null) {
            pdc.set(plugin.key("following_player"), PersistentDataType.STRING, leader.getUniqueId().toString());
        } else if ("MOVE".equals(moveState) || "STAY".equals(moveState)) {
            pdc.remove(plugin.key("following_player"));
        }
        updateDisplayName(entity);
    }

    public Optional<UUID> getFollowingPlayer(LivingEntity entity) {
        String raw = entity.getPersistentDataContainer().get(plugin.key("following_player"), PersistentDataType.STRING);
        if (raw == null || raw.isBlank()) return Optional.empty();
        try {
            return Optional.of(UUID.fromString(raw));
        } catch (IllegalArgumentException e) {
            return Optional.empty();
        }
    }

    public String getChore(LivingEntity entity) {
        return entity.getPersistentDataContainer().getOrDefault(plugin.key("chore"), PersistentDataType.STRING, "NONE");
    }

    public void setChore(LivingEntity entity, String chore, Player assigner) {
        PersistentDataContainer pdc = entity.getPersistentDataContainer();
        pdc.set(plugin.key("chore"), PersistentDataType.STRING, chore);
        if (assigner != null && !"NONE".equals(chore)) {
            pdc.set(plugin.key("chore_assigner"), PersistentDataType.STRING, assigner.getUniqueId().toString());
        } else {
            pdc.remove(plugin.key("chore_assigner"));
        }
        updateDisplayName(entity);
    }

    public Optional<UUID> getChoreAssigner(LivingEntity entity) {
        String raw = entity.getPersistentDataContainer().get(plugin.key("chore_assigner"), PersistentDataType.STRING);
        if (raw == null || raw.isBlank()) return Optional.empty();
        try {
            return Optional.of(UUID.fromString(raw));
        } catch (IllegalArgumentException e) {
            return Optional.empty();
        }
    }

    public String getCustomRole(LivingEntity entity) {
        return entity.getPersistentDataContainer().getOrDefault(plugin.key("custom_role"), PersistentDataType.STRING, "NONE");
    }

    public void setCustomRole(LivingEntity entity, String role) {
        entity.getPersistentDataContainer().set(plugin.key("custom_role"), PersistentDataType.STRING, role);
        setGuard(entity, "GUARD".equals(role) || "ARCHER".equals(role));
        setOutlaw(entity, "OUTLAW".equals(role));
        updateDisplayName(entity);
    }

    public boolean isWearingArmor(LivingEntity entity) {
        return entity.getPersistentDataContainer().getOrDefault(plugin.key("wear_armor"), PersistentDataType.BYTE, (byte) 0) != 0;
    }

    public void setWearingArmor(LivingEntity entity, boolean wear) {
        entity.getPersistentDataContainer().set(plugin.key("wear_armor"), PersistentDataType.BYTE, (byte) (wear ? 1 : 0));
    }

    public List<ItemStack> getSharedInventory(LivingEntity entity) {
        return sharedInventories.computeIfAbsent(entity.getUniqueId(), k -> new ArrayList<>());
    }

    public void addToSharedInventory(LivingEntity entity, ItemStack stack) {
        if (stack == null || stack.getType().isAir()) return;
        List<ItemStack> inv = getSharedInventory(entity);
        if (inv.size() < 27) {
            inv.add(stack.clone());
        }
    }

    public Optional<UUID> getSpouseUuid(LivingEntity entity) {
        String raw = entity.getPersistentDataContainer().get(plugin.key("spouse_uuid"), PersistentDataType.STRING);
        if (raw == null || raw.isBlank()) return Optional.empty();
        try {
            return Optional.of(UUID.fromString(raw));
        } catch (IllegalArgumentException e) {
            return Optional.empty();
        }
    }

    public boolean isMarriedTo(LivingEntity entity, UUID other) {
        return getSpouseUuid(entity).map(other::equals).orElse(false);
    }

    public void marry(LivingEntity entity, Player player) {
        entity.getPersistentDataContainer().set(plugin.key("spouse_uuid"), PersistentDataType.STRING, player.getUniqueId().toString());
        entity.getPersistentDataContainer().set(plugin.key("spouse_name"), PersistentDataType.STRING, player.getName());
        dataConfig.set("marriages." + player.getUniqueId(), entity.getUniqueId().toString());
        saveAll();
    }

    public void marryVillagers(LivingEntity a, LivingEntity b) {
        a.getPersistentDataContainer().set(plugin.key("spouse_uuid"), PersistentDataType.STRING, b.getUniqueId().toString());
        a.getPersistentDataContainer().set(plugin.key("spouse_name"), PersistentDataType.STRING, getFullName(b));
        b.getPersistentDataContainer().set(plugin.key("spouse_uuid"), PersistentDataType.STRING, a.getUniqueId().toString());
        b.getPersistentDataContainer().set(plugin.key("spouse_name"), PersistentDataType.STRING, getFullName(a));
    }

    public void divorce(LivingEntity entity, Player player) {
        entity.getPersistentDataContainer().remove(plugin.key("spouse_uuid"));
        entity.getPersistentDataContainer().remove(plugin.key("spouse_name"));
        dataConfig.set("marriages." + player.getUniqueId(), null);
        saveAll();
    }

    public boolean canBreakUpVillagers(Player player, LivingEntity target) {
        Optional<UUID> spouseOpt = getSpouseUuid(target);
        if (spouseOpt.isEmpty() || spouseOpt.get().equals(player.getUniqueId())) return false;
        boolean creativeCheats = (player.isOp() || player.hasPermission("mcalite.cheats") || player.hasPermission("mcarem.cheats"))
                && player.getGameMode() == org.bukkit.GameMode.CREATIVE;
        return creativeCheats || getPlayerRank(player) >= 2; // 2 = Noble
    }

    public boolean breakUpVillagers(Player player, LivingEntity target) {
        if (!canBreakUpVillagers(player, target)) return false;
        UUID spouseId = getSpouseUuid(target).orElse(null);
        if (spouseId == null) return false;
        String spouseName = getSpouseName(target);

        target.getPersistentDataContainer().remove(plugin.key("spouse_uuid"));
        target.getPersistentDataContainer().remove(plugin.key("spouse_name"));
        addHearts(target, player, -50);
        addVillagerHearts(target, spouseId, -50);
        setMood(target, getMood(target) - 10);

        Entity spouseEntity = Bukkit.getEntity(spouseId);
        if (spouseEntity instanceof LivingEntity spouse) {
            spouse.getPersistentDataContainer().remove(plugin.key("spouse_uuid"));
            spouse.getPersistentDataContainer().remove(plugin.key("spouse_name"));
            addHearts(spouse, player, -50);
            addVillagerHearts(spouse, target.getUniqueId(), -50);
            setMood(spouse, getMood(spouse) - 10);
        }

        player.sendMessage(Component.text("You broke up " + getFullName(target) + " and " + spouseName
                + "! Both lost 50 Hearts and are sad.", NamedTextColor.RED));
        return true;
    }

    public String getSpouseName(LivingEntity entity) {
        return entity.getPersistentDataContainer().getOrDefault(plugin.key("spouse_name"), PersistentDataType.STRING, "None");
    }

    public boolean hasMedicalInsurance(Player player, Villager cleric) {
        if (isMarriedTo(cleric, player.getUniqueId()) || getHearts(cleric, player) >= 80) {
            return true;
        }
        long expires = dataConfig.getLong("insurance." + player.getUniqueId(), 0L);
        return expires > System.currentTimeMillis();
    }

    public void purchaseMedicalInsurance(Player player) {
        dataConfig.set("insurance." + player.getUniqueId(), System.currentTimeMillis() + 3600_000L * 24);
        saveAll();
    }

    public boolean hasDwarfism(LivingEntity entity) {
        ensureProfile(entity);
        return entity.getPersistentDataContainer().getOrDefault(plugin.key("dwarfism"), PersistentDataType.BYTE, (byte) 0) != 0;
    }

    public void setDwarfism(LivingEntity entity, boolean dwarfism) {
        entity.getPersistentDataContainer().set(plugin.key("dwarfism"), PersistentDataType.BYTE, (byte) (dwarfism ? 1 : 0));
    }

    public boolean isSmallRider(LivingEntity entity) {
        if (entity instanceof Ageable ageable && !ageable.isAdult()) {
            return true;
        }
        if (entity instanceof PiglinAbstract piglin && !piglin.isAdult()) {
            return true;
        }
        return hasDwarfism(entity);
    }

    public int getHearts(LivingEntity entity, Player player) {
        ensureProfile(entity);
        return entity.getPersistentDataContainer().getOrDefault(
                plugin.key("hearts_" + player.getUniqueId()), PersistentDataType.INTEGER, 0);
    }

    public int getVillagerHearts(LivingEntity entity, UUID otherId) {
        ensureProfile(entity);
        return entity.getPersistentDataContainer().getOrDefault(
                plugin.key("vhearts_" + otherId), PersistentDataType.INTEGER, 0);
    }

    public void addVillagerHearts(LivingEntity entity, UUID otherId, int delta) {
        int next = getVillagerHearts(entity, otherId) + delta;
        entity.getPersistentDataContainer().set(plugin.key("vhearts_" + otherId), PersistentDataType.INTEGER, next);
    }

    public void setHearts(LivingEntity entity, Player player, int hearts) {
        entity.getPersistentDataContainer().set(
                plugin.key("hearts_" + player.getUniqueId()), PersistentDataType.INTEGER, hearts);
    }

    public void addHearts(LivingEntity entity, Player player, int delta) {
        setHearts(entity, player, getHearts(entity, player) + delta);
    }

    public int getMood(LivingEntity entity) {
        ensureProfile(entity);
        return entity.getPersistentDataContainer().getOrDefault(plugin.key("mood"), PersistentDataType.INTEGER, 0);
    }

    public void setMood(LivingEntity entity, int mood) {
        entity.getPersistentDataContainer().set(plugin.key("mood"), PersistentDataType.INTEGER, Math.clamp(mood, -15, 15));
    }

    public boolean isOutlaw(LivingEntity entity) {
        return entity.getPersistentDataContainer().getOrDefault(plugin.key("outlaw"), PersistentDataType.BYTE, (byte) 0) != 0;
    }

    public void setOutlaw(LivingEntity entity, boolean outlaw) {
        entity.getPersistentDataContainer().set(plugin.key("outlaw"), PersistentDataType.BYTE, (byte) (outlaw ? 1 : 0));
        updateDisplayName(entity);
    }

    public boolean isGuard(LivingEntity entity) {
        return entity.getPersistentDataContainer().getOrDefault(plugin.key("guard"), PersistentDataType.BYTE, (byte) 0) != 0;
    }

    public void setGuard(LivingEntity entity, boolean guard) {
        entity.getPersistentDataContainer().set(plugin.key("guard"), PersistentDataType.BYTE, (byte) (guard ? 1 : 0));
        updateDisplayName(entity);
    }

    public void updateDisplayName(LivingEntity entity) {
        String name = getFullName(entity);
        String moveState = getMoveState(entity);
        String chore = getChore(entity);
        StringBuilder suffix = new StringBuilder();
        if (!"MOVE".equals(moveState)) suffix.append(" (").append(moveState).append(")");
        if (!"NONE".equals(chore)) suffix.append(" (").append(chore).append(")");
        NamedTextColor color = isOutlaw(entity) ? NamedTextColor.RED : NamedTextColor.WHITE;
        entity.customName(Component.text(name + suffix, color));
        entity.setCustomNameVisible(true);
    }

    public boolean getPolicy(World world, String key) {
        boolean defaultVal = switch (key) {
            case "pardons" -> plugin.getConfig().getBoolean("default-policies.allow-outlaw-pardon", false);
            case "horses" -> plugin.getConfig().getBoolean("default-policies.allow-horse-borrowing", false);
            case "guards" -> plugin.getConfig().getBoolean("default-policies.automatic-guards", false);
            case "clutches" -> plugin.getConfig().getBoolean("default-policies.clutch-override", false);
            case "beds" -> plugin.getConfig().getBoolean("default-policies.ignore-bed-capacity", false);
            case "graves" -> plugin.getConfig().getBoolean("default-policies.disable-grave-mourning", false);
            case "taxes" -> plugin.getConfig().getBoolean("default-policies.disable-tax-mourning", false);
            default -> false;
        };
        return villagePolicies.getOrDefault(world.getName(), Map.of()).getOrDefault(key, defaultVal);
    }

    public boolean canEditPolicy(Player player, String key) {
        if (!List.of("beds", "graves", "taxes", "guards", "clutches", "horses", "pardons").contains(key)) {
            return false;
        }
        boolean cheats = player.isOp() || player.hasPermission("mcalite.cheats") || player.hasPermission("mcarem.cheats");
        if ("graves".equals(key) || "taxes".equals(key)) {
            return cheats && player.getGameMode() == org.bukkit.GameMode.CREATIVE;
        }
        int rank = playerRanks.getOrDefault(player.getUniqueId(), 0);
        return cheats || rank >= 3; // 3 = MAYOR
    }

    public void setPolicy(World world, String key, boolean value) {
        villagePolicies.computeIfAbsent(world.getName(), k -> new HashMap<>()).put(key, value);
        saveAll();
    }

    public int getPlayerRank(Player player) {
        return playerRanks.getOrDefault(player.getUniqueId(), 0);
    }

    public String getPlayerRankTitle(Player player) {
        return switch (getPlayerRank(player)) {
            case 1 -> "Merchant";
            case 2 -> "Noble";
            case 3 -> "Mayor";
            case 4 -> "Ruler / Monarch";
            default -> "Villager";
        };
    }

    public void setPlayerRank(Player player, int rank) {
        playerRanks.put(player.getUniqueId(), Math.clamp(rank, 0, 4));
        saveAll();
    }

    public List<String> getDeceasedNames() {
        var section = dataConfig.getConfigurationSection("deceased");
        if (section == null) return List.of();
        List<String> names = new ArrayList<>();
        for (String key : section.getKeys(false)) {
            names.add(section.getString(key + ".name", key));
        }
        return names;
    }

    public void recordDeceased(LivingEntity entity) {
        String id = entity.getUniqueId().toString();
        dataConfig.set("deceased." + id + ".name", getFullName(entity));
        dataConfig.set("deceased." + id + ".world", entity.getWorld().getName());
        Location loc = entity.getLocation();
        dataConfig.set("deceased." + id + ".x", loc.getBlockX());
        dataConfig.set("deceased." + id + ".y", loc.getBlockY());
        dataConfig.set("deceased." + id + ".z", loc.getBlockZ());
        if (entity instanceof Villager villager) {
            dataConfig.set("deceased." + id + ".profession", villager.getProfession().key().asString());
            dataConfig.set("deceased." + id + ".level", villager.getVillagerLevel());
            dataConfig.set("deceased." + id + ".xp", Math.max(1, villager.getVillagerExperience()));
        }
        saveAll();
    }

    public boolean reviveVillager(Player rescuer, String nameOrUuid, Location spawnLoc) {
        var section = dataConfig.getConfigurationSection("deceased");
        if (section == null) return false;
        String matchedKey = null;
        for (String key : section.getKeys(false)) {
            String storedName = section.getString(key + ".name", "");
            if (key.equalsIgnoreCase(nameOrUuid) || storedName.equalsIgnoreCase(nameOrUuid)) {
                matchedKey = key;
                break;
            }
        }
        if (matchedKey == null) return false;

        String name = section.getString(matchedKey + ".name", "Revived Villager");
        String worldName = section.getString(matchedKey + ".world", spawnLoc.getWorld().getName());
        int gx = section.getInt(matchedKey + ".x", spawnLoc.getBlockX());
        int gy = section.getInt(matchedKey + ".y", spawnLoc.getBlockY());
        int gz = section.getInt(matchedKey + ".z", spawnLoc.getBlockZ());

        // Clean up any natural buried corpse marker 2 blocks below grave and any sign at grave
        World graveWorld = Bukkit.getWorld(worldName);
        if (graveWorld != null) {
            Location graveBlockLoc = new Location(graveWorld, gx, gy, gz);
            if (graveBlockLoc.getBlock().getType().name().endsWith("_SIGN")) {
                graveBlockLoc.getBlock().setType(Material.AIR);
            }
            Location corpsePos = new Location(graveWorld, gx, gy - 2, gz);
            if (corpsePos.getBlock().getType() == Material.COARSE_DIRT || corpsePos.getBlock().getType() == Material.PODZOL) {
                corpsePos.getBlock().setType(Material.DIRT);
            }
        }

        Villager revived = spawnLoc.getWorld().spawn(spawnLoc, Villager.class);
        ensureProfile(revived);
        String[] parts = name.split(" ", 2);
        setNameParts(revived, parts[0], parts.length > 1 ? parts[1] : "");
        addHearts(revived, rescuer, 10);
        dataConfig.set("deceased." + matchedKey, null);
        saveAll();
        return true;
    }

    public void tickServer() {
        tickCounter++;
        if (tickCounter % 10 != 0) return;

        for (World world : Bukkit.getWorlds()) {
            boolean allowPardons = getPolicy(world, "pardons");
            for (LivingEntity entity : world.getLivingEntities()) {
                if (!(entity instanceof Mob mob) || !isSupportedSocialEntity(mob)) continue;
                String moveState = getMoveState(mob);
                if ("STAY".equals(moveState)) {
                    mob.getPathfinder().stopPathfinding();
                } else if ("FOLLOW".equals(moveState)) {
                    getFollowingPlayer(mob).map(Bukkit::getPlayer).ifPresent(leader -> {
                        if (leader.getWorld().equals(mob.getWorld())) {
                            double distSq = leader.getLocation().distanceSquared(mob.getLocation());
                            if (distSq > 6.25 && distSq < 1024.0) {
                                mob.getPathfinder().moveTo(leader, 1.0);
                            } else if (distSq <= 4.0) {
                                mob.getPathfinder().stopPathfinding();
                            }
                        }
                    });
                }

                // Villager-to-villager socializing & natural marriage only at 50+ mutual hearts
                if (tickCounter % 200 == 0 && mob instanceof Villager v && v.isAdult() && !isOutlaw(v)) {
                    for (Entity nearby : world.getNearbyEntities(v.getLocation(), 8, 4, 8)) {
                        if (nearby instanceof Villager other && !other.equals(v) && other.isAdult() && !isOutlaw(other)) {
                            if (v.getUniqueId().compareTo(other.getUniqueId()) < 0) {
                                int delta = getPersonality(v).equals(getPersonality(other)) ? 4 : 2;
                                addVillagerHearts(v, other.getUniqueId(), delta);
                                addVillagerHearts(other, v.getUniqueId(), delta);
                                if (getSpouseUuid(v).isEmpty() && getSpouseUuid(other).isEmpty()
                                        && getVillagerHearts(v, other.getUniqueId()) >= 50
                                        && getVillagerHearts(other, v.getUniqueId()) >= 50
                                        && random.nextInt(50) == 0) {
                                    marryVillagers(v, other);
                                }
                            }
                            break;
                        }
                    }
                }

                // Outlaw pardon check every 100 ticks if village policy allows pardons
                if (tickCounter % 100 == 0 && allowPardons && isOutlaw(mob)) {
                    boolean nearbyGuard = world.getNearbyEntities(mob.getLocation(), 16, 16, 16).stream()
                            .anyMatch(other -> other instanceof LivingEntity living && (isGuard(living) || living instanceof IronGolem));
                    if (nearbyGuard) {
                        setOutlaw(mob, false);
                        world.getPlayers().forEach(p -> {
                            if (p.getLocation().distanceSquared(mob.getLocation()) <= 1024) {
                                p.sendMessage(Component.text("A village guard pardoned " + getFullName(mob) + ". They are no longer an outlaw.", NamedTextColor.GREEN));
                            }
                        });
                    }
                }
            }
        }
    }
}
