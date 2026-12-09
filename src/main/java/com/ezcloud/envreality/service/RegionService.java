package com.ezcloud.envreality.service;

import com.ezcloud.envreality.data.*;
import org.bukkit.Location;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

public final class RegionService {
    private static final EcosystemMetrics HEALTHY_ECOSYSTEM =
            new EcosystemMetrics(100, 100, 100, EcosystemMetrics.Condition.HEALTHY);
    private final Map<String, RegionStats> pending = new ConcurrentHashMap<>();
    private final Map<String, RegionStats> totals = new ConcurrentHashMap<>();
    private final int regionSize;
    private final RealityDatabase database;
    private final org.bukkit.plugin.java.JavaPlugin plugin;

    public RegionService(org.bukkit.plugin.java.JavaPlugin plugin, RealityDatabase database) {
        this.database = database;
        this.plugin = plugin;
        this.regionSize = Math.max(1, plugin.getConfig().getInt("region-size", 8));
        totals.putAll(database.loadAll());
    }

    public String key(Location loc) {
        int cx = loc.getBlockX() >> 4, cz = loc.getBlockZ() >> 4;
        return loc.getWorld().getName() + "|" + Math.floorDiv(cx, regionSize) + "|" + Math.floorDiv(cz, regionSize);
    }

    public void record(Location loc, Activity activity) {
        String regionKey = key(loc);
        long now = System.currentTimeMillis();
        pending.compute(regionKey, (k, s) -> {
            if (s == null) s = newPendingState(k, now);
            advanceRecovery(s, now);
            switch (activity) {
                case BLOCK_BREAK -> s.blocksBroken++;
                case BLOCK_PLACE -> s.blocksPlaced++;
                case ENTITY_KILL -> s.entitiesKilled++;
                case CROP_HARVEST -> s.cropsHarvested++;
                case TREE_CUT -> s.treesCut++;
                case SAPLING_PLANT -> s.saplingsPlanted++;
                case WILDLIFE_KILL -> s.wildlifeKilled++;
                case WILDLIFE_BIRTH -> s.wildlifeBorn++;
                case ORE_MINE -> s.oresMined++;
                case POLLUTION_CLEANUP -> { }
            }
            switch (activity) {
                case TREE_CUT -> s.treeHealth = adjust(s.treeHealth,
                        -Math.max(0.0, plugin.getConfig().getDouble("ecosystem.tree-loss-per-log", 2.0)));
                case SAPLING_PLANT -> s.treeHealth = adjust(s.treeHealth,
                        Math.max(0.0, plugin.getConfig().getDouble("ecosystem.tree-gain-per-sapling", 5.0)));
                case WILDLIFE_KILL -> s.wildlifeHealth = adjust(s.wildlifeHealth,
                        -wildlifeLossPerKill());
                case WILDLIFE_BIRTH -> s.wildlifeHealth = adjust(s.wildlifeHealth,
                        Math.max(0.0, plugin.getConfig().getDouble("ecosystem.wildlife-gain-per-birth", 2.0)));
                case ORE_MINE -> s.pollutionHealth = adjust(s.pollutionHealth,
                        -Math.max(0.0, plugin.getConfig().getDouble("ecosystem.pollution-loss-per-ore", 2.0)));
                case POLLUTION_CLEANUP -> {
                    s.pollutionCleaned++;
                    s.pollutionHealth = adjust(s.pollutionHealth,
                            Math.max(0.0, plugin.getConfig().getDouble("ecosystem.pollution-gain-per-cleanup", 5.0)));
                }
                default -> { }
            }
            s.ecosystemUpdatedAt = now;
            return s;
        });
    }

    public RegionStats get(Location loc) {
        return getForKey(key(loc));
    }

    public RegionStats getForKey(String regionKey) {
        RegionStats result = new RegionStats();
        RegionStats a = totals.get(regionKey), b = pending.get(regionKey);
        if (a != null) result.add(a);
        if (b != null) result.add(b);
        return result;
    }

    public EcosystemMetrics ecosystem(Location loc) {
        return ecosystemForKey(key(loc));
    }

    public EcosystemMetrics ecosystemForKey(String regionKey) {
        long now = System.currentTimeMillis();
        RegionStats state = pending.get(regionKey);
        if (state == null) {
            if (!totals.containsKey(regionKey)) return HEALTHY_ECOSYSTEM;
            state = pending.computeIfAbsent(regionKey, key -> newPendingState(key, now));
        }
        boolean recovering = advanceRecovery(state, now);
        return EcosystemMetrics.from(state, recovering);
    }

    private RegionStats newPendingState(String regionKey, long now) {
        RegionStats state = totals.containsKey(regionKey) ? totals.get(regionKey).copy() : new RegionStats();
        state.clearActivityCounts();
        if (state.ecosystemUpdatedAt <= 0) state.ecosystemUpdatedAt = now;
        return state;
    }

    private boolean advanceRecovery(RegionStats stats, long now) {
        if (stats.ecosystemUpdatedAt <= 0) {
            stats.ecosystemUpdatedAt = now;
            return false;
        }
        long elapsed = now - stats.ecosystemUpdatedAt;
        if (elapsed <= 0) return false;

        double hours = elapsed / 3_600_000.0;
        double oldTreeHealth = stats.treeHealth;
        double oldWildlifeHealth = stats.wildlifeHealth;
        double oldPollutionHealth = stats.pollutionHealth;
        stats.treeHealth = recover(stats.treeHealth,
                plugin.getConfig().getDouble("ecosystem.tree-recovery-per-hour", 10.0), hours);
        stats.wildlifeHealth = recover(stats.wildlifeHealth,
                plugin.getConfig().getDouble("ecosystem.wildlife-recovery-per-hour", 10.0), hours);
        stats.pollutionHealth = recover(stats.pollutionHealth,
                plugin.getConfig().getDouble("ecosystem.pollution-recovery-per-hour", 0.0), hours);
        stats.ecosystemUpdatedAt = now;
        return stats.treeHealth > oldTreeHealth || stats.wildlifeHealth > oldWildlifeHealth
                || stats.pollutionHealth > oldPollutionHealth;
    }

    private double recover(double health, double pointsPerHour, double hours) {
        return adjust(health, Math.max(0.0, pointsPerHour) * hours);
    }

    private double adjust(double health, double change) {
        return Math.max(0.0, Math.min(100.0, health + change));
    }

    private double wildlifeLossPerKill() {
        return Math.max(0.0, plugin.getConfig().getDouble("ecosystem.wildlife-loss-per-kill", 5.0));
    }

    public Map<String, RegionStats> snapshot() {
        Map<String, RegionStats> copy = new HashMap<>();
        totals.forEach((k,v) -> copy.put(k, v.copy()));
        pending.forEach((k,v) -> copy.compute(k, (key, old) -> { if (old == null) return v.copy(); old.add(v); return old; }));
        return copy;
    }

    public void flush() {
        Map<String, RegionStats> batch = new HashMap<>();
        pending.forEach((key, value) -> { if (pending.remove(key, value)) batch.put(key, value.copy()); });
        if (!batch.isEmpty()) {
            batch.forEach((key, value) -> totals.compute(key, (k, old) -> { if (old == null) return value.copy(); old.add(value); return old; }));
            database.save(batch);
        }
    }

    public void flushAndWait() {
        flush();
        // Database worker is shut down only after queued writes have been allowed to complete.
    }

    public enum Activity {
        BLOCK_BREAK, BLOCK_PLACE, ENTITY_KILL, CROP_HARVEST,
        TREE_CUT, SAPLING_PLANT, WILDLIFE_KILL, WILDLIFE_BIRTH, ORE_MINE, POLLUTION_CLEANUP
    }
}