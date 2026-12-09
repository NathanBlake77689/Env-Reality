package com.ezcloud.envreality.service;

import com.ezcloud.envreality.EnvRealityPlugin;
import com.ezcloud.envreality.data.EcosystemMetrics;
import com.ezcloud.envreality.data.RealityDatabase;
import com.ezcloud.envreality.listener.ActivityListener;
import org.bukkit.Bukkit;
import org.bukkit.World;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.entity.Villager;
import org.bukkit.event.EventHandler;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.entity.EntityBreedEvent;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class EnvironmentalChallengeServiceTest {
    @Test
    void loadedVillagerDetectionNotifiesOncePerAreaEntry() {
        EnvRealityPlugin plugin = mock(EnvRealityPlugin.class);
        FileConfiguration config = mock(FileConfiguration.class);
        when(plugin.getConfig()).thenReturn(config);
        when(plugin.message(anyString())).thenAnswer(call ->
                net.kyori.adventure.text.Component.text(call.getArgument(0, String.class)));
        when(config.getBoolean(anyString(), anyBoolean())).thenAnswer(call -> call.getArgument(1));
        when(config.getInt(anyString(), anyInt())).thenAnswer(call -> call.getArgument(1));
        when(config.getLong(anyString(), anyLong())).thenAnswer(call -> call.getArgument(1));
        when(config.getString(anyString(), anyString())).thenAnswer(call -> call.getArgument(1));
        RealityDatabase database = mock(RealityDatabase.class);
        when(database.loadVillageAreas()).thenReturn(new java.util.HashSet<>());
        when(database.loadEnvironmentalHomes()).thenReturn(new java.util.HashMap<>());
        when(database.loadEnvironmentalTaskProgress()).thenReturn(Map.of());
        when(database.loadEnvironmentalNotices()).thenReturn(new java.util.HashMap<>());
        RegionService regions = mock(RegionService.class);
        Player player = mock(Player.class);
        Villager villager = mock(Villager.class);
        World world = mock(World.class);
        var location = mock(org.bukkit.Location.class);
        when(player.getUniqueId()).thenReturn(UUID.randomUUID());
        when(player.getLocation()).thenReturn(location);
        when(player.getNearbyEntities(24, 24, 24)).thenReturn(List.of(villager));
        when(location.getBlockX()).thenReturn(0);
        when(location.getBlockZ()).thenReturn(0);
        when(location.getWorld()).thenReturn(world);
        when(world.getName()).thenReturn("world");
        when(regions.key(location)).thenReturn("world|0|0");
        AtomicReference<EcosystemMetrics> condition = new AtomicReference<>(
                new EcosystemMetrics(100, 100, 100, EcosystemMetrics.Condition.HEALTHY));
        when(regions.ecosystemForKey("world|0|0")).thenAnswer(call -> condition.get());
        EnvironmentalChallengeService service = new EnvironmentalChallengeService(plugin, database, regions);

        try (MockedStatic<Bukkit> bukkit = mockStatic(Bukkit.class)) {
            bukkit.when(Bukkit::getOnlinePlayers).thenReturn(Set.of(player));
            service.tick();
            service.tick();
            condition.set(new EcosystemMetrics(40, 40, 100, EcosystemMetrics.Condition.STRESSED));
            service.tick();
        }

        verify(player, times(1)).sendActionBar(any(net.kyori.adventure.text.Component.class));
        verify(database, times(1)).saveVillageArea("world|0|0");
        verify(database, times(1)).saveEnvironmentalNotice(eq(player.getUniqueId()), anyString(), anyLong());
    }

    @Test
    void restorationListenersDeclareCancelledEventsIgnored() throws Exception {
        assertTrue(ignoreCancelled(BlockBreakEvent.class));
        assertTrue(ignoreCancelled(BlockPlaceEvent.class));
        assertTrue(ignoreCancelled(EntityBreedEvent.class));
    }

    @Test
    void randomRewardSelectionUsesRelativeWeights() {
        assertEquals(0, EnvironmentalChallengeService.weightedIndex(List.of(1.0, 3.0), 0.5));
        assertEquals(1, EnvironmentalChallengeService.weightedIndex(List.of(1.0, 3.0), 1.5));
        assertEquals(1, EnvironmentalChallengeService.weightedIndex(List.of(1.0, 3.0), 3.9));
    }

    private boolean ignoreCancelled(Class<?> eventType) throws NoSuchMethodException {
        return ActivityListener.class.getMethod(
                eventType == BlockBreakEvent.class ? "onBreak"
                        : eventType == BlockPlaceEvent.class ? "onPlace" : "onAnimalBreed",
                eventType).getAnnotation(EventHandler.class).ignoreCancelled();
    }

    @Test
    void taskProgressIsIncrementalAndOnlyCountsSuccessfulActions() {
        EnvRealityPlugin plugin = mock(EnvRealityPlugin.class);
        FileConfiguration config = mock(FileConfiguration.class);
        when(plugin.getConfig()).thenReturn(config);
        when(config.getBoolean(anyString(), anyBoolean())).thenAnswer(call -> call.getArgument(1));
        when(config.getInt(anyString(), anyInt())).thenAnswer(call -> call.getArgument(1));
        when(config.getString(anyString(), anyString())).thenAnswer(call -> call.getArgument(1));
        when(config.isConfigurationSection("environmental-challenges.tasks.replant")).thenReturn(true);
        when(config.getInt("environmental-challenges.tasks.replant.target", 0)).thenReturn(3);
        when(config.getString(eq("environmental-challenges.tasks.replant.name"), anyString()))
                .thenReturn("Replant");
        when(config.getString(eq("environmental-challenges.tasks.replant.description"), anyString()))
                .thenReturn("Plant two saplings.");
        RealityDatabase database = mock(RealityDatabase.class);
        when(database.loadVillageAreas()).thenReturn(new java.util.HashSet<>());
        when(database.loadEnvironmentalHomes()).thenReturn(new java.util.HashMap<>());
        when(database.loadEnvironmentalTaskProgress()).thenReturn(Map.of());
        when(database.loadEnvironmentalNotices()).thenReturn(Map.of());
        RegionService regions = mock(RegionService.class);
        Player player = mock(Player.class);
        var location = mock(org.bukkit.Location.class);
        when(player.getUniqueId()).thenReturn(UUID.randomUUID());
        when(player.getLocation()).thenReturn(location);
        when(regions.key(location)).thenReturn("world|0|0");
        EnvironmentalChallengeService service = new EnvironmentalChallengeService(plugin, database, regions);
        assertEquals("world|0|0", service.homeSet(player));

        EcosystemMetrics stressed = new EcosystemMetrics(
                20, 100, 100, EcosystemMetrics.Condition.STRESSED);
        service.recordSapling(player, location, stressed);
        service.recordSapling(player, location, stressed);

        verify(database).saveEnvironmentalTaskProgress("world|0|0", player.getUniqueId(), "replant", 1);
        verify(database).saveEnvironmentalTaskProgress("world|0|0", player.getUniqueId(), "replant", 2);
        verify(database, never()).completeEnvironmentalTask(
                anyString(), any(), anyString(), anyInt(), anyString(), anyInt());
    }
}
