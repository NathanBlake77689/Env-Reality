# Changelog

## Unreleased

## 1.7.0
- Added event-driven environmental challenges for village and player-designated home/base regions, with action-bar/title notices and configurable cooldowns.
- Added `/envreality area`, `/envreality tasks`, and `/envreality home set|clear` to inspect areas and manage opt-in base tracking.
- Added restoration tasks for deforestation, low wildlife health, and pollution estimates, with configurable goals, cleanup materials, weighted item rewards, and SQLite-backed progress and one-time reward claims.
- Persisted pollution health and environmental area/task/cooldown/reward state through additive SQLite schema changes.
- Kept village detection limited to loaded villagers near online players; no chunk searches/loads, automatic terrain edits, or per-tick regional scans.
- Updated the build target to Paper 1.21.x (Paper API 1.21.4) and Java 21.

## 1.6.2
- Changed the build and runtime target to Java 21 and Paper 1.20.4 for JDK 21 compatibility.
- Replaced the Paper 1.21 registry API used for biome lookup with the Paper 1.20.4 `Registry.BIOME` API.

## 1.6.1
- Reduced allocations during ecosystem health lookups by reading the current region state directly and reusing the immutable healthy-region result.
- Cached the active challenge definition to avoid rebuilding it on every restoration event.
- Batched challenge progress, contribution, and region-state persistence into one asynchronous SQLite transaction per qualifying action.

## 1.6.0
- Added configurable server-wide restoration challenges for community sapling planting, regional ecosystem recovery, and player-attributed animal breeding.
- Added challenge start/completion/expiry announcements, progress and leaderboard commands, automatic starts, duration limits, and optional rewards disabled by default.
- Persisted challenge runs, progress, per-player contributions, and enrolled region completion state in SQLite with additive table/column migration.
- Added wildlife-health gains for successful tracked animal breeding events.
- Ensured cancelled breed and block-place events do not advance challenge progress; challenges use event-driven regional data without world scans, chunk loads, or terrain changes.

## 1.5.0
- Added per-player, per-region reputation, persisted in SQLite with an additive schema migration.
- Awarded configurable reputation for successful sapling planting and completed restoration missions; optional harmful-action penalties default to disabled.
- Added `/envreality reputation` and reputation-based mission eligibility.
- Added configurable villager dialogue reflecting regional ecosystem conditions and reputation, with a player cooldown and optional restoration-request offers.
- Kept cancelled interactions/actions from affecting dialogue, activity, or reputation; no villager trading, AI, terrain, or entity behavior is changed.

## 1.4.0
- Added configurable sapling and tree-health restoration missions with region and biome scopes.
- Added player mission browsing, acceptance, progress, abandonment, and configurable completion limits.
- Persisted mission progress in SQLite and added an additive mission-table migration.
- Added optional configurable console-command rewards, disabled by default.

## 1.3.0
- Added regional tree and wildlife health scores affected by logs cut, saplings planted, and animals hunted.
- Added gradual, elapsed-time-based ecosystem recovery and Healthy, Stressed, and Recovering conditions.
- Persisted health scores and recovery timestamps in SQLite with migration from existing database schemas.
- Added ecosystem settings documentation; health reporting remains informational and does not modify chunks or spawn entities.

## 1.2.0
- Added regional ecosystem estimates for tree population, wildlife, pollution, and recovery conditions.
- Added tracking for tree cutting, sapling planting, animal kills and births, and ore mining.
- Added automatic SQLite schema upgrades for ecosystem activity counters.
- Exposed ecosystem metrics in `/envreality inspect` and added configurable impact rates.

## 1.1.0
- Updated Paper API target to 1.21.4 and Java bytecode target to Java 21.
- Kept one server-side plugin JAR for Java players and Geyser-connected Bedrock players.
- Added optional soft dependencies for Geyser-Spigot and Floodgate.
- Retained SQLite persistence and shaded SQLite JDBC dependency.
- Added Windows/VS Code, Paper installation, cross-play, and Modrinth publication instructions.

## 1.0.0
- Initial regional activity tracking and SQLite persistence.
