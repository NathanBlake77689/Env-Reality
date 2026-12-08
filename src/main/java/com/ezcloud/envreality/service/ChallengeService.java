package com.ezcloud.envreality.service;

import com.ezcloud.envreality.EnvRealityPlugin;
import com.ezcloud.envreality.data.ChallengeContribution;
import com.ezcloud.envreality.data.EcosystemMetrics;
import com.ezcloud.envreality.data.RealityDatabase;
import com.ezcloud.envreality.data.ServerChallenge;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

import java.util.*;
import java.util.concurrent.ThreadLocalRandom;

public final class ChallengeService {
    private final EnvRealityPlugin plugin;
    private final RealityDatabase database;
    private final RegionService regions;
    private final Map<String, ChallengeDefinition> definitions = new LinkedHashMap<>();
    private final Map<UUID, ChallengeContribution> contributions = new HashMap<>();
    private final Map<UUID, String> participants = new HashMap<>();
    private final Map<UUID, List<String>> pendingRewards;
    private final Map<String, Boolean> challengeRegions = new HashMap<>();
    private ServerChallenge active;
    private ChallengeDefinition activeDefinition;
    private long nextStartAt;

    public ChallengeService(EnvRealityPlugin plugin, RealityDatabase database, RegionService regions) {
        this.plugin = plugin;
        this.database = database;
        this.regions = regions;
        pendingRewards = database.loadUnclaimedChallengeRewards();
        reloadDefinitions();
        active = database.loadLatestChallenge();
        if (active != null) {
            activeDefinition = definitionForActive();
            contributions.clear();
            for (ChallengeContribution contribution : database.loadChallengeContributions(active.runId())) {
                contributions.put(contribution.playerId(), contribution);
            }
            participants.putAll(database.loadChallengeParticipants(active.runId()));
            challengeRegions.putAll(database.loadChallengeRegions(active.runId()));
            if (active.status() != ServerChallenge.Status.ACTIVE) {
                nextStartAt = System.currentTimeMillis() + autoStartDelayMillis();
            }
        } else {
            nextStartAt = System.currentTimeMillis() + autoStartDelayMillis();
        }
    }

    public void reloadDefinitions() {
        definitions.clear();
        ConfigurationSection section = plugin.getConfig().getConfigurationSection("challenges.definitions");
        if (section != null) {
            for (String id : section.getKeys(false)) {
                ConfigurationSection values = section.getConfigurationSection(id);
                if (values == null) {
                    plugin.getLogger().warning("Skipping challenge '" + id + "': expected a configuration section.");
                    continue;
                }
                String challengeId = id.toLowerCase(Locale.ROOT);
                if (!challengeId.matches("[a-z0-9][a-z0-9_-]*")) {
                    plugin.getLogger().warning("Skipping challenge '" + id + "': IDs may contain only lowercase letters, numbers, underscores, and hyphens.");
                    continue;
                }
                ChallengeType type = ChallengeType.fromConfig(values.getString("type", ""));
                if (type == null) {
                    plugin.getLogger().warning("Skipping challenge '" + id + "': type must be saplings, regions-restored, or wildlife-breeding.");
                    continue;
                }
                int goal = values.getInt("goal", 0);
                int maximumGoal = type == ChallengeType.REGIONS_RESTORED ? 10_000 : 1_000_000;
                if (goal < 1 || goal > maximumGoal) {
                    plugin.getLogger().warning("Skipping challenge '" + id + "': goal must be between 1 and " + maximumGoal + ".");
                    continue;
                }
                int durationHours = values.getInt("duration-hours", 168);
                if (durationHours < 1 || durationHours > 87_600) {
                    plugin.getLogger().warning("Skipping challenge '" + id + "': duration-hours must be between 1 and 87600.");
                    continue;
                }
                int healthTarget = values.getInt("region-health-target", 80);
                if (type == ChallengeType.REGIONS_RESTORED && (healthTarget < 1 || healthTarget > 100)) {
                    plugin.getLogger().warning("Skipping challenge '" + id + "': region-health-target must be between 1 and 100.");
                    continue;
                }
                definitions.put(challengeId, new ChallengeDefinition(
                        challengeId,
                        values.getString("name", challengeId),
                        values.getString("description", "Complete the community restoration goal."),
                        type,
                        goal,
                        durationHours * 3_600_000L,
                        healthTarget,
                        values.getString("reward-command", "").trim()));
            }
        }
        if (active != null) activeDefinition = definitionForActive();
    }

    public Collection<ChallengeDefinition> definitions() {
        return Collections.unmodifiableCollection(definitions.values());
    }

    public ChallengeDefinition definition(String id) {
        return definitions.get(id);
    }

    public ChallengeDefinition activeDefinition() {
        return activeDefinition;
    }

    public ServerChallenge active() {
        return active;
    }

    public boolean isParticipant(Player player) {
        return participants.containsKey(player.getUniqueId());
    }

    public void accept(Player player) {
        if (!isActive() || activeDefinition == null) {
            player.sendMessage(plugin.prefixedMessage("&cThere is no active challenge to accept."));
            return;
        }

        UUID playerId = player.getUniqueId();
        String regionKey = regions.key(player.getLocation());
        if (participants.containsKey(playerId)) {
            player.sendMessage(plugin.prefixedMessage("&eYou have already accepted this challenge."));
            showAcceptedLocation(player);
            return;
        }
        if (activeDefinition.type() == ChallengeType.REGIONS_RESTORED
                && (!belowTarget(regions.ecosystemForKey(regionKey), activeDefinition.regionHealthTarget())
                || challengeRegions.getOrDefault(regionKey, false))) {
            player.sendMessage(plugin.prefixedMessage(
                    "&cThis region does not need restoration for the active challenge. Accept from a region below the health target."));
            return;
        }

        participants.put(playerId, regionKey);
        database.saveChallengeParticipant(active.runId(), playerId, regionKey);
        player.sendMessage(plugin.prefixedMessage("&aChallenge accepted: &f" + activeDefinition.name()));
        showAcceptedLocation(player);
    }

    public void showAcceptedLocation(Player player) {
        if (!isActive()) return;
        String regionKey = participants.get(player.getUniqueId());
        if (regionKey == null) return;

        String location = destination(regionKey);
        String guidance = activeDefinition != null
                && activeDefinition.type() == ChallengeType.REGIONS_RESTORED
                ? " &7(start here; restoration can continue in other regions)."
                : " &7(complete the objective within this region).";
        player.sendMessage(plugin.message("&7Challenge destination: &f" + location + guidance));
        player.sendActionBar(plugin.message("&eChallenge destination: &f" + location));
    }

    public void deliverPendingRewards(Player player) {
        if (plugin.getConfig().getBoolean("challenges.completion-rewards-enabled", true)) {
            UUID playerId = player.getUniqueId();
            List<String> runIds = pendingRewards.get(playerId);
            if (runIds != null) {
                for (String runId : new ArrayList<>(runIds)) {
                    issueCompletionReward(player);
                    database.markChallengeRewardClaimed(runId, playerId);
                    runIds.remove(runId);
                }
                if (runIds.isEmpty()) pendingRewards.remove(playerId);
            }
        }
        showAcceptedLocation(player);
    }

    public List<ChallengeContribution> topContributions() {
        List<ChallengeContribution> result = new ArrayList<>(contributions.values());
        result.sort((left, right) -> Integer.compare(right.contribution(), left.contribution()));
        return result;
    }

    public void tick() {
        long now = System.currentTimeMillis();
        if (active != null && active.status() == ServerChallenge.Status.ACTIVE && now >= active.endsAt()) {
            active = active.withStatus(ServerChallenge.Status.EXPIRED);
            database.saveChallenge(active);
            broadcast("messages.challenge-expired", "&eThe restoration challenge has expired: {name}.", "the community");
            nextStartAt = now + autoStartDelayMillis();
        }
        if ((active == null || active.status() != ServerChallenge.Status.ACTIVE)
                && plugin.getConfig().getBoolean("challenges.enabled", true)
                && plugin.getConfig().getBoolean("challenges.auto-start", true)
                && now >= nextStartAt && !definitions.isEmpty()) {
            List<ChallengeDefinition> choices = new ArrayList<>(definitions.values());
            start(choices.get(ThreadLocalRandom.current().nextInt(choices.size())));
        }
    }

    public boolean start(String id) {
        if (!plugin.getConfig().getBoolean("challenges.enabled", true)) return false;
        ChallengeDefinition definition = definitions.get(id.toLowerCase(Locale.ROOT));
        if (definition == null) return false;
        if (active != null && active.status() == ServerChallenge.Status.ACTIVE) return false;
        start(definition);
        return true;
    }

    private void start(ChallengeDefinition definition) {
        long now = System.currentTimeMillis();
        String runId = definition.id() + "-" + UUID.randomUUID();
        long endsAt = now + definition.durationMillis();
        active = new ServerChallenge(runId, definition.id(), definition.type().configName(),
                definition.goal(), definition.regionHealthTarget(), 0, now, endsAt,
                definition.rewardCommand(), ServerChallenge.Status.ACTIVE);
        activeDefinition = definition;
        contributions.clear();
        participants.clear();
        challengeRegions.clear();
        database.saveChallenge(active);
        broadcast("messages.challenge-started",
                "&aA community restoration challenge has begun: {name} — {goal}.", "the community");
    }

    public void recordSapling(Player player, Location location, EcosystemMetrics before, EcosystemMetrics after) {
        if (!isActive() || activeDefinition == null || !isParticipatingAt(player, location)) return;
        String regionKey = regions.key(location);
        switch (activeDefinition.type()) {
            case SAPLINGS -> addProgress(player, 1);
            case REGIONS_RESTORED -> processRegionRestoration(player, regionKey, before, after);
            case WILDLIFE_BREEDING -> { }
        }
    }

    public void recordWildlifeBirth(Player player, Location location, EcosystemMetrics before,
                                    EcosystemMetrics after) {
        if (!isActive() || activeDefinition == null || !isParticipatingAt(player, location)) return;
        String regionKey = regions.key(location);
        switch (activeDefinition.type()) {
            case SAPLINGS -> { }
            case REGIONS_RESTORED -> processRegionRestoration(player, regionKey, before, after);
            case WILDLIFE_BREEDING -> addProgress(player, 1);
        }
    }

    private void processRegionRestoration(Player player, String regionKey, EcosystemMetrics before,
                                          EcosystemMetrics after) {
        int healthTarget = activeDefinition.regionHealthTarget();
        boolean restored = challengeRegions.getOrDefault(regionKey, false);
        boolean saveRegion = false;
        if (!challengeRegions.containsKey(regionKey)) {
            if (!belowTarget(before, healthTarget)) return;
            challengeRegions.put(regionKey, false);
            saveRegion = true;
        }
        if (restored) return;

        updateContribution(player, 1);
        boolean challengeCompleted = false;
        if (!belowTarget(after, healthTarget)) {
            challengeRegions.put(regionKey, true);
            saveRegion = true;
            challengeCompleted = advanceProgress(1);
        }
        database.saveChallengeUpdate(active, player.getUniqueId(), player.getName(), 1,
                saveRegion ? regionKey : null, saveRegion ? challengeRegions.get(regionKey) : null);
        if (challengeCompleted) complete(player);
    }

    private boolean belowTarget(EcosystemMetrics metrics, int target) {
        return metrics.treeHealth() < target || metrics.wildlifeHealth() < target;
    }

    private boolean isParticipatingAt(Player player, Location location) {
        String acceptedRegion = participants.get(player.getUniqueId());
        return acceptedRegion != null && (activeDefinition != null
                && activeDefinition.type() == ChallengeType.REGIONS_RESTORED
                || acceptedRegion.equals(regions.key(location)));
    }

    private void addProgress(Player player, int amount) {
        if (!isActive()) return;
        updateContribution(player, amount);
        boolean challengeCompleted = advanceProgress(amount);
        database.saveChallengeUpdate(active, player.getUniqueId(), player.getName(), amount, null, null);
        if (challengeCompleted) complete(player);
    }

    private boolean advanceProgress(int amount) {
        int next = Math.min(active.goal(), active.progress() + amount);
        active = active.withProgress(next);
        if (next >= active.goal()) {
            active = active.withStatus(ServerChallenge.Status.COMPLETED);
            return true;
        }
        return false;
    }

    private void updateContribution(Player player, int amount) {
        ChallengeContribution existing = contributions.get(player.getUniqueId());
        int next = (existing == null ? 0 : existing.contribution()) + amount;
        contributions.put(player.getUniqueId(),
                new ChallengeContribution(player.getUniqueId(), player.getName(), next));
    }

    private void complete(Player player) {
        broadcast("messages.challenge-completed",
                "&aCommunity challenge complete! {player} helped achieve: {goal}.", player.getName());
        for (ChallengeContribution contribution : contributions.values()) {
            if (contribution.contribution() <= 0 || !participants.containsKey(contribution.playerId())) continue;
            pendingRewards.computeIfAbsent(contribution.playerId(), ignored -> new ArrayList<>()).add(active.runId());
            Player recipient = Bukkit.getPlayer(contribution.playerId());
            if (recipient != null) deliverPendingRewards(recipient);
        }
        if (activeDefinition != null && plugin.getConfig().getBoolean("challenges.rewards-enabled", false)
                && !activeDefinition.rewardCommand().isEmpty()) {
            String command = activeDefinition.rewardCommand().replace("{player}", player.getName())
                    .replace("{challenge}", activeDefinition.id());
            if (!Bukkit.dispatchCommand(Bukkit.getConsoleSender(), command)) {
                plugin.getLogger().warning("Reward command for challenge '" + activeDefinition.id() + "' was not handled.");
                player.sendMessage(plugin.prefixedMessage("&eThe challenge reward could not be issued. Contact an administrator."));
            }
        }
        nextStartAt = System.currentTimeMillis() + autoStartDelayMillis();
    }

    private void issueCompletionReward(Player player) {
        List<Material> materials = new ArrayList<>();
        for (String configured : plugin.getConfig().getStringList("challenges.completion-reward-items")) {
            Material material = Material.matchMaterial(configured);
            if (material == null || !material.isItem() || material.isAir()) {
                plugin.getLogger().warning("Ignoring invalid challenge reward item '" + configured + "'.");
                continue;
            }
            materials.add(material);
        }
        if (!materials.isEmpty()) {
            Material material = materials.get(ThreadLocalRandom.current().nextInt(materials.size()));
            Map<Integer, ItemStack> leftovers = player.getInventory().addItem(
                    new ItemStack(material, material.getMaxStackSize()));
            leftovers.values().forEach(item -> player.getWorld().dropItemNaturally(player.getLocation(), item));
        } else {
            plugin.getLogger().warning("No valid items are configured for challenge completion rewards.");
        }

        int experience = Math.max(0, plugin.getConfig().getInt("challenges.completion-reward-xp", 25));
        if (experience > 0) player.giveExp(experience);
        player.sendMessage(plugin.prefixedMessage("&aChallenge reward: &f"
                + (materials.isEmpty() ? "XP only" : "one random stack") + " &7and &f" + experience + " XP."));
    }

    private String destination(String regionKey) {
        String[] parts = regionKey.split("\\|", -1);
        if (parts.length != 3) return regionKey.replace('|', ' ');
        try {
            long regionX = Long.parseLong(parts[1]);
            long regionZ = Long.parseLong(parts[2]);
            long regionSize = Math.max(1L, plugin.getConfig().getLong("region-size", 8L));
            long x = (regionX * regionSize + regionSize / 2L) * 16L;
            long z = (regionZ * regionSize + regionSize / 2L) * 16L;
            return parts[0] + " (" + x + ", " + z + ")";
        } catch (NumberFormatException e) {
            return regionKey.replace('|', ' ');
        }
    }

    private boolean isActive() {
        return plugin.getConfig().getBoolean("challenges.enabled", true)
                && active != null && active.status() == ServerChallenge.Status.ACTIVE;
    }

    private ChallengeDefinition definitionForActive() {
        if (active == null) return null;
        ChallengeType type = ChallengeType.fromConfig(active.type());
        if (type == null) return null;
        ChallengeDefinition configured = definitions.get(active.definitionId());
        String name = configured == null ? active.definitionId() : configured.name();
        String description = configured == null ? "Community restoration challenge." : configured.description();
        return new ChallengeDefinition(active.definitionId(), name, description, type, active.goal(),
                active.endsAt() - active.startedAt(), active.regionHealthTarget(), active.rewardCommand());
    }

    private long autoStartDelayMillis() {
        long seconds = Math.max(1L, plugin.getConfig().getLong("challenges.auto-start-delay-seconds", 30L));
        return Math.min(seconds, 86_400L) * 1000L;
    }

    private void broadcast(String path, String fallback, String playerName) {
        ChallengeDefinition definition = definitionForActive();
        String name = definition == null ? active == null ? "Restoration challenge" : active.definitionId()
                : definition.name();
        String goal = definition == null ? active == null ? "" : active.progress() + "/" + active.goal()
                : definition.objective();
        String message = plugin.getConfig().getString(path, fallback)
                .replace("{name}", name)
                .replace("{goal}", goal)
                .replace("{player}", playerName);
        Bukkit.getServer().broadcast(plugin.prefixedMessage(message));
    }

    public enum ChallengeType {
        SAPLINGS("saplings"),
        REGIONS_RESTORED("regions-restored"),
        WILDLIFE_BREEDING("wildlife-breeding");

        private final String configName;

        ChallengeType(String configName) {
            this.configName = configName;
        }

        public String configName() {
            return configName;
        }

        private static ChallengeType fromConfig(String value) {
            for (ChallengeType type : values()) {
                if (type.configName.equalsIgnoreCase(value)) return type;
            }
            return null;
        }
    }

    public record ChallengeDefinition(
            String id,
            String name,
            String description,
            ChallengeType type,
            int goal,
            long durationMillis,
            int regionHealthTarget,
            String rewardCommand
    ) {
        public String objective() {
            return switch (type) {
                case SAPLINGS -> "Plant " + goal + " saplings worldwide";
                case REGIONS_RESTORED -> "Restore " + goal + " regions to " + regionHealthTarget + "% tree and wildlife health";
                case WILDLIFE_BREEDING -> "Record " + goal + " successful player-attributed animal breedings";
            };
        }
    }
}
