package com.ezcloud.envreality.listener;

import com.ezcloud.envreality.EnvRealityPlugin;
import com.ezcloud.envreality.service.MissionService;
import com.ezcloud.envreality.service.RegionService;
import com.ezcloud.envreality.service.RegionalReputationService;
import com.ezcloud.envreality.service.ChallengeService;
import com.ezcloud.envreality.service.EnvironmentalChallengeService;
import com.ezcloud.envreality.data.EcosystemMetrics;
import org.bukkit.Material;
import org.bukkit.Tag;
import org.bukkit.entity.Animals;
import org.bukkit.entity.Player;
import org.bukkit.event.*;
import org.bukkit.event.block.*;
import org.bukkit.event.entity.*;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;

public final class ActivityListener implements Listener {
    private final EnvRealityPlugin plugin;
    private final RegionService regions;
    private final MissionService missions;
    private final RegionalReputationService reputation;
    private final ChallengeService challenges;
    private final EnvironmentalChallengeService environmentalChallenges;
    public ActivityListener(EnvRealityPlugin plugin, RegionService regions, MissionService missions,
                            RegionalReputationService reputation, ChallengeService challenges,
                            EnvironmentalChallengeService environmentalChallenges) {
        this.plugin = plugin;
        this.regions = regions;
        this.missions = missions;
        this.reputation = reputation;
        this.challenges = challenges;
        this.environmentalChallenges = environmentalChallenges;
    }

    @EventHandler(ignoreCancelled = true, priority = EventPriority.MONITOR)
    public void onBreak(BlockBreakEvent event) {
        Material type = event.getBlock().getType();
        boolean crop = type == Material.WHEAT || type == Material.CARROTS || type == Material.POTATOES
                || type == Material.BEETROOTS || type == Material.NETHER_WART || type == Material.COCOA
                || type == Material.MELON || type == Material.PUMPKIN;
        if (plugin.getConfig().getBoolean("tracking.block-breaks", true)) {
            if (crop && plugin.getConfig().getBoolean("tracking.crops-harvested", true))
                regions.record(event.getBlock().getLocation(), RegionService.Activity.CROP_HARVEST);
            else regions.record(event.getBlock().getLocation(), RegionService.Activity.BLOCK_BREAK);
        }

        if (plugin.getConfig().getBoolean("tracking.trees-cut", true)
                && Tag.LOGS.isTagged(type)) {
            var location = event.getBlock().getLocation();
            regions.record(location, RegionService.Activity.TREE_CUT);
            reputation.penalizeHarmfulAction(event.getPlayer().getUniqueId(), regions.key(location),
                    "reputation.harmful.log-cut");
            missions.recordAction(event.getPlayer(), location, RegionService.Activity.TREE_CUT, event.getBlock().getBiome());
        }
        if (plugin.getConfig().getBoolean("tracking.ore-mining", true) && isOre(type)) {
            regions.record(event.getBlock().getLocation(), RegionService.Activity.ORE_MINE);
        }
        if (environmentalChallenges.isCleanupMaterial(type)) {
            var location = event.getBlock().getLocation();
            EcosystemMetrics before = regions.ecosystem(location);
            regions.record(location, RegionService.Activity.POLLUTION_CLEANUP);
            environmentalChallenges.recordCleanup(event.getPlayer(), location, before);
        }
    }

    @EventHandler(ignoreCancelled = true, priority = EventPriority.MONITOR)
    public void onPlace(BlockPlaceEvent event) {
        if (plugin.getConfig().getBoolean("tracking.block-places", true))
            regions.record(event.getBlock().getLocation(), RegionService.Activity.BLOCK_PLACE);
        if (plugin.getConfig().getBoolean("tracking.saplings-planted", true)
                && Tag.SAPLINGS.isTagged(event.getBlockPlaced().getType())) {
            var location = event.getBlockPlaced().getLocation();
            EcosystemMetrics before = regions.ecosystem(location);
            regions.record(location, RegionService.Activity.SAPLING_PLANT);
            EcosystemMetrics after = regions.ecosystem(location);
            reputation.rewardRestoration(event.getPlayer().getUniqueId(), regions.key(location),
                    "reputation.restoration.sapling-planted");
            challenges.recordSapling(event.getPlayer(), location, before, after);
            environmentalChallenges.recordSapling(event.getPlayer(), location, before);
            missions.recordAction(event.getPlayer(), location, RegionService.Activity.SAPLING_PLANT,
                    event.getBlockPlaced().getBiome());
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onEntityDeath(EntityDeathEvent event) {
        if (event.getEntity().getKiller() == null) return;
        if (plugin.getConfig().getBoolean("tracking.entity-kills", true)) {
            regions.record(event.getEntity().getLocation(), RegionService.Activity.ENTITY_KILL);
        }
        if (event.getEntity() instanceof Animals
                && plugin.getConfig().getBoolean("tracking.wildlife-kills", true)) {
            regions.record(event.getEntity().getLocation(), RegionService.Activity.WILDLIFE_KILL);
            reputation.penalizeHarmfulAction(event.getEntity().getKiller().getUniqueId(),
                    regions.key(event.getEntity().getLocation()), "reputation.harmful.animal-hunted");
            missions.recordAction(event.getEntity().getKiller(), event.getEntity().getLocation(),
                    RegionService.Activity.WILDLIFE_KILL, event.getEntity().getLocation().getBlock().getBiome());
        }
    }

    @EventHandler(ignoreCancelled = true, priority = EventPriority.MONITOR)
    public void onAnimalBreed(EntityBreedEvent event) {
        if (plugin.getConfig().getBoolean("tracking.wildlife-births", true)) {
            var location = event.getEntity().getLocation();
            EcosystemMetrics before = regions.ecosystem(location);
            regions.record(location, RegionService.Activity.WILDLIFE_BIRTH);
            EcosystemMetrics after = regions.ecosystem(location);
            if (event.getBreeder() instanceof Player player) {
                challenges.recordWildlifeBirth(player, location, before, after);
                environmentalChallenges.recordBreed(player, location, before);
            }
        }
    }

    @EventHandler
    public void onPlayerJoin(PlayerJoinEvent event) {
        challenges.deliverPendingRewards(event.getPlayer());
        environmentalChallenges.deliverPendingRewards(event.getPlayer());
    }

    @EventHandler
    public void onPlayerQuit(PlayerQuitEvent event) {
        environmentalChallenges.onPlayerQuit(event.getPlayer());
    }

    private boolean isOre(Material material) {
        return material.name().endsWith("_ORE") || material == Material.ANCIENT_DEBRIS;
    }
}