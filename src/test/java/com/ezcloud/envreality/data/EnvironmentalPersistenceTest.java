package com.ezcloud.envreality.data;

import com.ezcloud.envreality.EnvRealityPlugin;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.sql.DriverManager;
import java.sql.Statement;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class EnvironmentalPersistenceTest {
    @TempDir
    Path dataFolder;

    @Test
    void shippedConfigurationParsesWithExpectedEnvironmentalDefaults() {
        FileConfiguration config = YamlConfiguration.loadConfiguration(
                Path.of("src", "main", "resources", "config.yml").toFile());
        assertEquals(40, config.getInt("environmental-challenges.village-detection.interval-ticks"));
        assertEquals(5, config.getInt("environmental-challenges.tasks.cleanup.target"));
        assertEquals(3, config.getMapList("environmental-challenges.rewards").size());
    }

    @Test
    void taskCompletionRewardAndAreasSurviveRestartAndRewardIsClaimedOnce() throws Exception {
        EnvRealityPlugin plugin = mock(EnvRealityPlugin.class);
        when(plugin.getDataFolder()).thenReturn(dataFolder.toFile());
        when(plugin.getConfig()).thenReturn(mock(FileConfiguration.class));
        UUID playerId = UUID.randomUUID();
        String areaKey = "world|2|-1";

        RealityDatabase firstBoot = new RealityDatabase(plugin);
        firstBoot.open();
        firstBoot.saveVillageArea(areaKey);
        firstBoot.saveEnvironmentalHome(playerId, areaKey);
        assertTrue(firstBoot.completeEnvironmentalTask(
                areaKey, playerId, "replant", 5, "BREAD", 3).get(5, TimeUnit.SECONDS));
        assertEquals(1, firstBoot.claimEnvironmentalRewards(playerId).get(5, TimeUnit.SECONDS).size());
        assertTrue(firstBoot.claimEnvironmentalRewards(playerId).get(5, TimeUnit.SECONDS).isEmpty());
        firstBoot.close();

        RealityDatabase afterRestart = new RealityDatabase(plugin);
        afterRestart.open();
        assertTrue(afterRestart.loadVillageAreas().contains(areaKey));
        assertEquals(areaKey, afterRestart.loadEnvironmentalHomes().get(playerId));
        RealityDatabase.StoredTaskProgress progress = afterRestart.loadEnvironmentalTaskProgress().values()
                .stream().filter(task -> task.playerId().equals(playerId)).findFirst().orElseThrow();
        assertEquals(5, progress.progress());
        assertTrue(progress.completed());
        assertTrue(afterRestart.claimEnvironmentalRewards(playerId).get(5, TimeUnit.SECONDS).isEmpty());
        afterRestart.close();
    }

    @Test
    void legacyRegionSchemaMigratesAdditivelyAndPreservesRecordedHealthInputs() throws Exception {
        EnvRealityPlugin plugin = mock(EnvRealityPlugin.class);
        FileConfiguration config = mock(FileConfiguration.class);
        when(plugin.getDataFolder()).thenReturn(dataFolder.toFile());
        when(plugin.getConfig()).thenReturn(config);
        when(config.getDouble("ecosystem.tree-loss-per-log", 2.0)).thenReturn(2.0);
        when(config.getDouble("ecosystem.tree-gain-per-sapling", 5.0)).thenReturn(5.0);
        when(config.getDouble("ecosystem.wildlife-loss-per-kill", 5.0)).thenReturn(5.0);
        try (var connection = DriverManager.getConnection(
                "jdbc:sqlite:" + dataFolder.resolve("env-reality.db").toAbsolutePath());
             Statement statement = connection.createStatement()) {
            statement.executeUpdate("CREATE TABLE regions (region_key TEXT PRIMARY KEY, broken INTEGER NOT NULL DEFAULT 0, " +
                    "placed INTEGER NOT NULL DEFAULT 0, killed INTEGER NOT NULL DEFAULT 0, harvested INTEGER NOT NULL DEFAULT 0, " +
                    "trees_cut INTEGER NOT NULL DEFAULT 0, saplings_planted INTEGER NOT NULL DEFAULT 0, " +
                    "wildlife_killed INTEGER NOT NULL DEFAULT 0, wildlife_born INTEGER NOT NULL DEFAULT 0, ores_mined INTEGER NOT NULL DEFAULT 0)");
            statement.executeUpdate("INSERT INTO regions(region_key,trees_cut,saplings_planted,wildlife_killed) " +
                    "VALUES('world|0|0',3,1,2)");
        }

        RealityDatabase database = new RealityDatabase(plugin);
        database.open();
        RegionStats stats = database.loadAll().get("world|0|0");
        assertNotNull(stats);
        assertEquals(99.0, stats.treeHealth, 0.001);
        assertEquals(90.0, stats.wildlifeHealth, 0.001);
        assertEquals(100.0, stats.pollutionHealth, 0.001);
        database.close();
    }
}
