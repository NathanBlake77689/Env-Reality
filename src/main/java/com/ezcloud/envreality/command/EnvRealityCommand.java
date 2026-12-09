package com.ezcloud.envreality.command;

import com.ezcloud.envreality.EnvRealityPlugin;
import com.ezcloud.envreality.data.EcosystemMetrics;
import com.ezcloud.envreality.data.MissionProgress;
import com.ezcloud.envreality.data.RegionStats;
import com.ezcloud.envreality.service.MissionService;
import com.ezcloud.envreality.service.RegionService;
import com.ezcloud.envreality.service.RegionalReputationService;
import com.ezcloud.envreality.service.ChallengeService;
import com.ezcloud.envreality.data.ChallengeContribution;
import com.ezcloud.envreality.data.ServerChallenge;
import com.ezcloud.envreality.service.EnvironmentalChallengeService;
import org.bukkit.command.*;
import org.bukkit.entity.Player;
import java.util.*;

public final class EnvRealityCommand implements CommandExecutor, TabCompleter {
    private final EnvRealityPlugin plugin;
    private final RegionService regions;
    private final MissionService missions;
    private final RegionalReputationService reputation;
    private final ChallengeService challenges;
    private final EnvironmentalChallengeService environmentalChallenges;
    public EnvRealityCommand(EnvRealityPlugin plugin, RegionService regions, MissionService missions,
                             RegionalReputationService reputation, ChallengeService challenges,
                             EnvironmentalChallengeService environmentalChallenges) {
        this.plugin = plugin;
        this.regions = regions;
        this.missions = missions;
        this.reputation = reputation;
        this.challenges = challenges;
        this.environmentalChallenges = environmentalChallenges;
    }

    @Override public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        String sub = args.length == 0 ? "help" : args[0].toLowerCase(Locale.ROOT);
        switch (sub) {
            case "help" -> {
                sendPrefixed(sender, "&aEnv Reality &7- Your world remembers everything.");
                send(sender, "&e/envreality inspect &7- Inspect your current region");
                send(sender, "&e/envreality top &7- Show most active regions");
                send(sender, "&e/envreality missions &7- List restoration missions");
                send(sender, "&e/envreality mission &7- View, accept, or abandon missions");
                send(sender, "&e/envreality reputation &7- View your standing in this region");
                send(sender, "&e/envreality challenge &7- View or accept the server restoration challenge");
                send(sender, "&e/envreality area &7- View this area's condition, issues, and tasks");
                send(sender, "&e/envreality tasks &7- View available restoration tasks");
                send(sender, "&e/envreality home set|clear &7- Track or untrack your home/base region");
                send(sender, "&e/envreality reload &7- Reload configuration");
            }
            case "inspect" -> {
                if (!(sender instanceof Player player)) { send(sender, "This command requires a player."); break; }
                RegionStats s = regions.get(player.getLocation());
                sendPrefixed(sender, "&aRegion activity &7(" + player.getWorld().getName() + ")");
                send(sender, "&7Blocks broken: &f" + s.blocksBroken);
                send(sender, "&7Blocks placed: &f" + s.blocksPlaced);
                send(sender, "&7Entities defeated: &f" + s.entitiesKilled);
                send(sender, "&7Crops harvested: &f" + s.cropsHarvested);
                EcosystemMetrics ecology = regions.ecosystem(player.getLocation());
                send(sender, "&aEcosystem condition: &f" + ecology.condition().displayName());
                send(sender, "&7Tree health: &f" + ecology.treeHealth() + "%");
                send(sender, "&7Wildlife health: &f" + ecology.wildlifeHealth() + "%");
                send(sender, "&7Pollution health: &f" + ecology.pollutionHealth() + "%");
                send(sender, "&7Logs cut / saplings planted: &f" + s.treesCut + " / " + s.saplingsPlanted);
                send(sender, "&7Animals hunted: &f" + s.wildlifeKilled);
            }
            case "top" -> {
                List<Map.Entry<String, RegionStats>> list = new ArrayList<>(regions.snapshot().entrySet());
                list.sort((a,b) -> Long.compare(b.getValue().total(), a.getValue().total()));
                sendPrefixed(sender, "&aMost active regions:");
                for (int i = 0; i < Math.min(10, list.size()); i++) {
                    var entry = list.get(i);
                    send(sender, "&7" + entry.getKey().replace('|', ' ') + " &8- &f" + entry.getValue().total() + " actions");
                }
                if (list.isEmpty()) send(sender, "&7No activity recorded yet.");
            }
            case "reload" -> {
                if (!sender.hasPermission("envreality.admin")) { send(sender, "&cNo permission."); break; }
                plugin.reloadConfig();
                missions.reloadDefinitions();
                challenges.reloadDefinitions();
                sendPrefixed(sender, "&aConfiguration reloaded.");
            }
            case "missions" -> {
                if (!(sender instanceof Player player)) { send(sender, "This command requires a player."); break; }
                showAvailableMissions(player);
            }
            case "mission" -> {
                if (!(sender instanceof Player player)) { send(sender, "This command requires a player."); break; }
                handleMissionCommand(player, args);
            }
            case "reputation" -> {
                if (!(sender instanceof Player player)) { send(sender, "This command requires a player."); break; }
                showReputation(player);
            }
            case "challenge" -> handleChallengeCommand(sender, args);
            case "area" -> {
                if (sender instanceof Player player) environmentalChallenges.sendAreaStatus(player);
                else send(sender, "This command requires a player.");
            }
            case "tasks" -> {
                if (sender instanceof Player player) environmentalChallenges.sendTasks(player);
                else send(sender, "This command requires a player.");
            }
            case "home" -> handleHomeCommand(sender, args);
            default -> sendPrefixed(sender, "&cUnknown command. Use /envreality help");
        }
        return true;
    }

    private void handleHomeCommand(CommandSender sender, String[] args) {
        if (!(sender instanceof Player player)) {
            send(sender, "This command requires a player.");
            return;
        }
        if (args.length != 2) {
            send(sender, "&eUsage: /envreality home <set|clear>");
            return;
        }
        if (args[1].equalsIgnoreCase("set")) {
            String areaKey = environmentalChallenges.homeSet(player);
            if (areaKey == null) {
                sendPrefixed(sender, "&cHome-area tracking is disabled by the administrator.");
            } else {
                sendPrefixed(sender, "&aYour home/base area is now tracked: &f" + areaKey.replace('|', ' '));
            }
        } else if (args[1].equalsIgnoreCase("clear")) {
            if (environmentalChallenges.homeClear(player)) {
                sendPrefixed(sender, "&aYour tracked home/base area was cleared.");
            } else {
                sendPrefixed(sender, "&7You have no tracked home/base area.");
            }
        } else {
            send(sender, "&eUsage: /envreality home <set|clear>");
        }
    }

    private void showAvailableMissions(Player player) {
        missions.refresh(player);
        senderLine(player, "&aAvailable restoration missions:");
        if (missions.definitions().isEmpty()) {
            senderLine(player, "&7No missions are configured or missions are disabled.");
            return;
        }
        for (MissionService.MissionDefinition definition : missions.definitions()) {
            MissionProgress progress = missions.getProgress(player.getUniqueId(), definition.id());
            String state = progress == null ? "Available"
                    : progress.active() ? progressLabel(definition, progress)
                    : progress.completions() > 0 ? "Completed " + progress.completions() + " time(s)" : "Available";
            String regionKey = definition.scope() == MissionService.MissionScope.REGION
                    ? definition.regionKey() : regions.key(player.getLocation());
            int currentReputation = reputation.score(player, regionKey);
            if (!progressIsActive(progress) && currentReputation < definition.minimumReputation()) {
                state = "Locked: " + definition.minimumReputation() + " reputation required";
            }
            senderLine(player, "&e" + definition.id() + " &7- &f" + definition.name() + " &8[" + state + "]");
            senderLine(player, "&7" + definition.description());
            senderLine(player, "&7Goal: &f" + definition.objective() + " &7in &f" + definition.scopeLabel());
        }
        senderLine(player, "&7Accept with &f/envreality mission accept <id>");
    }

    private boolean progressIsActive(MissionProgress progress) {
        return progress != null && progress.active();
    }

    private void showReputation(Player player) {
        if (!reputation.enabled()) {
            senderLine(player, "&7Regional reputation tracking is disabled.");
            return;
        }
        String regionKey = regions.key(player.getLocation());
        int score = reputation.score(player, regionKey);
        senderLine(player, "&aRegional reputation &7(" + regionKey.replace('|', ' ') + ")");
        senderLine(player, "&7Standing: &f" + reputation.label(score));
        senderLine(player, "&7Score: &f" + score);
    }

    private void handleChallengeCommand(CommandSender sender, String[] args) {
        if (args.length == 1) {
            showChallenge(sender);
            return;
        }
        if (args.length == 2 && args[1].equalsIgnoreCase("top")) {
            showChallengeTop(sender);
            return;
        }
        if (args.length == 2 && args[1].equalsIgnoreCase("accept")) {
            if (sender instanceof Player player) challenges.accept(player);
            else send(sender, "This command requires a player.");
            return;
        }
        if (args.length == 3 && args[1].equalsIgnoreCase("start")) {
            if (!sender.hasPermission("envreality.admin")) {
                send(sender, "&cNo permission.");
            } else if (challenges.start(args[2])) {
                sendPrefixed(sender, "&aStarted challenge: &f" + args[2]);
            } else {
                sendPrefixed(sender, "&cChallenge could not start. Check its ID and ensure no challenge is active.");
            }
            return;
        }
        send(sender, "&eUsage: /envreality challenge [accept|top|start <id>]");
    }

    private void showChallenge(CommandSender sender) {
        ServerChallenge challenge = challenges.active();
        if (challenge == null) {
            sendPrefixed(sender, "&7There is no active restoration challenge.");
            return;
        }
        ChallengeService.ChallengeDefinition definition = challenges.activeDefinition();
        String title = definition == null ? challenge.definitionId() : definition.name();
        String description = definition == null ? challenge.type() : definition.description();
        String goal = definition == null ? challenge.goal() + " " + challenge.type() : definition.objective();
        sendPrefixed(sender, "&aServer restoration challenge: &f" + title);
        send(sender, "&7" + description);
        send(sender, "&7Goal: &f" + goal);
        send(sender, "&7Progress: &f" + challenge.progress() + "/" + challenge.goal());
        send(sender, "&7Status: &f" + challenge.status().name().toLowerCase(Locale.ROOT));
        if (challenge.status() == ServerChallenge.Status.ACTIVE) {
            long remainingSeconds = Math.max(0L, (challenge.endsAt() - System.currentTimeMillis()) / 1000L);
            send(sender, "&7Time remaining: &f" + formatDuration(remainingSeconds));
            if (sender instanceof Player player) challenges.showAcceptedLocation(player);
            if (sender instanceof Player player && !challenges.isParticipant(player)) {
                send(sender, "&7Accept with &f/envreality challenge accept");
            }
        }
        send(sender, "&7Use &f/envreality challenge top &7to see contributors.");
    }

    private void showChallengeTop(CommandSender sender) {
        ServerChallenge challenge = challenges.active();
        if (challenge == null) {
            sendPrefixed(sender, "&7No challenge contributions are available.");
            return;
        }
        List<ChallengeContribution> leaders = challenges.topContributions();
        sendPrefixed(sender, "&aChallenge contributors:");
        if (leaders.isEmpty()) {
            send(sender, "&7No contributions recorded yet.");
            return;
        }
        int limit = Math.min(10, leaders.size());
        for (int i = 0; i < limit; i++) {
            ChallengeContribution contribution = leaders.get(i);
            String name = contribution.playerName().isBlank()
                    ? contribution.playerId().toString().substring(0, 8)
                    : contribution.playerName();
            send(sender, "&e" + (i + 1) + ". &f" + name + " &7- &f" + contribution.contribution());
        }
    }

    private String formatDuration(long seconds) {
        long days = seconds / 86_400;
        long hours = (seconds % 86_400) / 3_600;
        long minutes = (seconds % 3_600) / 60;
        if (days > 0) return days + "d " + hours + "h";
        if (hours > 0) return hours + "h " + minutes + "m";
        return minutes + "m";
    }

    private void handleMissionCommand(Player player, String[] args) {
        if (args.length == 1) {
            missions.refresh(player);
            senderLine(player, "&aYour restoration missions:");
            List<MissionProgress> active = missions.activeMissions(player.getUniqueId());
            if (active.isEmpty()) senderLine(player, "&7No active missions. Use &f/envreality missions &7to browse.");
            for (MissionProgress progress : active) {
                MissionService.MissionDefinition definition = missions.definitions().stream()
                        .filter(item -> item.id().equals(progress.missionId()))
                        .findFirst().orElse(null);
                if (definition == null) {
                    senderLine(player, "&e" + progress.missionId() + " &7- Configuration unavailable");
                } else {
                    senderLine(player, "&e" + definition.name() + " &7- " + progressLabel(definition, progress));
                    senderLine(player, "&7" + definition.description() + " (&f" + missions.scopeLabel(definition, progress) + "&7)");
                }
            }
            senderLine(player, "&7Use &f/envreality mission accept <id> &7or &f/envreality mission abandon <id>");
            return;
        }

        if (args.length == 3 && args[1].equalsIgnoreCase("accept")) {
            missions.accept(player, args[2].toLowerCase(Locale.ROOT));
        } else if (args.length == 3 && args[1].equalsIgnoreCase("abandon")) {
            missions.abandon(player, args[2].toLowerCase(Locale.ROOT));
        } else {
            senderLine(player, "&eUsage: /envreality mission [accept|abandon] <id>");
        }
    }

    private String progressLabel(MissionService.MissionDefinition definition, MissionProgress progress) {
        return definition.type() == MissionService.MissionType.SAPLINGS
                ? "Progress " + progress.progress() + "/" + definition.target() + " saplings"
                : "Tree health " + progress.progress() + "/" + definition.target() + "%";
    }

    private void senderLine(Player player, String text) {
        player.sendMessage(plugin.message(text));
    }

    private void send(CommandSender sender, String text) {
        sender.sendMessage(plugin.message(text));
    }

    private void sendPrefixed(CommandSender sender, String text) {
        sender.sendMessage(plugin.prefixedMessage(text));
    }

    @Override public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        if (args.length == 1) return Arrays.asList("help", "inspect", "top", "missions", "mission",
                "reputation", "challenge", "area", "tasks", "home", "reload");
        if (args.length == 2 && args[0].equalsIgnoreCase("home")) return Arrays.asList("set", "clear");
        if (args.length == 2 && args[0].equalsIgnoreCase("mission")) return Arrays.asList("accept", "abandon");
        if (args.length == 2 && args[0].equalsIgnoreCase("challenge")) {
            return sender.hasPermission("envreality.admin")
                    ? Arrays.asList("accept", "top", "start") : Arrays.asList("accept", "top");
        }
        if (args.length == 3 && args[0].equalsIgnoreCase("challenge")
                && args[1].equalsIgnoreCase("start") && sender.hasPermission("envreality.admin")) {
            List<String> ids = new ArrayList<>();
            for (ChallengeService.ChallengeDefinition definition : challenges.definitions()) ids.add(definition.id());
            return ids;
        }
        if (args.length == 3 && args[0].equalsIgnoreCase("mission")) {
            if (args[1].equalsIgnoreCase("accept")) {
                List<String> ids = new ArrayList<>();
                for (MissionService.MissionDefinition definition : missions.definitions()) ids.add(definition.id());
                return ids;
            }
            if (args[1].equalsIgnoreCase("abandon") && sender instanceof Player player) {
                List<String> ids = new ArrayList<>();
                for (MissionProgress mission : missions.activeMissions(player.getUniqueId())) ids.add(mission.missionId());
                return ids;
            }
        }
        return Collections.emptyList();
    }
}