package com.ezcloud.envreality.service;

import com.ezcloud.envreality.EnvRealityPlugin;
import com.ezcloud.envreality.data.EcosystemMetrics;
import com.ezcloud.envreality.data.RealityDatabase;
import net.kyori.adventure.title.Title;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.entity.Villager;
import org.bukkit.inventory.ItemStack;

import java.util.*;
import java.time.Duration;
import java.util.concurrent.ThreadLocalRandom;

public final class EnvironmentalChallengeService {
    private static final List<String> TASK_IDS = List.of("replant", "breed", "cleanup");
    private final EnvRealityPlugin plugin;
    private final RealityDatabase database;
    private final RegionService regions;
    private final Set<String> villageAreas;
    private final Set<String> trackedAreas = new HashSet<>();
    private final Map<UUID, String> homes;
    private final Map<String, TaskState> taskProgress = new HashMap<>();
    private final Map<UUID, RealityDatabase.StoredEnvironmentNotice> notices;
    private final Map<UUID, String> observedSignatures = new HashMap<>();
    private final Map<UUID, String> pendingNotices = new HashMap<>();

    public EnvironmentalChallengeService(EnvRealityPlugin plugin, RealityDatabase database, RegionService regions) {
        this.plugin = plugin;
        this.database = database;
        this.regions = regions;
        villageAreas = database.loadVillageAreas();
        homes = database.loadEnvironmentalHomes();
        trackedAreas.addAll(villageAreas);
        trackedAreas.addAll(homes.values());
        database.loadEnvironmentalTaskProgress().values().forEach(stored ->
                taskProgress.put(taskKey(stored.areaKey(), stored.playerId(), stored.taskId()),
                        new TaskState(stored.progress(), stored.completed())));
        notices = database.loadEnvironmentalNotices();
    }

    public void onPlayerQuit(Player player) {
        observedSignatures.remove(player.getUniqueId());
        pendingNotices.remove(player.getUniqueId());
    }

    public void tick() {
        if (!plugin.getConfig().getBoolean("environmental-challenges.enabled", true)) return;
        int radius = Math.max(4, Math.min(128,
                plugin.getConfig().getInt("environmental-challenges.village-detection.radius", 24)));
        boolean detectVillages = plugin.getConfig().getBoolean(
                "environmental-challenges.village-detection.enabled", true);
        for (Player player : Bukkit.getOnlinePlayers()) {
            String regionKey = regions.key(player.getLocation());
            if (detectVillages && hasNearbyLoadedVillager(player, radius)) {
                if (villageAreas.add(regionKey)) {
                    trackedAreas.add(regionKey);
                    database.saveVillageArea(regionKey);
                }
            }

            if (!trackedAreas.contains(regionKey)) {
                observedSignatures.remove(player.getUniqueId());
                pendingNotices.remove(player.getUniqueId());
                continue;
            }
            List<Issue> issues = issues(regionKey);
            EcosystemMetrics metrics = regions.ecosystemForKey(regionKey);
            List<String> issueIds = new ArrayList<>(issues.size());
            for (Issue issue : issues) issueIds.add(issue.id());
            String issueState = issues.isEmpty() ? "healthy" : String.join(",", issueIds);
            String signature = regionKey + "|" + metrics.condition().name() + "|" + issueState;
            UUID playerId = player.getUniqueId();
            if (!signature.equals(observedSignatures.put(playerId, signature))) {
                pendingNotices.put(playerId, signature);
            }
            sendPendingNotice(player, regionKey, issues);
        }
    }

    private boolean hasNearbyLoadedVillager(Player player, int radius) {
        for (org.bukkit.entity.Entity entity : player.getNearbyEntities(radius, radius, radius)) {
            if (entity instanceof Villager) return true;
        }
        return false;
    }

    private void sendPendingNotice(Player player, String areaKey, List<Issue> issues) {
        String signature = pendingNotices.get(player.getUniqueId());
        if (signature == null) return;
        RealityDatabase.StoredEnvironmentNotice previous = notices.get(player.getUniqueId());
        long cooldown = Math.max(0L, Math.min(86_400L,
                plugin.getConfig().getLong("environmental-challenges.notifications.cooldown-seconds", 300L)));
        long lastSent = previous == null ? 0L : previous.lastNoticeAt();
        long now = System.currentTimeMillis();
        if (now - lastSent < cooldown * 1000L) return;

        String areaName = isHomeArea(areaKey) ? "Home area" : "Village area";
        List<String> issueLabels = new ArrayList<>(issues.size());
        for (Issue issue : issues) issueLabels.add(issue.label());
        String summary = issues.isEmpty() ? "Condition: healthy"
                : "Issues: " + String.join(", ", issueLabels);
        String message = plugin.getConfig().getString("environmental-challenges.notifications.message",
                        "&a{area}: &f{condition}")
                .replace("{area}", areaName)
                .replace("{condition}", summary);
        if (plugin.getConfig().getBoolean("environmental-challenges.notifications.actionbar", true)) {
            player.sendActionBar(plugin.message(message));
        }
        if (plugin.getConfig().getBoolean("environmental-challenges.notifications.title", false)) {
            player.showTitle(Title.title(plugin.message("&2" + areaName), plugin.message(summary),
                    Title.Times.times(Duration.ofMillis(250), Duration.ofMillis(2500), Duration.ofMillis(500))));
        }
        notices.put(player.getUniqueId(), new RealityDatabase.StoredEnvironmentNotice(signature, now));
        pendingNotices.remove(player.getUniqueId());
        database.saveEnvironmentalNotice(player.getUniqueId(), signature, now);
    }

    public String homeSet(Player player) {
        if (!plugin.getConfig().getBoolean("environmental-challenges.home-command-enabled", true)) return null;
        UUID playerId = player.getUniqueId();
        String areaKey = regions.key(player.getLocation());
        String previous = homes.put(playerId, areaKey);
        trackedAreas.add(areaKey);
        if (previous != null) refreshArea(previous);
        database.saveEnvironmentalHome(playerId, areaKey);
        return areaKey;
    }

    public boolean homeClear(Player player) {
        String previous = homes.remove(player.getUniqueId());
        if (previous == null) return false;
        refreshArea(previous);
        database.deleteEnvironmentalHome(player.getUniqueId());
        return true;
    }

    private void refreshArea(String areaKey) {
        if (!villageAreas.contains(areaKey) && !homes.containsValue(areaKey)) trackedAreas.remove(areaKey);
    }

    public String currentArea(Player player) {
        String key = regions.key(player.getLocation());
        return trackedAreas.contains(key) ? key : null;
    }

    private List<Issue> issues(String areaKey) {
        EcosystemMetrics metrics = regions.ecosystemForKey(areaKey);
        List<Issue> result = new ArrayList<>();
        if (metrics.treeHealth() < issueThreshold("deforestation-below", 60)) {
            result.add(new Issue("replant", "Deforestation", "Plant saplings to restore tree health."));
        }
        if (metrics.wildlifeHealth() < issueThreshold("wildlife-below", 60)) {
            result.add(new Issue("breed", "Low wildlife health", "Breed animals to support local wildlife."));
        }
        if (metrics.pollutionHealth() < issueThreshold("pollution-below", 60)) {
            result.add(new Issue("cleanup", "Excessive pollution", "Remove configured pollution markers to clean this area."));
        }
        return result;
    }

    private int issueThreshold(String key, int fallback) {
        return Math.max(1, Math.min(99,
                plugin.getConfig().getInt("environmental-challenges.issues." + key, fallback)));
    }

    public void recordSapling(Player player, org.bukkit.Location location, EcosystemMetrics before) {
        if (before.treeHealth() < issueThreshold("deforestation-below", 60)
                || hasTaskProgress(location, player, "replant")) {
            recordTaskAction(player, location, "replant");
        }
    }

    public void recordBreed(Player player, org.bukkit.Location location, EcosystemMetrics before) {
        if (before.wildlifeHealth() < issueThreshold("wildlife-below", 60)
                || hasTaskProgress(location, player, "breed")) {
            recordTaskAction(player, location, "breed");
        }
    }

    public void recordCleanup(Player player, org.bukkit.Location location, EcosystemMetrics before) {
        if (before.pollutionHealth() < issueThreshold("pollution-below", 60)
                || hasTaskProgress(location, player, "cleanup")) {
            recordTaskAction(player, location, "cleanup");
        }
    }

    private boolean hasTaskProgress(org.bukkit.Location location, Player player, String taskId) {
        return taskProgress.containsKey(taskKey(regions.key(location), player.getUniqueId(), taskId));
    }

    private void recordTaskAction(Player player, org.bukkit.Location location, String taskId) {
        if (!plugin.getConfig().getBoolean("environmental-challenges.enabled", true)) return;
        String areaKey = regions.key(location);
        if (!trackedAreas.contains(areaKey)) return;
        TaskDefinition definition = taskDefinition(taskId);
        if (definition == null) return;
        String key = taskKey(areaKey, player.getUniqueId(), taskId);
        TaskState state = taskProgress.computeIfAbsent(key, ignored -> new TaskState(0, false));
        if (state.completed) return;
        state.progress = Math.min(definition.target(), state.progress + 1);
        if (state.progress < definition.target()) {
            database.saveEnvironmentalTaskProgress(areaKey, player.getUniqueId(), taskId, state.progress);
            return;
        }

        state.completed = true;
        Reward reward = chooseReward();
        if (reward == null) {
            plugin.getLogger().warning("Environmental task '" + taskId
                    + "' completed, but no valid environmental rewards are configured.");
            database.completeEnvironmentalTask(areaKey, player.getUniqueId(), taskId,
                    state.progress, "", 0).whenComplete((created, error) -> {
                if (error != null) {
                    plugin.getLogger().severe("Could not save environmental task completion: " + error.getMessage());
                }
            });
            player.sendMessage(plugin.prefixedMessage("&eTask completed, but no reward is configured. Contact an administrator."));
            return;
        }
        database.completeEnvironmentalTask(areaKey, player.getUniqueId(), taskId,
                        state.progress, reward.material().name(), reward.minimum())
                .whenComplete((created, error) -> {
                    if (error != null) {
                        plugin.getLogger().severe("Could not save environmental task reward claim: " + error.getMessage());
                        return;
                    }
                    if (!created) return;
                    Bukkit.getScheduler().runTask(plugin, () -> deliverPendingRewards(player));
                });
        player.sendMessage(plugin.prefixedMessage("&aRestoration task completed: &f" + definition.name()));
    }

    private TaskDefinition taskDefinition(String taskId) {
        String path = "environmental-challenges.tasks." + taskId;
        if (!plugin.getConfig().isConfigurationSection(path)) return null;
        int target = plugin.getConfig().getInt(path + ".target", 0);
        if (target < 1 || target > 100_000) {
            plugin.getLogger().warning("Ignoring environmental task '" + taskId + "': target must be from 1 to 100000.");
            return null;
        }
        return new TaskDefinition(taskId, plugin.getConfig().getString(path + ".name", taskId),
                plugin.getConfig().getString(path + ".description", "Complete the restoration action."),
                target);
    }

    private Reward chooseReward() {
        List<Reward> rewards = new ArrayList<>();
        double totalWeight = 0.0;
        var entries = plugin.getConfig().getMapList("environmental-challenges.rewards");
        for (Map<?, ?> entry : entries) {
            Object itemName = entry.get("item");
            if (itemName == null) continue;
            Material material = Material.matchMaterial(itemName.toString());
            int minimum = number(entry.get("min-amount"), 1);
            int maximum = number(entry.get("max-amount"), minimum);
            double weight = decimal(entry.get("weight"), 1.0);
            if (material == null || !material.isItem() || material.isAir()
                    || minimum < 1 || maximum < minimum || maximum > 64
                    || weight <= 0.0 || !Double.isFinite(weight)) {
                plugin.getLogger().warning("Ignoring invalid environmental reward entry: " + entry);
                continue;
            }
            rewards.add(new Reward(material, minimum, maximum, weight));
            totalWeight += weight;
        }
        if (rewards.isEmpty() || !Double.isFinite(totalWeight)) return null;
        List<Double> weights = new ArrayList<>(rewards.size());
        for (Reward reward : rewards) weights.add(reward.weight());
        double selected = ThreadLocalRandom.current().nextDouble(totalWeight);
        Reward reward = rewards.get(weightedIndex(weights, selected));
        int amount = ThreadLocalRandom.current().nextInt(reward.minimum(), reward.maximum() + 1);
        return new Reward(reward.material(), amount, amount, reward.weight());
    }

    static int weightedIndex(List<Double> weights, double selection) {
        for (int i = 0; i < weights.size(); i++) {
            selection -= weights.get(i);
            if (selection < 0.0) return i;
        }
        return weights.size() - 1;
    }

    private int number(Object value, int fallback) {
        return value instanceof Number number ? number.intValue() : fallback;
    }

    private double decimal(Object value, double fallback) {
        return value instanceof Number number ? number.doubleValue() : fallback;
    }

    public void deliverPendingRewards(Player player) {
        if (!player.isOnline()) return;
        database.claimEnvironmentalRewards(player.getUniqueId()).whenComplete((rewards, error) -> {
            if (error != null) {
                plugin.getLogger().severe("Could not retrieve environmental task rewards: " + error.getMessage());
                return;
            }
            Bukkit.getScheduler().runTask(plugin, () -> {
                if (!player.isOnline()) return;
                for (RealityDatabase.StoredEnvironmentReward reward : rewards) {
                    Material material = Material.matchMaterial(reward.material());
                    if (material == null || !material.isItem() || material.isAir()) {
                        plugin.getLogger().severe("Stored environmental reward has invalid item '" + reward.material() + "'.");
                        continue;
                    }
                    ItemStack item = new ItemStack(material, reward.amount());
                    Map<Integer, ItemStack> leftovers = player.getInventory().addItem(item);
                    leftovers.values().forEach(leftover ->
                            player.getWorld().dropItemNaturally(player.getLocation(), leftover));
                    player.sendMessage(plugin.prefixedMessage("&aRestoration reward: &f"
                            + reward.amount() + " " + material.name().toLowerCase(Locale.ROOT).replace('_', ' ') + "."));
                    plugin.getLogger().info("Delivered environmental reward " + reward.claimId() + " to " + player.getName());
                }
            });
        });
    }

    public void sendAreaStatus(Player player) {
        String areaKey = currentArea(player);
        if (areaKey == null) {
            player.sendMessage(plugin.prefixedMessage("&7You are not in a tracked village or home area."));
            return;
        }
        EcosystemMetrics metrics = regions.ecosystemForKey(areaKey);
        player.sendMessage(plugin.prefixedMessage("&aEnvironmental area: &f"
                + (isHomeArea(areaKey) ? "Home/base" : "Village") + " &8(" + areaKey.replace('|', ' ') + ")"));
        player.sendMessage(plugin.message("&7Condition: &f" + metrics.condition().displayName()
                + " &8| &7Trees: &f" + metrics.treeHealth() + "% &8| &7Wildlife: &f"
                + metrics.wildlifeHealth() + "% &8| &7Pollution health: &f" + metrics.pollutionHealth() + "%"));
        List<Issue> activeIssues = issues(areaKey);
        if (activeIssues.isEmpty()) {
            player.sendMessage(plugin.message("&aNo active environmental issues."));
        } else {
            player.sendMessage(plugin.message("&eActive issues:"));
            for (Issue issue : activeIssues) {
                player.sendMessage(plugin.message("&6" + issue.label() + "&7: " + issue.description()));
            }
        }
        sendTasks(player, areaKey, activeIssues);
    }

    public void sendTasks(Player player) {
        String areaKey = currentArea(player);
        if (areaKey == null) {
            player.sendMessage(plugin.prefixedMessage("&7No restoration tasks are available outside a tracked area."));
            return;
        }
        sendTasks(player, areaKey, issues(areaKey));
    }

    private void sendTasks(Player player, String areaKey, List<Issue> activeIssues) {
        Set<String> available = new HashSet<>();
        for (Issue issue : activeIssues) available.add(issue.id());
        player.sendMessage(plugin.message("&eRestoration tasks:"));
        boolean found = false;
        for (String taskId : TASK_IDS) {
            TaskDefinition definition = taskDefinition(taskId);
            if (definition == null) continue;
            TaskState state = taskProgress.get(taskKey(areaKey, player.getUniqueId(), taskId));
            if (!available.contains(taskId) && (state == null || state.progress == 0)) continue;
            found = true;
            int progress = state == null ? 0 : state.progress;
            String status = state != null && state.completed ? "Completed"
                    : progress + "/" + definition.target();
            player.sendMessage(plugin.message("&6" + definition.name() + " &8[" + status + "]"));
            player.sendMessage(plugin.message("&7" + definition.description()));
        }
        if (!found) player.sendMessage(plugin.message("&7No restoration tasks are currently needed."));
    }

    public boolean isCleanupMaterial(Material material) {
        return plugin.getConfig().getStringList("environmental-challenges.tasks.cleanup.materials")
                .stream().anyMatch(value -> material.name().equalsIgnoreCase(value));
    }

    private boolean isHomeArea(String areaKey) {
        return homes.containsValue(areaKey);
    }

    private String taskKey(String areaKey, UUID playerId, String taskId) {
        return areaKey + "|" + playerId + "|" + taskId;
    }

    private record TaskDefinition(String id, String name, String description, int target) { }
    private record Issue(String id, String label, String description) { }
    private record Reward(Material material, int minimum, int maximum, double weight) { }

    private static final class TaskState {
        private int progress;
        private boolean completed;

        private TaskState(int progress, boolean completed) {
            this.progress = progress;
            this.completed = completed;
        }
    }
}
