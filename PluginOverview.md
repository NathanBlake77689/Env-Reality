# Env Reality 1.6.2 — Plugin Overview and Playtest Checklist

## What this project is

Env Reality is a **Paper server plugin**, not a Fabric/Forge client mod. It runs from one server-side JAR; Java players and Bedrock players connecting through Geyser use the same features without installing a client mod. Paper API 1.20.4 and Java 21 are the current build targets.

The plugin is event-driven. It does not scan loaded or unloaded chunks, load chunks to collect data, edit terrain, change villager AI/trading, or spawn animals. Bukkit world and entity access happens on the server thread. SQLite reads during startup are synchronous; writes are queued to the database worker.

## Features currently in the plugin

- **Regional activity and history:** Records block, crop, tree, sapling, ore, animal-kill, and animal-breeding activity by configured chunk region. Existing activity and ecosystem data are stored in SQLite.
- **Ecosystem health:** Tree and wildlife health use recorded actions and elapsed-time recovery; successful tracked animal breeding also increases wildlife health. These scores are estimates, not scans of actual populations.
- **Regional restoration missions:** Players can browse, accept, progress, and abandon configured sapling/tree-health missions. Progress persists through restarts; optional mission rewards are disabled by default.
- **Regional reputation and villagers:** Restoration actions and mission completions can award regional reputation. Optional penalties are configurable. Villagers can show condition/reputation dialogue and mission requests with a per-player cooldown.
- **Server-wide challenges:** Configured community goals cover sapling planting, restoring distinct regions to a health threshold, and player-attributed animal breeding. Starts, completion, expiry, progress, and contributor rankings are available in-game. Challenges may start automatically or be started by an admin. Challenge rewards are disabled by default.
- **Java/Bedrock compatibility:** Geyser-connected Bedrock players use the same server-side commands and progression as Java players.

## Performance and compatibility changes in 1.6.2

- Ecosystem health lookups now read the region's current state directly instead of constructing and aggregating a second `RegionStats` snapshot. An untouched healthy region reuses an immutable result.
- The active challenge definition is cached instead of being reconstructed for each sapling/breeding event.
- A qualifying challenge action persists its progress, contributor update, and (when needed) region-enrollment state in one asynchronous SQLite transaction. This reduces separate worker-queue tasks and keeps those related updates consistent.
- Challenge work remains event-driven; the one-second challenge timer only checks expiry and whether it is time to start a challenge.
- Biome mission configuration uses the Paper 1.20.4 registry API so the plugin compiles on JDK 21.

These are targeted code-path improvements, not a published performance benchmark. Use the playtest checklist below on a staging server and compare Paper timings/spark data on your own workload before describing a particular TPS improvement.

## Commands to try

| Command | What it shows/does |
| --- | --- |
| `/envreality inspect` | Current region activity and ecosystem estimates. |
| `/envreality missions` | Configured restoration missions. |
| `/envreality mission` | Your active mission progress. |
| `/envreality reputation` | Your current region standing. |
| `/envreality challenge` | Active or most recently completed community challenge. |
| `/envreality challenge top` | Contributors for the displayed challenge. |
| `/envreality challenge start <id>` | Starts a configured challenge; requires `envreality.admin`. |
| `/envreality reload` | Reloads configuration; requires `envreality.admin`. |

Challenge definitions and settings are in `plugins/EnvReality/config.yml`. See [the configuration reference](docs/CONFIGURATION.md) for supported challenge types, limits, and rewards.

## In-game playtest checklist

Use a **staging server** and back up `plugins/EnvReality/env-reality.db` and `config.yml` before testing. Keep challenge rewards disabled unless you explicitly want to test a safe test command.

### Basic behavior

- [ ] Start Paper and confirm the Env Reality enable message appears with no plugin errors.
- [ ] Run `/envreality help` and confirm the existing commands plus `challenge` remain available.
- [ ] Run `/envreality inspect` in two different regions; confirm activity and health are region-specific.
- [ ] Break a log, then plant a sapling. Confirm the relevant activity, health, mission, and reputation values change according to the configuration.
- [ ] Breed animals with a player as breeder. Confirm tracked wildlife births and wildlife health change.
- [ ] Interact with a villager in a healthy, stressed, or recovering region. Confirm the configured line appears and repeated clicks are suppressed during cooldown.
- [ ] Connect through Geyser with a Bedrock player and try the same commands and progression. No Bedrock client add-on should be required.

### Community sapling challenge and persistence

For a quick, controlled test, use a staging database with no active challenge, temporarily set `challenges.auto-start: false`, and define a fresh challenge with `type: saplings`, `goal: 3`, and a positive `duration-hours`. If the staging database already has an active challenge, complete or expire it first. Reload the config before starting the new challenge.

- [ ] As an admin, run `/envreality challenge start <id>` and confirm the server receives the start announcement with the goal.
- [ ] Run `/envreality challenge`; confirm the name, goal, progress, status, and remaining time are shown.
- [ ] Successfully place one sapling. Confirm progress increases by exactly one.
- [ ] Run `/envreality challenge top`; confirm your player name and contribution are shown.
- [ ] Restart Paper. Run the challenge and leaderboard commands again; progress and contributions should still be present.
- [ ] Place the remaining saplings. Confirm progress stops at the goal and the completion announcement names the player who completed it.
- [ ] With rewards disabled, confirm no reward command runs.

### Region restoration challenge

Configure a fresh `regions-restored` challenge with `goal: 1`, a suitable `region-health-target` (for example 80), and a positive duration. In one region, lower tree health below the target by cutting enough logs, then plant a sapling to raise it back above the threshold. Wildlife health must also meet the configured threshold. The region is enrolled only on a successful restoration action while it is below target.

- [ ] Confirm the first qualifying action in a low-health region appears in the contributor leaderboard.
- [ ] Restore both tree and wildlife health to the target through tracked actions.
- [ ] Confirm the distinct-region goal increases once, even if additional actions happen in that already-restored region.
- [ ] Restart Paper while a region challenge is in progress; confirm its progress, enrolled regions, and contributions remain.

### Wildlife challenge and protection checks

- [ ] Start a `wildlife-breeding` challenge and breed animals with a player as breeder. Confirm each successful breeding event advances progress once.
- [ ] If a protection plugin is installed, deny a sapling placement and confirm the cancelled placement does not change challenge progress, mission progress, reputation, or regional planting activity.
- [ ] If your protection setup can cancel breeding events, cancel a breeding event and confirm it does not advance challenge progress or wildlife-birth tracking.
- [ ] Disable `tracking.saplings-planted` or `tracking.wildlife-births`, reload, and confirm the corresponding action no longer contributes to its challenge.

### Lightweight performance check

- [ ] Observe a baseline on a staging server with Paper timings or spark during normal play.
- [ ] Repeat comparable activity with a challenge active, including sapling placement and animal breeding. Confirm there is no repeated chunk-loading or periodic world scan attributable to Env Reality.
- [ ] Watch for SQLite errors and server-thread stalls; database writes should remain asynchronous.
- [ ] Compare results using the same server build, player count, world, and activity. Record the measurement tool and test conditions before drawing conclusions about performance.

## Notes and current limits

- Regional health is an event-derived estimate with gradual recovery; it does not represent a measured count of trees or animals.
- A regions-restored challenge enrolls regions lazily when a successful sapling placement or player-attributed breeding action happens while the region is below the configured target. It does not search the world for stressed regions.
- A wildlife-breeding challenge counts successful player-attributed breeding events, not natural births with no player breeder.
- Protection-plugin verification depends on the protection plugin cancelling the relevant Bukkit/Paper event. The listener ignores cancelled placement and breeding events.
- Automated builds and SQLite persistence checks do not replace a live Paper/protection-plugin playtest. This checklist is intended for that runtime verification.
