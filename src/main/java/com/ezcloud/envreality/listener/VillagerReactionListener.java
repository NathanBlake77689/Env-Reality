package com.ezcloud.envreality.listener;

import com.ezcloud.envreality.EnvRealityPlugin;
import com.ezcloud.envreality.data.EcosystemMetrics;
import com.ezcloud.envreality.service.MissionService;
import com.ezcloud.envreality.service.RegionService;
import com.ezcloud.envreality.service.RegionalReputationService;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.entity.Villager;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.event.player.PlayerInteractAtEntityEvent;
import org.bukkit.event.player.PlayerQuitEvent;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

public final class VillagerReactionListener implements Listener {
    private final EnvRealityPlugin plugin;
    private final RegionService regions;
    private final RegionalReputationService reputation;
    private final MissionService missions;
    private final Map<UUID, Long> lastDialogueAt = new HashMap<>();

    public VillagerReactionListener(EnvRealityPlugin plugin, RegionService regions,
                                    RegionalReputationService reputation, MissionService missions) {
        this.plugin = plugin;
        this.regions = regions;
        this.reputation = reputation;
        this.missions = missions;
    }

    @EventHandler(ignoreCancelled = true, priority = EventPriority.MONITOR)
    public void onVillagerInteract(PlayerInteractEntityEvent event) {
        react(event.getPlayer(), event.getRightClicked());
    }

    @EventHandler(ignoreCancelled = true, priority = EventPriority.MONITOR)
    public void onVillagerInteractAt(PlayerInteractAtEntityEvent event) {
        react(event.getPlayer(), event.getRightClicked());
    }

    private void react(Player player, Entity target) {
        FileConfiguration config = plugin.getConfig();
        if (!config.getBoolean("villagers.enabled", true)
                || !(target instanceof Villager)) return;

        long cooldownMillis = Math.max(0L, Math.min(86_400L,
                config.getLong("villagers.cooldown-seconds", 30L))) * 1000L;
        long now = System.currentTimeMillis();
        if (cooldownMillis > 0) {
            Long previous = lastDialogueAt.get(player.getUniqueId());
            if (previous != null && now - previous < cooldownMillis) return;
            lastDialogueAt.put(player.getUniqueId(), now);
        }

        String regionKey = regions.key(target.getLocation());
        EcosystemMetrics.Condition condition = regions.ecosystemForKey(regionKey).condition();
        int score = reputation.score(player, regionKey);
        String conditionLine = config.getString("villagers.dialogue.conditions." + condition.name(),
                defaultConditionLine(condition));
        String reputationLine = config.getString(
                "villagers.dialogue.reputation." + reputation.level(score).name(),
                defaultReputationLine(reputation.level(score)));
        String message = format(conditionLine, player, regionKey, score);

        MissionService.MissionDefinition offered = missions.firstAvailableRequest(
                player, regionKey, target.getLocation().getBlock().getBiome());
        if (offered != null) {
            String offer = config.getString("villagers.dialogue.mission-offer",
                    "&bI have a restoration request for you: {mission}.");
            reputationLine = offer.replace("{mission}", offered.name());
        }
        if (reputationLine != null && !reputationLine.isBlank()) {
            message += " " + format(reputationLine, player, regionKey, score);
        }
        player.sendMessage(plugin.message(message));
    }

    @EventHandler
    public void onPlayerQuit(PlayerQuitEvent event) {
        lastDialogueAt.remove(event.getPlayer().getUniqueId());
    }

    private String format(String line, Player player, String regionKey, int score) {
        return line.replace("{player}", player.getName())
                .replace("{region}", regionKey.replace('|', ' '))
                .replace("{reputation}", reputation.label(score));
    }

    private String defaultConditionLine(EcosystemMetrics.Condition condition) {
        return switch (condition) {
            case HEALTHY -> "&aThe region around here is thriving.";
            case STRESSED -> "&eWildlife has grown scarce in this region.";
            case RECOVERING -> "&aWe have seen the region begin to recover.";
        };
    }

    private String defaultReputationLine(RegionalReputationService.Level level) {
        return switch (level) {
            case HIGH -> "&7Your good work is remembered here.";
            case NEUTRAL -> "";
            case LOW -> "&cThe people here remain wary of you.";
        };
    }
}
