package com.ezcloud.envreality.service;

import com.ezcloud.envreality.EnvRealityPlugin;
import com.ezcloud.envreality.data.EcosystemMetrics;
import com.ezcloud.envreality.data.MissionProgress;
import com.ezcloud.envreality.data.RealityDatabase;
import io.papermc.paper.registry.RegistryAccess;
import io.papermc.paper.registry.RegistryKey;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.NamespacedKey;
import org.bukkit.block.Biome;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.entity.Player;

import java.util.*;

public final class MissionService {
    private final EnvRealityPlugin plugin;
    private final RegionService regions;
    private final RealityDatabase database;
    private final RegionalReputationService reputation;
    private final Map<String, MissionProgress> progress = new HashMap<>();
    private Map<String, MissionDefinition> definitions = Collections.emptyMap();

    public MissionService(EnvRealityPlugin plugin, RegionService regions, RealityDatabase database,
                          RegionalReputationService reputation) {
        this.plugin = plugin;
        this.regions = regions;
        this.database = database;
        this.reputation = reputation;
        progress.putAll(database.loadMissionProgress());
        reloadDefinitions();
    }

    public void reloadDefinitions() {
        Map<String, MissionDefinition> loaded = new LinkedHashMap<>();
        if (!plugin.getConfig().getBoolean("missions.enabled", true)) {
            definitions = Collections.emptyMap();
            return;
        }
        ConfigurationSection section = plugin.getConfig().getConfigurationSection("missions.definitions");
        if (section != null) {
            for (String id : section.getKeys(false)) {
                ConfigurationSection definition = section.getConfigurationSection(id);
                if (definition == null) {
                    plugin.getLogger().warning("Skipping mission '" + id + "': expected a configuration section.");
                    continue;
                }
                String missionId = id.toLowerCase(Locale.ROOT);
                if (!missionId.matches("[a-z0-9][a-z0-9_-]*")) {
                    plugin.getLogger().warning("Skipping mission '" + id + "': IDs may contain only lowercase letters, numbers, underscores, and hyphens.");
                    continue;
                }
                MissionDefinition parsed = parseDefinition(missionId, definition);
                if (parsed != null) loaded.put(parsed.id(), parsed);
            }
        }
        definitions = Collections.unmodifiableMap(loaded);
    }

    private MissionDefinition parseDefinition(String id, ConfigurationSection section) {
        String typeValue = section.getString("type", "").toLowerCase(Locale.ROOT);
        MissionType type;
        if ("saplings".equals(typeValue)) {
            type = MissionType.SAPLINGS;
        } else if ("tree-health".equals(typeValue)) {
            type = MissionType.TREE_HEALTH;
        } else {
            plugin.getLogger().warning("Skipping mission '" + id + "': type must be saplings or tree-health.");
            return null;
        }

        int target = section.getInt("target", 0);
        if (target < 1 || target > 1_000_000 || (type == MissionType.TREE_HEALTH && target > 100)) {
            plugin.getLogger().warning("Skipping mission '" + id + "': target must be between 1 and "
                    + (type == MissionType.TREE_HEALTH ? "100." : "1000000."));
            return null;
        }

        String scopeValue = section.getString("scope", "current-region").toLowerCase(Locale.ROOT);
        MissionScope scope;
        if ("current-region".equals(scopeValue)) {
            scope = MissionScope.CURRENT_REGION;
        } else if ("region".equals(scopeValue)) {
            scope = MissionScope.REGION;
        } else if ("biome".equals(scopeValue)) {
            scope = MissionScope.BIOME;
        } else {
            plugin.getLogger().warning("Skipping mission '" + id + "': scope must be current-region, region, or biome.");
            return null;
        }

        String regionKey = section.getString("region-key", "").trim();
        String regionName = section.getString("region-name", "configured region");
        String biomeName = section.getString("biome", "").toLowerCase(Locale.ROOT);
        if (scope == MissionScope.REGION
                && !regionKey.matches("^[^|]+\\|-?\\d+\\|-?\\d+$")) {
            plugin.getLogger().warning("Skipping mission '" + id + "': region-key must use world|regionX|regionZ format.");
            return null;
        }
        if (scope == MissionScope.BIOME) {
            Biome biome = RegistryAccess.registryAccess().getRegistry(RegistryKey.BIOME)
                    .get(NamespacedKey.minecraft(biomeName));
            if (biome == null) {
                plugin.getLogger().warning("Skipping mission '" + id + "': unknown biome '" + biomeName + "'.");
                return null;
            }
            biomeName = biome.getKey().getKey().toUpperCase(Locale.ROOT);
        }
        if (type == MissionType.TREE_HEALTH && scope == MissionScope.BIOME) {
            plugin.getLogger().warning("Skipping mission '" + id + "': tree-health missions must target a region.");
            return null;
        }
        if (section.getBoolean("require-stressed", false) && scope == MissionScope.BIOME) {
            plugin.getLogger().warning("Skipping mission '" + id + "': require-stressed is only supported for region scopes.");
            return null;
        }

        return new MissionDefinition(
                id,
                section.getString("name", id),
                section.getString("description", "Complete the configured restoration goal."),
                type,
                target,
                scope,
                regionKey,
                regionName,
                biomeName,
                section.getBoolean("require-stressed", false),
                section.getInt("minimum-reputation", 0),
                section.getString("reward-command", "").trim());
    }

    public Collection<MissionDefinition> definitions() {
        return definitions.values();
    }

    public MissionDefinition firstAvailableRequest(Player player, String regionKey, Biome biome) {
        int regionalScore = reputation.score(player, regionKey);
        int activeLimit = Math.max(0, plugin.getConfig().getInt("missions.max-active-per-player", 3));
        if (activeMissions(player.getUniqueId()).size() >= activeLimit) return null;

        for (MissionDefinition definition : definitions.values()) {
            if (regionalScore < definition.minimumReputation()) continue;
            MissionProgress current = getProgress(player.getUniqueId(), definition.id());
            if (current != null && current.active()) continue;
            int completionLimit = Math.max(0,
                    plugin.getConfig().getInt("missions.max-completions-per-player", 1));
            if (current != null && completionLimit > 0 && current.completions() >= completionLimit) continue;

            boolean applies = switch (definition.scope()) {
                case CURRENT_REGION -> regions.key(player.getLocation()).equals(regionKey);
                case REGION -> definition.regionKey().equals(regionKey);
                case BIOME -> definition.biomeName().equalsIgnoreCase(biome.getKey().getKey());
            };
            if (!applies) continue;
            if (definition.requireStressed()
                    && regions.ecosystemForKey(regionKey).condition() == EcosystemMetrics.Condition.HEALTHY) continue;
            if (definition.type() == MissionType.TREE_HEALTH
                    && regions.ecosystemForKey(regionKey).treeHealth() >= definition.target()) continue;
            return definition;
        }
        return null;
    }

    public String scopeLabel(MissionDefinition definition, MissionProgress current) {
        return definition.scope() == MissionScope.CURRENT_REGION
                ? current.scopeValue()
                : definition.scopeLabel();
    }

    public MissionProgress getProgress(UUID playerId, String missionId) {
        return progress.get(progressKey(playerId, missionId));
    }

    public List<MissionProgress> activeMissions(UUID playerId) {
        List<MissionProgress> result = new ArrayList<>();
        for (MissionProgress mission : progress.values()) {
            if (mission.playerId().equals(playerId) && mission.active()) result.add(mission);
        }
        result.sort((left, right) -> left.missionId().compareTo(right.missionId()));
        return result;
    }

    public void accept(Player player, String missionId) {
        MissionDefinition definition = definitions.get(missionId);
        if (definition == null) {
            player.sendMessage(plugin.prefixedMessage("&cThat mission is not available."));
            return;
        }

        String playerRegionKey = regions.key(player.getLocation());
        String reputationRegionKey = definition.scope() == MissionScope.REGION
                ? definition.regionKey() : playerRegionKey;
        int currentReputation = reputation.score(player, reputationRegionKey);
        if (currentReputation < definition.minimumReputation()) {
            player.sendMessage(plugin.prefixedMessage("&cThis mission requires regional reputation "
                    + definition.minimumReputation() + "; your current standing is " + currentReputation + "."));
            return;
        }

        MissionProgress existing = getProgress(player.getUniqueId(), missionId);
        if (existing != null && existing.active()) {
            player.sendMessage(plugin.prefixedMessage("&eYou already have that mission active."));
            return;
        }
        int completionLimit = Math.max(0, plugin.getConfig().getInt("missions.max-completions-per-player", 1));
        if (existing != null && completionLimit > 0 && existing.completions() >= completionLimit) {
            player.sendMessage(plugin.prefixedMessage("&cYou have reached the completion limit for that mission."));
            return;
        }
        int activeLimit = Math.max(0, plugin.getConfig().getInt("missions.max-active-per-player", 3));
        if (activeMissions(player.getUniqueId()).size() >= activeLimit) {
            player.sendMessage(plugin.prefixedMessage("&cYou have reached the active mission limit."));
            return;
        }

        String scopeValue = switch (definition.scope()) {
            case CURRENT_REGION -> regions.key(player.getLocation());
            case REGION -> definition.regionKey();
            case BIOME -> definition.biomeName();
        };
        int baselineTreeHealth = 100;
        if (definition.scope() != MissionScope.BIOME) {
            EcosystemMetrics metrics = regions.ecosystemForKey(scopeValue);
            if (definition.requireStressed() && metrics.condition() == EcosystemMetrics.Condition.HEALTHY) {
                player.sendMessage(plugin.prefixedMessage("&cThis mission requires a stressed or recovering region."));
                return;
            }
            baselineTreeHealth = metrics.treeHealth();
            if (definition.type() == MissionType.TREE_HEALTH && baselineTreeHealth >= definition.target()) {
                player.sendMessage(plugin.prefixedMessage("&cThis region already meets the tree-health goal."));
                return;
            }
        }

        MissionProgress accepted = new MissionProgress(
                player.getUniqueId(),
                missionId,
                0,
                0,
                true,
                existing == null ? 0 : existing.completions(),
                scopeValue,
                baselineTreeHealth,
                System.currentTimeMillis());
        save(accepted);
        player.sendMessage(plugin.prefixedMessage("&aMission accepted: &f" + definition.name()));
    }

    public void abandon(Player player, String missionId) {
        MissionProgress current = getProgress(player.getUniqueId(), missionId);
        if (current == null || !current.active()) {
            player.sendMessage(plugin.prefixedMessage("&cYou do not have that mission active."));
            return;
        }
        MissionProgress abandoned = new MissionProgress(
                current.playerId(), current.missionId(), current.progress(), current.restorationActions(), false,
                current.completions(), current.scopeValue(), current.baselineTreeHealth(), current.startedAt());
        save(abandoned);
        player.sendMessage(plugin.prefixedMessage("&eMission abandoned: &f" + missionId));
    }

    public void recordAction(Player player, Location location, RegionService.Activity activity, Biome biome) {
        List<MissionProgress> active = activeMissions(player.getUniqueId());
        for (MissionProgress current : active) {
            MissionDefinition definition = definitions.get(current.missionId());
            if (definition == null || !matchesScope(definition, current, location, biome)) continue;
            if (definition.type() == MissionType.SAPLINGS && activity == RegionService.Activity.SAPLING_PLANT) {
                int next = Math.min(definition.target(), current.progress() + 1);
                if (next >= definition.target()) {
                    complete(player, definition, current, next, regions.key(location));
                }
                else save(withProgress(current, next));
            } else if (definition.type() == MissionType.TREE_HEALTH
                    && (activity == RegionService.Activity.TREE_CUT || activity == RegionService.Activity.SAPLING_PLANT)) {
                MissionProgress updated = activity == RegionService.Activity.SAPLING_PLANT
                        ? withRestorationActions(current, current.restorationActions() + 1)
                        : current;
                updateTreeHealthMission(player, definition, updated,
                        activity == RegionService.Activity.SAPLING_PLANT);
            }
        }
    }

    public void refresh(Player player) {
        for (MissionProgress current : activeMissions(player.getUniqueId())) {
            MissionDefinition definition = definitions.get(current.missionId());
            if (definition != null && definition.type() == MissionType.TREE_HEALTH) {
                updateTreeHealthMission(player, definition, current, false);
            }
        }
    }

    private void updateTreeHealthMission(Player player, MissionDefinition definition, MissionProgress current,
                                         boolean restorationActionAdded) {
        int health = regions.ecosystemForKey(current.scopeValue()).treeHealth();
        if (current.restorationActions() > 0 && health >= definition.target()
                && current.baselineTreeHealth() < definition.target()) {
            complete(player, definition, current, health, current.scopeValue());
        } else if (health != current.progress() || restorationActionAdded) {
            save(withProgress(current, health));
        }
    }

    private boolean matchesScope(MissionDefinition definition, MissionProgress current, Location location, Biome biome) {
        return switch (definition.scope()) {
            case CURRENT_REGION, REGION -> current.scopeValue().equals(regions.key(location));
            case BIOME -> current.scopeValue().equalsIgnoreCase(biome.getKey().getKey());
        };
    }

    private void complete(Player player, MissionDefinition definition, MissionProgress current, int completedProgress,
                          String reputationRegionKey) {
        MissionProgress completed = new MissionProgress(
                current.playerId(), current.missionId(), completedProgress, current.restorationActions(), false,
                current.completions() + 1, current.scopeValue(), current.baselineTreeHealth(), current.startedAt());
        save(completed);
        reputation.rewardRestoration(player.getUniqueId(), reputationRegionKey,
                "reputation.restoration.mission-completed");
        player.sendMessage(plugin.prefixedMessage("&aMission complete: &f" + definition.name()));

        if (plugin.getConfig().getBoolean("missions.rewards-enabled", false)
                && !definition.rewardCommand().isEmpty()) {
            String command = definition.rewardCommand()
                    .replace("{player}", player.getName())
                    .replace("{mission}", definition.id());
            if (!Bukkit.dispatchCommand(Bukkit.getConsoleSender(), command)) {
                plugin.getLogger().warning("Reward command for mission '" + definition.id() + "' was not handled.");
                player.sendMessage(plugin.prefixedMessage("&eThe mission reward could not be issued. Contact an administrator."));
            }
        }
    }

    private MissionProgress withProgress(MissionProgress current, int value) {
        return new MissionProgress(
                current.playerId(), current.missionId(), value, current.restorationActions(),
                current.active(), current.completions(),
                current.scopeValue(), current.baselineTreeHealth(), current.startedAt());
    }

    private MissionProgress withRestorationActions(MissionProgress current, int actions) {
        return new MissionProgress(
                current.playerId(), current.missionId(), current.progress(), actions, current.active(),
                current.completions(), current.scopeValue(), current.baselineTreeHealth(), current.startedAt());
    }

    private void save(MissionProgress value) {
        progress.put(progressKey(value.playerId(), value.missionId()), value);
        database.saveMissionProgress(value);
    }

    private String progressKey(UUID playerId, String missionId) {
        return playerId + "|" + missionId;
    }

    public enum MissionType { SAPLINGS, TREE_HEALTH }

    public enum MissionScope { CURRENT_REGION, REGION, BIOME }

    public record MissionDefinition(
            String id,
            String name,
            String description,
            MissionType type,
            int target,
            MissionScope scope,
            String regionKey,
            String regionName,
            String biomeName,
            boolean requireStressed,
            int minimumReputation,
            String rewardCommand
    ) {
        public String objective() {
            return type == MissionType.SAPLINGS
                    ? "Plant " + target + " saplings"
                    : "Reach " + target + "% tree health";
        }

        public String scopeLabel() {
            return switch (scope) {
                case CURRENT_REGION -> "current region";
                case REGION -> regionName + " (" + regionKey + ")";
                case BIOME -> biomeName;
            };
        }
    }
}
