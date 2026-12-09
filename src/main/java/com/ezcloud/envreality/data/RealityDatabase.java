package com.ezcloud.envreality.data;

import com.ezcloud.envreality.EnvRealityPlugin;
import java.io.File;
import java.sql.*;
import java.util.*;
import java.util.concurrent.*;

public final class RealityDatabase {
    private final EnvRealityPlugin plugin;
    private final ExecutorService worker = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "EnvReality-SQLite"); t.setDaemon(true); return t;
    });
    private Connection connection;

    public RealityDatabase(EnvRealityPlugin plugin) { this.plugin = plugin; }

    public void open() {
        try {
            File dir = plugin.getDataFolder();
            if (!dir.exists() && !dir.mkdirs()) throw new IllegalStateException("Cannot create plugin folder");
            connection = DriverManager.getConnection("jdbc:sqlite:" + new File(dir, "env-reality.db").getAbsolutePath());
            connection.setAutoCommit(false);
            try {
                int schemaVersion;
                try (Statement statement = connection.createStatement();
                     ResultSet rs = statement.executeQuery("PRAGMA user_version")) {
                    schemaVersion = rs.next() ? rs.getInt(1) : 0;
                }
                if (schemaVersion > 1) {
                    throw new SQLException("Database schema version " + schemaVersion
                            + " is newer than this plugin supports (1).");
                }
                try (Statement statement = connection.createStatement()) {
                statement.executeUpdate("CREATE TABLE IF NOT EXISTS regions (region_key TEXT PRIMARY KEY, broken INTEGER NOT NULL DEFAULT 0, placed INTEGER NOT NULL DEFAULT 0, killed INTEGER NOT NULL DEFAULT 0, harvested INTEGER NOT NULL DEFAULT 0, trees_cut INTEGER NOT NULL DEFAULT 0, saplings_planted INTEGER NOT NULL DEFAULT 0, wildlife_killed INTEGER NOT NULL DEFAULT 0, wildlife_born INTEGER NOT NULL DEFAULT 0, ores_mined INTEGER NOT NULL DEFAULT 0, tree_health REAL NOT NULL DEFAULT 100, wildlife_health REAL NOT NULL DEFAULT 100, ecosystem_updated_at INTEGER NOT NULL DEFAULT 0)");
                statement.executeUpdate("CREATE TABLE IF NOT EXISTS mission_progress (player_uuid TEXT NOT NULL, mission_id TEXT NOT NULL, progress INTEGER NOT NULL DEFAULT 0, restoration_actions INTEGER NOT NULL DEFAULT 0, active INTEGER NOT NULL DEFAULT 0, completions INTEGER NOT NULL DEFAULT 0, scope_value TEXT NOT NULL DEFAULT '', baseline_tree_health INTEGER NOT NULL DEFAULT 100, started_at INTEGER NOT NULL DEFAULT 0, PRIMARY KEY(player_uuid, mission_id))");
                statement.executeUpdate("CREATE TABLE IF NOT EXISTS regional_reputation (player_uuid TEXT NOT NULL, region_key TEXT NOT NULL, score INTEGER NOT NULL DEFAULT 0, PRIMARY KEY(player_uuid, region_key))");
                statement.executeUpdate("CREATE TABLE IF NOT EXISTS challenge_runs (run_id TEXT PRIMARY KEY, definition_id TEXT NOT NULL, type TEXT NOT NULL, goal INTEGER NOT NULL, progress INTEGER NOT NULL DEFAULT 0, started_at INTEGER NOT NULL, ends_at INTEGER NOT NULL, reward_command TEXT NOT NULL DEFAULT '', status TEXT NOT NULL)");
                statement.executeUpdate("CREATE TABLE IF NOT EXISTS challenge_contributions (run_id TEXT NOT NULL, player_uuid TEXT NOT NULL, player_name TEXT NOT NULL DEFAULT '', contribution INTEGER NOT NULL DEFAULT 0, PRIMARY KEY(run_id, player_uuid))");
                statement.executeUpdate("CREATE TABLE IF NOT EXISTS challenge_regions (run_id TEXT NOT NULL, region_key TEXT NOT NULL, restored INTEGER NOT NULL DEFAULT 0, PRIMARY KEY(run_id, region_key))");
                statement.executeUpdate("CREATE TABLE IF NOT EXISTS challenge_participants (run_id TEXT NOT NULL, player_uuid TEXT NOT NULL, region_key TEXT NOT NULL, reward_claimed INTEGER NOT NULL DEFAULT 0, PRIMARY KEY(run_id, player_uuid))");
                statement.executeUpdate("CREATE TABLE IF NOT EXISTS tracked_areas (area_key TEXT NOT NULL, area_type TEXT NOT NULL, owner_uuid TEXT NOT NULL DEFAULT '', first_seen INTEGER NOT NULL, PRIMARY KEY(area_key, area_type, owner_uuid))");
                statement.executeUpdate("CREATE TABLE IF NOT EXISTS environmental_task_progress (area_key TEXT NOT NULL, player_uuid TEXT NOT NULL, task_id TEXT NOT NULL, progress INTEGER NOT NULL DEFAULT 0, completed INTEGER NOT NULL DEFAULT 0, updated_at INTEGER NOT NULL, PRIMARY KEY(area_key, player_uuid, task_id))");
                statement.executeUpdate("CREATE TABLE IF NOT EXISTS environmental_notices (player_uuid TEXT PRIMARY KEY, signature TEXT NOT NULL, last_notice_at INTEGER NOT NULL)");
                statement.executeUpdate("CREATE TABLE IF NOT EXISTS environmental_reward_claims (claim_id TEXT PRIMARY KEY, area_key TEXT NOT NULL, player_uuid TEXT NOT NULL, task_id TEXT NOT NULL, material TEXT NOT NULL, amount INTEGER NOT NULL, claimed INTEGER NOT NULL DEFAULT 0, created_at INTEGER NOT NULL, UNIQUE(area_key, player_uuid, task_id))");
                }
                addColumnIfMissing("challenge_runs", "region_health_target", "INTEGER NOT NULL DEFAULT 80");
                addColumnIfMissing("challenge_contributions", "player_name", "TEXT NOT NULL DEFAULT ''");
                addColumnIfMissing("mission_progress", "restoration_actions", "INTEGER NOT NULL DEFAULT 0");
                addColumnIfMissing("trees_cut");
                addColumnIfMissing("saplings_planted");
                addColumnIfMissing("wildlife_killed");
                addColumnIfMissing("wildlife_born");
                addColumnIfMissing("ores_mined");
                boolean treeHealthAdded = addColumnIfMissing("tree_health", "REAL NOT NULL DEFAULT 100");
                boolean wildlifeHealthAdded = addColumnIfMissing("wildlife_health", "REAL NOT NULL DEFAULT 100");
                boolean updatedAtAdded = addColumnIfMissing("ecosystem_updated_at", "INTEGER NOT NULL DEFAULT 0");
                addColumnIfMissing("pollution_cleaned", "INTEGER NOT NULL DEFAULT 0");
                addColumnIfMissing("pollution_health", "REAL NOT NULL DEFAULT 100");
                if (treeHealthAdded || wildlifeHealthAdded) {
                    initializeMigratedHealth();
                } else if (updatedAtAdded) {
                    try (PreparedStatement ps = connection.prepareStatement(
                            "UPDATE regions SET ecosystem_updated_at = ? WHERE ecosystem_updated_at = 0")) {
                        ps.setLong(1, System.currentTimeMillis());
                        ps.executeUpdate();
                    }
                }
                try (Statement statement = connection.createStatement()) {
                    statement.execute("PRAGMA user_version = 1");
                }
                connection.commit();
            } catch (Exception e) {
                connection.rollback();
                throw e;
            } finally {
                connection.setAutoCommit(true);
            }
        } catch (Exception e) {
            throw new IllegalStateException("Could not initialize Env Reality database", e);
        }
    }

    private boolean addColumnIfMissing(String column) throws SQLException {
        return addColumnIfMissing("regions", column, "INTEGER NOT NULL DEFAULT 0");
    }

    private boolean addColumnIfMissing(String column, String definition) throws SQLException {
        return addColumnIfMissing("regions", column, definition);
    }

    private boolean addColumnIfMissing(String table, String column, String definition) throws SQLException {
        boolean exists = false;
        try (Statement statement = connection.createStatement();
             ResultSet rs = statement.executeQuery("PRAGMA table_info(" + table + ")")) {
            while (rs.next()) {
                if (column.equalsIgnoreCase(rs.getString("name"))) {
                    exists = true;
                    break;
                }
            }
        }
        if (!exists) {
            try (Statement statement = connection.createStatement()) {
                statement.executeUpdate("ALTER TABLE " + table + " ADD COLUMN " + column + " " + definition);
            }
            return true;
        }
        return false;
    }

    private void initializeMigratedHealth() throws SQLException {
        String sql = "UPDATE regions SET tree_health = MAX(0, MIN(100, 100 - trees_cut * ? + saplings_planted * ?)), " +
                "wildlife_health = MAX(0, MIN(100, 100 - wildlife_killed * ?)), ecosystem_updated_at = ?";
        try (PreparedStatement ps = connection.prepareStatement(sql)) {
            ps.setDouble(1, Math.max(0.0, plugin.getConfig().getDouble("ecosystem.tree-loss-per-log", 2.0)));
            ps.setDouble(2, Math.max(0.0, plugin.getConfig().getDouble("ecosystem.tree-gain-per-sapling", 5.0)));
            ps.setDouble(3, Math.max(0.0, plugin.getConfig().getDouble("ecosystem.wildlife-loss-per-kill", 5.0)));
            ps.setLong(4, System.currentTimeMillis());
            ps.executeUpdate();
        }
    }

    public Map<String, RegionStats> loadAll() {
        Map<String, RegionStats> result = new HashMap<>();
        try (Statement statement = connection.createStatement();
             ResultSet rs = statement.executeQuery("SELECT region_key, broken, placed, killed, harvested, trees_cut, saplings_planted, wildlife_killed, wildlife_born, ores_mined, pollution_cleaned, tree_health, wildlife_health, pollution_health, ecosystem_updated_at FROM regions")) {
            while (rs.next()) {
                RegionStats stats = new RegionStats();
                stats.blocksBroken = rs.getLong("broken"); stats.blocksPlaced = rs.getLong("placed");
                stats.entitiesKilled = rs.getLong("killed"); stats.cropsHarvested = rs.getLong("harvested");
                stats.treesCut = rs.getLong("trees_cut"); stats.saplingsPlanted = rs.getLong("saplings_planted");
                stats.wildlifeKilled = rs.getLong("wildlife_killed"); stats.wildlifeBorn = rs.getLong("wildlife_born");
                stats.oresMined = rs.getLong("ores_mined");
                stats.pollutionCleaned = rs.getLong("pollution_cleaned");
                stats.treeHealth = rs.getDouble("tree_health"); stats.wildlifeHealth = rs.getDouble("wildlife_health");
                stats.pollutionHealth = rs.getDouble("pollution_health");
                stats.ecosystemUpdatedAt = rs.getLong("ecosystem_updated_at");
                result.put(rs.getString("region_key"), stats);
            }
        } catch (SQLException e) { plugin.getLogger().severe("Could not load region data: " + e.getMessage()); }
        return result;
    }

    public Map<String, MissionProgress> loadMissionProgress() {
        Map<String, MissionProgress> result = new HashMap<>();
        try (Statement statement = connection.createStatement();
             ResultSet rs = statement.executeQuery("SELECT player_uuid, mission_id, progress, restoration_actions, active, completions, scope_value, baseline_tree_health, started_at FROM mission_progress")) {
            while (rs.next()) {
                UUID playerId = UUID.fromString(rs.getString("player_uuid"));
                MissionProgress progress = new MissionProgress(
                        playerId,
                        rs.getString("mission_id"),
                        rs.getInt("progress"),
                        rs.getInt("restoration_actions"),
                        rs.getBoolean("active"),
                        rs.getInt("completions"),
                        rs.getString("scope_value"),
                        rs.getInt("baseline_tree_health"),
                        rs.getLong("started_at"));
                result.put(missionKey(playerId, progress.missionId()), progress);
            }
        } catch (SQLException | IllegalArgumentException e) {
            plugin.getLogger().severe("Could not load mission progress: " + e.getMessage());
        }
        return result;
    }

    public void saveMissionProgress(MissionProgress progress) {
        worker.execute(() -> {
            String sql = "INSERT INTO mission_progress(player_uuid,mission_id,progress,restoration_actions,active,completions,scope_value,baseline_tree_health,started_at) VALUES(?,?,?,?,?,?,?,?,?) " +
                    "ON CONFLICT(player_uuid,mission_id) DO UPDATE SET progress=excluded.progress, restoration_actions=excluded.restoration_actions, active=excluded.active, completions=excluded.completions, scope_value=excluded.scope_value, baseline_tree_health=excluded.baseline_tree_health, started_at=excluded.started_at";
            try (PreparedStatement ps = connection.prepareStatement(sql)) {
                ps.setString(1, progress.playerId().toString());
                ps.setString(2, progress.missionId());
                ps.setInt(3, progress.progress());
                ps.setInt(4, progress.restorationActions());
                ps.setBoolean(5, progress.active());
                ps.setInt(6, progress.completions());
                ps.setString(7, progress.scopeValue());
                ps.setInt(8, progress.baselineTreeHealth());
                ps.setLong(9, progress.startedAt());
                ps.executeUpdate();
            } catch (SQLException e) {
                plugin.getLogger().severe("Could not save mission progress: " + e.getMessage());
            }
        });
    }

    public Map<String, RegionalReputation> loadReputation() {
        Map<String, RegionalReputation> result = new HashMap<>();
        try (Statement statement = connection.createStatement();
             ResultSet rs = statement.executeQuery("SELECT player_uuid, region_key, score FROM regional_reputation")) {
            while (rs.next()) {
                UUID playerId = UUID.fromString(rs.getString("player_uuid"));
                RegionalReputation reputation = new RegionalReputation(
                        playerId, rs.getString("region_key"), rs.getInt("score"));
                result.put(reputationKey(playerId, reputation.regionKey()), reputation);
            }
        } catch (SQLException | IllegalArgumentException e) {
            plugin.getLogger().severe("Could not load regional reputation: " + e.getMessage());
        }
        return result;
    }

    public void saveReputation(RegionalReputation reputation) {
        worker.execute(() -> {
            String sql = "INSERT INTO regional_reputation(player_uuid,region_key,score) VALUES(?,?,?) " +
                    "ON CONFLICT(player_uuid,region_key) DO UPDATE SET score=excluded.score";
            try (PreparedStatement ps = connection.prepareStatement(sql)) {
                ps.setString(1, reputation.playerId().toString());
                ps.setString(2, reputation.regionKey());
                ps.setInt(3, reputation.score());
                ps.executeUpdate();
            } catch (SQLException e) {
                plugin.getLogger().severe("Could not save regional reputation: " + e.getMessage());
            }
        });
    }

    public ServerChallenge loadLatestChallenge() {
        String sql = "SELECT run_id, definition_id, type, goal, region_health_target, progress, started_at, ends_at, reward_command, status " +
                "FROM challenge_runs ORDER BY started_at DESC LIMIT 1";
        try (Statement statement = connection.createStatement();
             ResultSet rs = statement.executeQuery(sql)) {
            if (rs.next()) {
                return new ServerChallenge(
                        rs.getString("run_id"), rs.getString("definition_id"), rs.getString("type"),
                        rs.getInt("goal"), rs.getInt("region_health_target"), rs.getInt("progress"), rs.getLong("started_at"),
                        rs.getLong("ends_at"), rs.getString("reward_command"),
                        ServerChallenge.Status.valueOf(rs.getString("status")));
            }
        } catch (SQLException | IllegalArgumentException e) {
            plugin.getLogger().severe("Could not load active challenge: " + e.getMessage());
        }
        return null;
    }

    public void saveChallenge(ServerChallenge challenge) {
        worker.execute(() -> {
            String sql = "INSERT INTO challenge_runs(run_id,definition_id,type,goal,region_health_target,progress,started_at,ends_at,reward_command,status) " +
                    "VALUES(?,?,?,?,?,?,?,?,?,?) ON CONFLICT(run_id) DO UPDATE SET progress=excluded.progress,status=excluded.status";
            try (PreparedStatement ps = connection.prepareStatement(sql)) {
                ps.setString(1, challenge.runId());
                ps.setString(2, challenge.definitionId());
                ps.setString(3, challenge.type());
                ps.setInt(4, challenge.goal());
                ps.setInt(5, challenge.regionHealthTarget());
                ps.setInt(6, challenge.progress());
                ps.setLong(7, challenge.startedAt());
                ps.setLong(8, challenge.endsAt());
                ps.setString(9, challenge.rewardCommand());
                ps.setString(10, challenge.status().name());
                ps.executeUpdate();
            } catch (SQLException e) {
                plugin.getLogger().severe("Could not save server challenge: " + e.getMessage());
            }
        });
    }

    public void saveChallengeParticipant(String runId, UUID playerId, String regionKey) {
        worker.execute(() -> {
            String sql = "INSERT INTO challenge_participants(run_id,player_uuid,region_key) VALUES(?,?,?) " +
                    "ON CONFLICT(run_id,player_uuid) DO NOTHING";
            try (PreparedStatement ps = connection.prepareStatement(sql)) {
                ps.setString(1, runId);
                ps.setString(2, playerId.toString());
                ps.setString(3, regionKey);
                ps.executeUpdate();
            } catch (SQLException e) {
                plugin.getLogger().severe("Could not save challenge participant: " + e.getMessage());
            }
        });
    }

    public Map<UUID, String> loadChallengeParticipants(String runId) {
        Map<UUID, String> result = new HashMap<>();
        try (PreparedStatement ps = connection.prepareStatement(
                "SELECT player_uuid,region_key FROM challenge_participants WHERE run_id = ?")) {
            ps.setString(1, runId);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    result.put(UUID.fromString(rs.getString("player_uuid")), rs.getString("region_key"));
                }
            }
        } catch (SQLException | IllegalArgumentException e) {
            plugin.getLogger().severe("Could not load challenge participants: " + e.getMessage());
        }
        return result;
    }

    public Map<UUID, List<String>> loadUnclaimedChallengeRewards() {
        Map<UUID, List<String>> result = new HashMap<>();
        String sql = "SELECT p.player_uuid,p.run_id FROM challenge_participants p " +
                "JOIN challenge_runs r ON r.run_id = p.run_id " +
                "JOIN challenge_contributions c ON c.run_id = p.run_id AND c.player_uuid = p.player_uuid " +
                "WHERE p.reward_claimed = 0 AND c.contribution > 0 AND r.status = 'COMPLETED'";
        try (Statement statement = connection.createStatement();
             ResultSet rs = statement.executeQuery(sql)) {
            while (rs.next()) {
                UUID playerId = UUID.fromString(rs.getString("player_uuid"));
                result.computeIfAbsent(playerId, ignored -> new ArrayList<>()).add(rs.getString("run_id"));
            }
        } catch (SQLException | IllegalArgumentException e) {
            plugin.getLogger().severe("Could not load pending challenge rewards: " + e.getMessage());
        }
        return result;
    }

    public void markChallengeRewardClaimed(String runId, UUID playerId) {
        worker.execute(() -> {
            try (PreparedStatement ps = connection.prepareStatement(
                    "UPDATE challenge_participants SET reward_claimed = 1 WHERE run_id = ? AND player_uuid = ?")) {
                ps.setString(1, runId);
                ps.setString(2, playerId.toString());
                ps.executeUpdate();
            } catch (SQLException e) {
                plugin.getLogger().severe("Could not mark challenge reward as claimed: " + e.getMessage());
            }
        });
    }

    public void saveChallengeUpdate(ServerChallenge challenge, UUID playerId, String playerName,
                                    int contribution, String regionKey, Boolean restored) {
        worker.execute(() -> {
            try {
                connection.setAutoCommit(false);
            } catch (SQLException e) {
                plugin.getLogger().severe("Could not begin challenge update: " + e.getMessage());
                return;
            }

            try {
                String challengeSql = "INSERT INTO challenge_runs(run_id,definition_id,type,goal,region_health_target,progress,started_at,ends_at,reward_command,status) " +
                        "VALUES(?,?,?,?,?,?,?,?,?,?) ON CONFLICT(run_id) DO UPDATE SET progress=excluded.progress,status=excluded.status";
                try (PreparedStatement ps = connection.prepareStatement(challengeSql)) {
                    ps.setString(1, challenge.runId());
                    ps.setString(2, challenge.definitionId());
                    ps.setString(3, challenge.type());
                    ps.setInt(4, challenge.goal());
                    ps.setInt(5, challenge.regionHealthTarget());
                    ps.setInt(6, challenge.progress());
                    ps.setLong(7, challenge.startedAt());
                    ps.setLong(8, challenge.endsAt());
                    ps.setString(9, challenge.rewardCommand());
                    ps.setString(10, challenge.status().name());
                    ps.executeUpdate();
                }

                String contributionSql = "INSERT INTO challenge_contributions(run_id,player_uuid,player_name,contribution) VALUES(?,?,?,?) " +
                        "ON CONFLICT(run_id,player_uuid) DO UPDATE SET player_name=excluded.player_name, contribution=contribution+excluded.contribution";
                try (PreparedStatement ps = connection.prepareStatement(contributionSql)) {
                    ps.setString(1, challenge.runId());
                    ps.setString(2, playerId.toString());
                    ps.setString(3, playerName);
                    ps.setInt(4, contribution);
                    ps.executeUpdate();
                }

                if (regionKey != null && restored != null) {
                    String regionSql = "INSERT INTO challenge_regions(run_id,region_key,restored) VALUES(?,?,?) " +
                            "ON CONFLICT(run_id,region_key) DO UPDATE SET restored=excluded.restored";
                    try (PreparedStatement ps = connection.prepareStatement(regionSql)) {
                        ps.setString(1, challenge.runId());
                        ps.setString(2, regionKey);
                        ps.setBoolean(3, restored);
                        ps.executeUpdate();
                    }
                }
                connection.commit();
            } catch (SQLException e) {
                try {
                    connection.rollback();
                } catch (SQLException rollbackError) {
                    plugin.getLogger().severe("Could not roll back challenge update: " + rollbackError.getMessage());
                }
                plugin.getLogger().severe("Could not save challenge update: " + e.getMessage());
            } finally {
                try {
                    connection.setAutoCommit(true);
                } catch (SQLException e) {
                    plugin.getLogger().severe("Could not restore SQLite auto-commit mode: " + e.getMessage());
                }
            }
        });
    }

    public List<ChallengeContribution> loadChallengeContributions(String runId) {
        List<ChallengeContribution> result = new ArrayList<>();
        try (PreparedStatement ps = connection.prepareStatement(
                "SELECT player_uuid, player_name, contribution FROM challenge_contributions WHERE run_id = ? ORDER BY contribution DESC")) {
            ps.setString(1, runId);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    result.add(new ChallengeContribution(
                            UUID.fromString(rs.getString("player_uuid")), rs.getString("player_name"),
                            rs.getInt("contribution")));
                }
            }
        } catch (SQLException | IllegalArgumentException e) {
            plugin.getLogger().severe("Could not load challenge contributions: " + e.getMessage());
        }
        return result;
    }

    public Map<String, Boolean> loadChallengeRegions(String runId) {
        Map<String, Boolean> result = new HashMap<>();
        try (PreparedStatement ps = connection.prepareStatement(
                "SELECT region_key, restored FROM challenge_regions WHERE run_id = ?")) {
            ps.setString(1, runId);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) result.put(rs.getString("region_key"), rs.getBoolean("restored"));
            }
        } catch (SQLException e) {
            plugin.getLogger().severe("Could not load challenge regions: " + e.getMessage());
        }
        return result;
    }

    public Set<String> loadVillageAreas() {
        Set<String> result = new HashSet<>();
        try (PreparedStatement ps = connection.prepareStatement(
                "SELECT DISTINCT area_key FROM tracked_areas WHERE area_type = 'village'");
             ResultSet rs = ps.executeQuery()) {
            while (rs.next()) result.add(rs.getString("area_key"));
        } catch (SQLException e) {
            plugin.getLogger().severe("Could not load tracked village areas: " + e.getMessage());
        }
        return result;
    }

    public Map<UUID, String> loadEnvironmentalHomes() {
        Map<UUID, String> result = new HashMap<>();
        try (PreparedStatement ps = connection.prepareStatement(
                "SELECT owner_uuid, area_key FROM tracked_areas WHERE area_type = 'home' AND owner_uuid != ''");
             ResultSet rs = ps.executeQuery()) {
            while (rs.next()) result.put(UUID.fromString(rs.getString("owner_uuid")), rs.getString("area_key"));
        } catch (SQLException | IllegalArgumentException e) {
            plugin.getLogger().severe("Could not load tracked home areas: " + e.getMessage());
        }
        return result;
    }

    public void saveVillageArea(String areaKey) {
        worker.execute(() -> {
            try (PreparedStatement ps = connection.prepareStatement(
                    "INSERT OR IGNORE INTO tracked_areas(area_key,area_type,owner_uuid,first_seen) VALUES(?,'village','',?)")) {
                ps.setString(1, areaKey);
                ps.setLong(2, System.currentTimeMillis());
                ps.executeUpdate();
            } catch (SQLException e) {
                plugin.getLogger().severe("Could not save tracked village area: " + e.getMessage());
            }
        });
    }

    public void saveEnvironmentalHome(UUID playerId, String areaKey) {
        worker.execute(() -> {
            try {
                connection.setAutoCommit(false);
                try (PreparedStatement delete = connection.prepareStatement(
                        "DELETE FROM tracked_areas WHERE area_type = 'home' AND owner_uuid = ?")) {
                    delete.setString(1, playerId.toString());
                    delete.executeUpdate();
                }
                try (PreparedStatement insert = connection.prepareStatement(
                        "INSERT INTO tracked_areas(area_key,area_type,owner_uuid,first_seen) VALUES(?,'home',?,?)")) {
                    insert.setString(1, areaKey);
                    insert.setString(2, playerId.toString());
                    insert.setLong(3, System.currentTimeMillis());
                    insert.executeUpdate();
                }
                connection.commit();
            } catch (SQLException e) {
                try {
                    connection.rollback();
                } catch (SQLException rollbackError) {
                    plugin.getLogger().severe("Could not roll back home-area update: " + rollbackError.getMessage());
                }
                plugin.getLogger().severe("Could not save tracked home area: " + e.getMessage());
            } finally {
                try {
                    connection.setAutoCommit(true);
                } catch (SQLException e) {
                    plugin.getLogger().severe("Could not restore SQLite auto-commit mode: " + e.getMessage());
                }
            }
        });
    }

    public void deleteEnvironmentalHome(UUID playerId) {
        worker.execute(() -> {
            try (PreparedStatement ps = connection.prepareStatement(
                    "DELETE FROM tracked_areas WHERE area_type = 'home' AND owner_uuid = ?")) {
                ps.setString(1, playerId.toString());
                ps.executeUpdate();
            } catch (SQLException e) {
                plugin.getLogger().severe("Could not remove tracked home area: " + e.getMessage());
            }
        });
    }

    public Map<String, StoredTaskProgress> loadEnvironmentalTaskProgress() {
        Map<String, StoredTaskProgress> result = new HashMap<>();
        try (PreparedStatement ps = connection.prepareStatement(
                "SELECT area_key, player_uuid, task_id, progress, completed FROM environmental_task_progress");
             ResultSet rs = ps.executeQuery()) {
            while (rs.next()) {
                UUID playerId = UUID.fromString(rs.getString("player_uuid"));
                StoredTaskProgress progress = new StoredTaskProgress(
                        rs.getString("area_key"), playerId, rs.getString("task_id"),
                        rs.getInt("progress"), rs.getBoolean("completed"));
                result.put(environmentTaskKey(progress.areaKey(), playerId, progress.taskId()), progress);
            }
        } catch (SQLException | IllegalArgumentException e) {
            plugin.getLogger().severe("Could not load environmental task progress: " + e.getMessage());
        }
        return result;
    }

    public Map<UUID, StoredEnvironmentNotice> loadEnvironmentalNotices() {
        Map<UUID, StoredEnvironmentNotice> result = new HashMap<>();
        try (PreparedStatement ps = connection.prepareStatement(
                "SELECT player_uuid, signature, last_notice_at FROM environmental_notices");
             ResultSet rs = ps.executeQuery()) {
            while (rs.next()) {
                UUID playerId = UUID.fromString(rs.getString("player_uuid"));
                result.put(playerId, new StoredEnvironmentNotice(
                        rs.getString("signature"), rs.getLong("last_notice_at")));
            }
        } catch (SQLException | IllegalArgumentException e) {
            plugin.getLogger().severe("Could not load environmental notice cooldowns: " + e.getMessage());
        }
        return result;
    }

    public void saveEnvironmentalNotice(UUID playerId, String signature, long lastNoticeAt) {
        worker.execute(() -> {
            try (PreparedStatement ps = connection.prepareStatement(
                    "INSERT INTO environmental_notices(player_uuid,signature,last_notice_at) VALUES(?,?,?) " +
                            "ON CONFLICT(player_uuid) DO UPDATE SET signature=excluded.signature,last_notice_at=excluded.last_notice_at")) {
                ps.setString(1, playerId.toString());
                ps.setString(2, signature);
                ps.setLong(3, lastNoticeAt);
                ps.executeUpdate();
            } catch (SQLException e) {
                plugin.getLogger().severe("Could not save environmental notice cooldown: " + e.getMessage());
            }
        });
    }

    public void saveEnvironmentalTaskProgress(String areaKey, UUID playerId, String taskId, int progress) {
        worker.execute(() -> {
            try (PreparedStatement ps = connection.prepareStatement(
                    "INSERT INTO environmental_task_progress(area_key,player_uuid,task_id,progress,completed,updated_at) " +
                            "VALUES(?,?,?,?,0,?) ON CONFLICT(area_key,player_uuid,task_id) DO UPDATE SET progress=excluded.progress,updated_at=excluded.updated_at WHERE completed=0")) {
                ps.setString(1, areaKey);
                ps.setString(2, playerId.toString());
                ps.setString(3, taskId);
                ps.setInt(4, progress);
                ps.setLong(5, System.currentTimeMillis());
                ps.executeUpdate();
            } catch (SQLException e) {
                plugin.getLogger().severe("Could not save environmental task progress: " + e.getMessage());
            }
        });
    }

    public CompletableFuture<Boolean> completeEnvironmentalTask(
            String areaKey, UUID playerId, String taskId, int progress, String material, int amount) {
        CompletableFuture<Boolean> result = new CompletableFuture<>();
        worker.execute(() -> {
            try {
                connection.setAutoCommit(false);
                try (PreparedStatement update = connection.prepareStatement(
                        "INSERT INTO environmental_task_progress(area_key,player_uuid,task_id,progress,completed,updated_at) " +
                                "VALUES(?,?,?, ?,1,?) ON CONFLICT(area_key,player_uuid,task_id) DO UPDATE SET progress=excluded.progress,completed=1,updated_at=excluded.updated_at")) {
                    update.setString(1, areaKey);
                    update.setString(2, playerId.toString());
                    update.setString(3, taskId);
                    update.setInt(4, progress);
                    update.setLong(5, System.currentTimeMillis());
                    update.executeUpdate();
                }
                int inserted = 0;
                if (!material.isBlank() && amount > 0) {
                    try (PreparedStatement claim = connection.prepareStatement(
                            "INSERT OR IGNORE INTO environmental_reward_claims(claim_id,area_key,player_uuid,task_id,material,amount,claimed,created_at) " +
                                    "VALUES(?,?,?,?,?,?,0,?)")) {
                        claim.setString(1, environmentTaskKey(areaKey, playerId, taskId));
                        claim.setString(2, areaKey);
                        claim.setString(3, playerId.toString());
                        claim.setString(4, taskId);
                        claim.setString(5, material);
                        claim.setInt(6, amount);
                        claim.setLong(7, System.currentTimeMillis());
                        inserted = claim.executeUpdate();
                    }
                }
                connection.commit();
                result.complete(inserted > 0);
            } catch (SQLException e) {
                try {
                    connection.rollback();
                } catch (SQLException rollbackError) {
                    plugin.getLogger().severe("Could not roll back environmental task completion: " + rollbackError.getMessage());
                }
                result.completeExceptionally(e);
            } finally {
                try {
                    connection.setAutoCommit(true);
                } catch (SQLException e) {
                    plugin.getLogger().severe("Could not restore SQLite auto-commit mode: " + e.getMessage());
                }
            }
        });
        return result;
    }

    public CompletableFuture<List<StoredEnvironmentReward>> claimEnvironmentalRewards(UUID playerId) {
        CompletableFuture<List<StoredEnvironmentReward>> result = new CompletableFuture<>();
        worker.execute(() -> {
            List<StoredEnvironmentReward> rewards = new ArrayList<>();
            try {
                connection.setAutoCommit(false);
                try (PreparedStatement select = connection.prepareStatement(
                        "SELECT claim_id,area_key,task_id,material,amount FROM environmental_reward_claims WHERE player_uuid=? AND claimed=0")) {
                    select.setString(1, playerId.toString());
                    try (ResultSet rs = select.executeQuery()) {
                        while (rs.next()) {
                            rewards.add(new StoredEnvironmentReward(
                                    rs.getString("claim_id"), rs.getString("area_key"),
                                    rs.getString("task_id"), rs.getString("material"), rs.getInt("amount")));
                        }
                    }
                }
                try (PreparedStatement update = connection.prepareStatement(
                        "UPDATE environmental_reward_claims SET claimed=1 WHERE player_uuid=? AND claimed=0")) {
                    update.setString(1, playerId.toString());
                    update.executeUpdate();
                }
                connection.commit();
                result.complete(rewards);
            } catch (SQLException e) {
                try {
                    connection.rollback();
                } catch (SQLException rollbackError) {
                    plugin.getLogger().severe("Could not roll back environmental reward delivery: " + rollbackError.getMessage());
                }
                result.completeExceptionally(e);
            } finally {
                try {
                    connection.setAutoCommit(true);
                } catch (SQLException e) {
                    plugin.getLogger().severe("Could not restore SQLite auto-commit mode: " + e.getMessage());
                }
            }
        });
        return result;
    }

    private String environmentTaskKey(String areaKey, UUID playerId, String taskId) {
        return areaKey + "|" + playerId + "|" + taskId;
    }

    public record StoredTaskProgress(String areaKey, UUID playerId, String taskId, int progress, boolean completed) { }
    public record StoredEnvironmentNotice(String signature, long lastNoticeAt) { }
    public record StoredEnvironmentReward(String claimId, String areaKey, String taskId, String material, int amount) { }

    private String missionKey(UUID playerId, String missionId) {
        return playerId + "|" + missionId;
    }

    private String reputationKey(UUID playerId, String regionKey) {
        return playerId + "|" + regionKey;
    }

    public void save(Map<String, RegionStats> snapshot) {
        if (snapshot.isEmpty()) return;
        worker.execute(() -> saveNow(snapshot));
    }

    private void saveNow(Map<String, RegionStats> snapshot) {
        String sql = "INSERT INTO regions(region_key,broken,placed,killed,harvested,trees_cut,saplings_planted,wildlife_killed,wildlife_born,ores_mined,pollution_cleaned,tree_health,wildlife_health,pollution_health,ecosystem_updated_at) VALUES(?,?,?,?,?,?,?,?,?,?,?,?,?,?,?) " +
                "ON CONFLICT(region_key) DO UPDATE SET broken=broken+excluded.broken, placed=placed+excluded.placed, killed=killed+excluded.killed, harvested=harvested+excluded.harvested, trees_cut=trees_cut+excluded.trees_cut, saplings_planted=saplings_planted+excluded.saplings_planted, wildlife_killed=wildlife_killed+excluded.wildlife_killed, wildlife_born=wildlife_born+excluded.wildlife_born, ores_mined=ores_mined+excluded.ores_mined, pollution_cleaned=pollution_cleaned+excluded.pollution_cleaned, tree_health=excluded.tree_health, wildlife_health=excluded.wildlife_health, pollution_health=excluded.pollution_health, ecosystem_updated_at=excluded.ecosystem_updated_at";
        try (PreparedStatement ps = connection.prepareStatement(sql)) {
            for (Map.Entry<String, RegionStats> entry : snapshot.entrySet()) {
                RegionStats s = entry.getValue();
                ps.setString(1, entry.getKey()); ps.setLong(2, s.blocksBroken); ps.setLong(3, s.blocksPlaced);
                ps.setLong(4, s.entitiesKilled); ps.setLong(5, s.cropsHarvested);
                ps.setLong(6, s.treesCut); ps.setLong(7, s.saplingsPlanted);
                ps.setLong(8, s.wildlifeKilled); ps.setLong(9, s.wildlifeBorn);
                ps.setLong(10, s.oresMined); ps.setLong(11, s.pollutionCleaned);
                ps.setDouble(12, s.treeHealth); ps.setDouble(13, s.wildlifeHealth);
                ps.setDouble(14, s.pollutionHealth); ps.setLong(15, s.ecosystemUpdatedAt);
                ps.addBatch();
            }
            ps.executeBatch();
        } catch (SQLException e) { plugin.getLogger().severe("Could not save region data: " + e.getMessage()); }
    }

    public void close() {
        worker.shutdown();
        try {
            if (!worker.awaitTermination(10, TimeUnit.SECONDS)) worker.shutdownNow();
            if (connection != null && !connection.isClosed()) connection.close();
        } catch (Exception e) { plugin.getLogger().warning("Database shutdown issue: " + e.getMessage()); }
    }
}