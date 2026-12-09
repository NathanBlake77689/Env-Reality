package com.ezcloud.envreality;

import com.ezcloud.envreality.command.EnvRealityCommand;
import com.ezcloud.envreality.data.RealityDatabase;
import com.ezcloud.envreality.listener.ActivityListener;
import com.ezcloud.envreality.listener.VillagerReactionListener;
import com.ezcloud.envreality.service.RegionService;
import com.ezcloud.envreality.service.MissionService;
import com.ezcloud.envreality.service.RegionalReputationService;
import com.ezcloud.envreality.service.ChallengeService;
import com.ezcloud.envreality.service.EnvironmentalChallengeService;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import org.bukkit.command.PluginCommand;
import org.bukkit.plugin.java.JavaPlugin;

public final class EnvRealityPlugin extends JavaPlugin {
    private static final LegacyComponentSerializer LEGACY_COLORS = LegacyComponentSerializer.legacyAmpersand();
    private RealityDatabase database;
    private RegionService regions;
    private MissionService missions;
    private RegionalReputationService reputation;
    private ChallengeService challenges;
    private EnvironmentalChallengeService environmentalChallenges;

    @Override
    public void onEnable() {
        PluginCommand command = getCommand("envreality");
        if (command == null) {
            getLogger().severe("Command envreality is missing from plugin.yml; disabling plugin.");
            getServer().getPluginManager().disablePlugin(this);
            return;
        }

        saveDefaultConfig();
        getConfig().options().copyDefaults(true);
        saveConfig();
        database = new RealityDatabase(this);
        database.open();
        regions = new RegionService(this, database);
        reputation = new RegionalReputationService(this, database);
        challenges = new ChallengeService(this, database, regions);
        environmentalChallenges = new EnvironmentalChallengeService(this, database, regions);
        missions = new MissionService(this, regions, database, reputation);
        getServer().getPluginManager().registerEvents(
                new ActivityListener(this, regions, missions, reputation, challenges, environmentalChallenges), this);
        getServer().getPluginManager().registerEvents(
                new VillagerReactionListener(this, regions, reputation, missions), this);

        EnvRealityCommand handler = new EnvRealityCommand(
                this, regions, missions, reputation, challenges, environmentalChallenges);
        command.setExecutor(handler);
        command.setTabCompleter(handler);

        long ticks = Math.max(10L, getConfig().getLong("autosave-seconds", 60L)) * 20L;
        getServer().getScheduler().runTaskTimer(this, regions::flush, ticks, ticks);
        getServer().getScheduler().runTaskTimer(this, challenges::tick, 20L, 20L);
        long environmentTicks = Math.max(20L, Math.min(1200L,
                getConfig().getLong("environmental-challenges.village-detection.interval-ticks", 40L)));
        getServer().getScheduler().runTaskTimer(this, environmentalChallenges::tick,
                environmentTicks, environmentTicks);
        getLogger().info("Env Reality 1.0.0 enabled. Java + Geyser Bedrock clients share the same server-side plugin.");
    }

    @Override
    public void onDisable() {
        if (regions != null) regions.flushAndWait();
        if (database != null) database.close();
    }

    public String color(String text) { return LEGACY_COLORS.serialize(LEGACY_COLORS.deserialize(text)); }
    public String prefix() { return color(getConfig().getString("messages.prefix", "&8[&aEnv Reality&8] ")); }
    public Component message(String text) { return LEGACY_COLORS.deserialize(text); }
    public Component prefixedMessage(String text) {
        return message(getConfig().getString("messages.prefix", "&8[&aEnv Reality&8] ") + text);
    }
}