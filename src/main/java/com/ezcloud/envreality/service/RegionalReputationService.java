package com.ezcloud.envreality.service;

import com.ezcloud.envreality.EnvRealityPlugin;
import com.ezcloud.envreality.data.RealityDatabase;
import com.ezcloud.envreality.data.RegionalReputation;
import org.bukkit.entity.Player;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

public final class RegionalReputationService {
    private final EnvRealityPlugin plugin;
    private final RealityDatabase database;
    private final Map<ReputationKey, Integer> scores = new HashMap<>();

    public RegionalReputationService(EnvRealityPlugin plugin, RealityDatabase database) {
        this.plugin = plugin;
        this.database = database;
        for (RegionalReputation reputation : database.loadReputation().values()) {
            scores.put(new ReputationKey(reputation.playerId(), reputation.regionKey()), reputation.score());
        }
    }

    public int score(UUID playerId, String regionKey) {
        return scores.getOrDefault(new ReputationKey(playerId, regionKey), 0);
    }

    public int score(Player player, String regionKey) {
        return score(player.getUniqueId(), regionKey);
    }

    public boolean enabled() {
        return plugin.getConfig().getBoolean("reputation.enabled", true);
    }

    public void rewardRestoration(UUID playerId, String regionKey, String settingPath) {
        if (!enabled()) return;
        int amount = Math.max(0, plugin.getConfig().getInt(settingPath, 0));
        adjust(playerId, regionKey, amount);
    }

    public void penalizeHarmfulAction(UUID playerId, String regionKey, String settingPath) {
        if (!enabled() || !plugin.getConfig().getBoolean("reputation.harmful.enabled", false)) return;
        int amount = Math.min(0, plugin.getConfig().getInt(settingPath, 0));
        adjust(playerId, regionKey, amount);
    }

    public Level level(int score) {
        int highThreshold = plugin.getConfig().getInt("villagers.dialogue.reputation.high-threshold", 25);
        int lowThreshold = plugin.getConfig().getInt("villagers.dialogue.reputation.low-threshold", -10);
        if (score >= highThreshold) return Level.HIGH;
        if (score <= lowThreshold) return Level.LOW;
        return Level.NEUTRAL;
    }

    public String label(int score) {
        return switch (level(score)) {
            case HIGH -> "Respected";
            case NEUTRAL -> "Neutral";
            case LOW -> "Distrusted";
        };
    }

    private void adjust(UUID playerId, String regionKey, int delta) {
        if (delta == 0) return;
        ReputationKey key = new ReputationKey(playerId, regionKey);
        int current = scores.getOrDefault(key, 0);
        int configuredMinimum = plugin.getConfig().getInt("reputation.minimum-score", -100);
        int configuredMaximum = plugin.getConfig().getInt("reputation.maximum-score", 100);
        int minimum = Math.min(configuredMinimum, configuredMaximum);
        int maximum = Math.max(configuredMinimum, configuredMaximum);
        int next = (int) Math.max(minimum, Math.min(maximum, (long) current + delta));
        if (next == current) return;
        scores.put(key, next);
        database.saveReputation(new RegionalReputation(playerId, regionKey, next));
    }

    public enum Level {
        HIGH, NEUTRAL, LOW
    }

    private record ReputationKey(UUID playerId, String regionKey) {
    }
}
