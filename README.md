# Env Reality 1.0.0

**Your world remembers everything.** Env Reality is a Paper server plugin that records player activity by region and persists it in SQLite.

## Java + Bedrock cross-play

- One plugin JAR runs on the Paper server.
- Java Edition players work natively.
- Bedrock Edition players work when they join through **Geyser** (Floodgate is optional for Bedrock authentication).
- No separate Bedrock plugin, client mod, or second JAR is needed.
- Env Reality listens to normal Paper/Bukkit server events, so the edition of the connected player does not change how activity is recorded.

Geyser/Floodgate must be installed and configured separately. Env Reality does not replace either project.

## Compatibility

- Paper 1.21.x, built against Paper API 1.21.4.
- Java 21 (the plugin is compiled for Java 21 and runs on a Java 21 Paper server).
- One server-side JAR for Paper 1.21.x.
- No NMS, reflection against Minecraft internals, or version-specific packets.

The plugin is built against Paper API 1.21.4 and targets the Paper 1.21.x API. Other Paper/Minecraft versions are not claimed as supported until tested.

## Features in 1.0.0

- Regional activity memory: blocks broken, blocks placed, entities defeated by players, and crops harvested.
- Regional ecosystem health: logs cut and saplings planted affect tree health; player-hunted animals affect wildlife health.
- Successful tracked animal breeding increases regional wildlife health.
- Gradual offline/online recovery based on elapsed time, with Healthy, Stressed, and Recovering conditions.
- Ecosystem health is informational only; it does not change biomes, spawn entities, or modify chunks.
- Configurable impact and recovery rates; see [configuration reference](docs/CONFIGURATION.md).
- Configurable restoration missions for planting saplings and restoring tree health in a region or biome.
- Mission progress persists across restarts. Rewards are disabled by default and can be configured by server administrators.
- Per-player, per-region reputation changes for successful sapling planting and completed restoration missions; optional log-cutting and animal-hunting penalties are disabled by default.
- Villagers provide configurable dialogue reflecting regional ecosystem conditions and player reputation, with a per-player cooldown. Reputation thresholds can gate which configured restoration missions villagers offer.
- Reputation and mission state persist in SQLite. An additive `regional_reputation` table is created automatically for existing databases.
- Only successful, non-cancelled block actions and player-attributed animal kills affect reputation; villager dialogue ignores cancelled interactions.
- Server-wide restoration challenges can target sapling planting, region health recovery, or player-attributed animal breeding. Challenge progress, participating players, and region enrollment persist in SQLite.
- Challenges announce starts and completions, expose current progress and a contributor leaderboard, support configurable durations and rewards, and can start automatically. Rewards remain disabled by default.
- Regions-restored challenges enroll a region only when it is below the configured health target at a successful restoration action; no world scan or chunk loading is performed.
- Environmental challenges track village regions only when a player is near already-loaded villagers, and allow players to opt in to home/base tracking with `/envreality home set`. Detection is periodic and never loads chunks to search for areas.
- Tracked areas show a cooldown-limited action-bar notice on entry or when their issue state changes. `/envreality area` and `/envreality tasks` show regional condition, active issues, and per-player restoration progress.
- Area restoration tasks count only successful sapling placements, player-attributed animal breeding, and successful removal of configured pollution-marker blocks. Cancelled events (including protection-plugin cancellations) are ignored. Pollution health is an event-derived estimate that decreases with tracked ore mining and recovers when configured markers are removed; it does not inspect or edit terrain.
- Configurable, weighted random item rewards are durably claimed once per player, area, and task. Tracked areas, home assignments, task progress/completions, notification cooldown timestamps, and reward claims are stored in additive SQLite tables.
- Configurable region size (default 8x8 chunks).
- Existing SQLite databases are upgraded safely with ecosystem health, mission, reputation, and challenge tables/fields. Existing activity history seeds initial health when available.
- SQLite persistence in `plugins/EnvReality/env-reality.db`.
- Periodic autosave and database worker thread.
- `/envreality inspect`, `/envreality top`, `/envreality missions`, `/envreality mission`, `/envreality reputation`, `/envreality challenge`, `/envreality reload`.
- Configurable tracking toggles.

## Build (Windows / VS Code)

Requirements: JDK 21 and Apache Maven 3.9+.

```powershell
java -version
mvn -version
mvn clean package
```

Open the folder containing `pom.xml` in VS Code, install **Extension Pack for Java**, then run the commands in the integrated PowerShell terminal. If PowerShell cannot find Maven, install Maven and add its `bin` directory to PATH; alternatively use `mvn.cmd clean package`.

The shaded plugin JAR is created at `target\\env-reality-1.0.0.jar`. The SQLite JDBC driver is bundled by Maven Shade, so users do not need to install it separately.

## Install on Paper

1. Back up the server and stop it.
2. Confirm the Paper 1.21.x server runs on Java 21.
3. Copy `target/env-reality-1.0.0.jar` into the server's `plugins` folder.
4. Start the server and confirm `Env Reality 1.0.0 enabled` appears in console.
5. Run `/envreality help`, then test block breaking/placing, crop harvesting, and player-attributed mob kills.
6. Configuration: `plugins/EnvReality/config.yml`; SQLite data: `plugins/EnvReality/env-reality.db`.

## Bedrock setup

Install Geyser on your Paper server using the [official Geyser setup guide](https://geysermc.org/wiki/geyser/setup/?host=self&platform=paper). Install Floodgate as well if your Bedrock players need Floodgate authentication; the [official Floodgate Paper setup](https://geysermc.org/wiki/floodgate/setup/paper-spigot/) explains the `auth-type: floodgate` setting. Once Bedrock players can join the Paper server, Env Reality records their activity through the same server events as Java players.

## Modrinth

See [`docs/MODRINTH-PUBLISHING.md`](docs/MODRINTH-PUBLISHING.md) for project creation and release upload steps. **Important:** Modrinth's current rules prohibit public projects whose contents are primarily or entirely AI-generated. This starter contains AI-generated code; review, test, and substantially develop it yourself, and follow Modrinth's disclosure rules before submitting.

## Commands and permissions

- `/envreality help`
- `/envreality inspect` — inspect the sender's current region.
- `/envreality top` — list most active regions.
- `/envreality missions` — browse available restoration missions and progress.
- `/envreality mission` — view active missions; use `accept <id>` or `abandon <id>` to manage them.
- `/envreality reputation` — view your standing in the current region.
- `/envreality area` — view the tracked area's environmental condition, active issues, and tasks.
- `/envreality tasks` — view available restoration tasks and your progress.
- `/envreality home set` / `/envreality home clear` — opt in to or remove tracking for your current home/base region.
- `/envreality challenge` — view the server-wide challenge; `challenge top` shows contributors. Admins can use `challenge start <id>`.
- `/envreality reload` — reload config; requires `envreality.admin`.

Challenge definitions and rewards are configurable in `plugins/EnvReality/config.yml`. Challenge rewards default to disabled. Environmental area detection, thresholds, notifications, task goals, cleanup marker blocks, and weighted task rewards are configurable under `environmental-challenges`. The database creates additive challenge tables on upgrade and preserves existing activity, mission, and reputation data.

See [PluginOverview.md](PluginOverview.md) for the architecture summary, optimization notes, and practical in-game test checklist.

Ecosystem values are regional estimates derived from recorded activity, not scans of actual tree/animal populations. Recovery progresses with elapsed time and is saved to SQLite.

`envreality.use` defaults to true; `envreality.admin` defaults to op.

## License

MIT. See `LICENSE`.
