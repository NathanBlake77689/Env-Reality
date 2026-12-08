# Env Reality configuration

Edit `plugins/EnvReality/config.yml` and run `/envreality reload` to apply changes.

## Ecosystem tracking

These settings control regional health changes. Scores are bounded between 0 and 100. Logged tree cutting, planting, and player-attributed animal kills update health immediately; recovery is applied from elapsed time when a region is inspected or receives another tracked action. The region timestamp and scores are saved in SQLite during autosave.

| Setting | Default | Effect |
| --- | ---: | --- |
| `ecosystem.tree-loss-per-log` | `2.0` | Tree health points lost per log broken. |
| `ecosystem.tree-gain-per-sapling` | `5.0` | Tree health points gained per sapling planted. |
| `ecosystem.wildlife-loss-per-kill` | `5.0` | Wildlife health points lost per animal killed by a player. This retains the setting name used by earlier releases. |
| `ecosystem.wildlife-gain-per-birth` | `2.0` | Wildlife health points gained for each tracked successful animal breeding event. |
| `ecosystem.tree-recovery-per-hour` | `10.0` | Tree health points recovered per elapsed hour. |
| `ecosystem.wildlife-recovery-per-hour` | `10.0` | Wildlife health points recovered per elapsed hour. |

`tracking.trees-cut`, `tracking.saplings-planted`, and `tracking.wildlife-kills` can disable the corresponding event tracking. The existing `region-size` setting controls the square chunk area sharing these scores.

Health is an informational estimate based on events recorded after installation (or existing activity counters during migration). It does not scan world populations, change biomes, spawn entities, or edit chunks.

## Restoration missions

Missions are configured under `missions.definitions` in `config.yml`. The shipped examples cover planting in a stressed current region, restoring a named region, and planting in a biome.

| Setting | Meaning |
| --- | --- |
| `missions.enabled` | Master toggle for browsing and progressing missions. |
| `missions.max-active-per-player` | Maximum simultaneous missions per player. `0` disables acceptance. |
| `missions.max-completions-per-player` | Maximum completions of each mission per player. `0` means unlimited. |
| `missions.rewards-enabled` | Enables configured reward commands. Defaults to `false`. |

Each mission definition has a lowercase ID and:

- `name` and `description`: player-facing text.
- `type`: `saplings` counts successful sapling placements; `tree-health` completes when a region reaches the configured tree-health score.
- `target`: number of saplings or a tree-health percentage from 1 to 100.
- `scope`: `current-region` (region where accepted), `region` (a named region), or `biome`.
- `region-key` / `region-name`: for `scope: region`, use the region key format `world|regionX|regionZ`. Region coordinates use the configured `region-size` in chunks.
- `biome`: a Bukkit biome name such as `PLAINS`, for `scope: biome`.
- `require-stressed`: optional acceptance condition for region-scoped missions. It also permits a recovering region.
- `reward-command`: optional console command, with `{player}` and `{mission}` placeholders. It is dispatched only when `missions.rewards-enabled: true`.

Tree-health missions record the accepting region's starting score and require the accepting player to plant at least one sapling there after accepting before the health goal can complete. Sapling missions count only successful sapling placements by that player in the selected scope. Cancelled break/place events are ignored, including events cancelled by protection plugins.

For example, set `reward-command: "give {player} emerald 1"` on a mission and enable `missions.rewards-enabled` to issue that configured reward on completion. Only trusted server administrators should edit reward commands.

Use `/envreality missions` to browse missions and `/envreality mission` to see active progress. Accept with `/envreality mission accept <id>` and abandon with `/envreality mission abandon <id>`. Sapling progress is counted only from successful, non-cancelled placement events. Mission progress and completion counts are stored in the `mission_progress` SQLite table; the table is created automatically and does not replace existing data.

### Regional reputation and villager dialogue

Reputation is tracked per player and region. `/envreality reputation` shows the current region's score and standing. Successful sapling placements and mission completions award reputation; harmful-action penalties are optional and disabled by default.

| Setting | Default | Effect |
| --- | ---: | --- |
| `reputation.enabled` | `true` | Enables reputation updates and display. |
| `reputation.minimum-score` / `reputation.maximum-score` | `-100` / `100` | Bounds for each regional reputation score. |
| `reputation.restoration.sapling-planted` | `2` | Points awarded for a successful sapling placement. |
| `reputation.restoration.mission-completed` | `10` | Points awarded when a restoration mission is completed. |
| `reputation.harmful.enabled` | `false` | Enables reputation penalties for tracked harmful actions. |
| `reputation.harmful.log-cut` / `animal-hunted` | `-1` / `-2` | Points removed per logged tree cut or player-attributed animal kill. Values are applied as penalties, not rewards. |
| `villagers.enabled` | `true` | Enables dialogue when a player interacts with a villager. |
| `villagers.cooldown-seconds` | `30` | Per-player dialogue cooldown; `0` disables the cooldown. Values above one day are capped. |
| `villagers.dialogue.conditions.HEALTHY`, `.STRESSED`, `.RECOVERING` | See `config.yml` | Condition-specific line; placeholders `{player}`, `{region}`, and `{reputation}` are supported. |
| `villagers.dialogue.reputation.HIGH`, `.NEUTRAL`, `.LOW` | See `config.yml` | Reputation-specific phrase appended to the condition line. |
| `villagers.dialogue.reputation.high-threshold` / `low-threshold` | `25` / `-10` | Score boundaries for respected, neutral, and distrusted dialogue. |
| `villagers.dialogue.mission-offer` | See `config.yml` | Optional request line with `{mission}` replaced by the offered mission name. |

Set `minimum-reputation` on a mission definition to require that score in the relevant region before a player can accept it or a villager can offer it. It defaults to `0`, preserving access for players with no reputation history. Dialogue and mission requests do not alter villager trades, professions, or AI. Cancelled villager interactions are ignored.

Reputation is saved in the additive `regional_reputation` SQLite table; the table is created automatically without replacing existing activity or mission data. Existing `config.yml` files receive newly introduced defaults on startup while preserving existing values.

## Server-wide restoration challenges

Configure challenges under `challenges.definitions`. Only one challenge is active at a time; automatic selection begins after `auto-start-delay-seconds` and repeats after completion or expiry when `auto-start` is enabled. Admins can also start a configured challenge with `/envreality challenge start <id>`.

| Setting | Default | Effect |
| --- | ---: | --- |
| `challenges.enabled` | `true` | Enables manual and automatic challenges. |
| `challenges.auto-start` | `true` | Starts a configured challenge automatically when none is active. |
| `challenges.auto-start-delay-seconds` | `30` | Delay before automatic start or the next automatic challenge. |
| `challenges.rewards-enabled` | `false` | Enables the configured completion command; keep disabled unless rewards are intentionally configured. |
| `challenges.completion-rewards-enabled` | `true` | Gives eligible participants a random full stack and XP after the community goal completes. |
| `challenges.completion-reward-xp` | `25` | XP points granted to each eligible participant. |
| `challenges.completion-reward-items` | `OAK_SAPLING`, `BONE_MEAL`, `BREAD`, `EMERALD` | Item pool used to select one full stack for each eligible participant. Invalid/non-item entries are ignored. |

Each definition has a lowercase ID, `name`, `description`, `type`, `goal`, `duration-hours`, and optional `reward-command`. Supported types:

- `saplings`: `goal` counts successful sapling placements by players.
- `regions-restored`: `goal` counts distinct regions whose tree and wildlife health both reach `region-health-target` (1–100). A region enrolls only when a player successfully plants a sapling or breeds an animal there while at least one of its health scores is below the target. Subsequent successful restoration actions in that region contribute until it reaches the target.
- `wildlife-breeding`: `goal` counts successful, player-attributed animal breeding events. These also increase the region's wildlife health by `ecosystem.wildlife-gain-per-birth`.

Goals are limited to 1–1,000,000 actions (1–10,000 regions); durations are 1–87,600 hours. `reward-command` is a console command with `{player}` and `{challenge}` placeholders, dispatched only when `challenges.rewards-enabled: true`. Challenge rewards default to disabled.

Use `/envreality challenge` to view the current goal, progress, status, and time remaining. Players join the challenge with `/envreality challenge accept`; acceptance selects their current tracked region as their destination. The region center coordinates appear in chat and the action bar. For sapling and breeding goals, only qualifying actions within that region count for their contribution. For `regions-restored`, accept while standing in a region below the health target; the displayed region is a starting point, and restoration work in other regions can also count. `/envreality challenge top` lists player contributions. Admins need `envreality.admin` to start a challenge manually. Start, completion, and expiry broadcasts are configured with `messages.challenge-started`, `messages.challenge-completed`, and `messages.challenge-expired`; supported placeholders are `{name}`, `{goal}`, and (on completion) `{player}`.

Challenge progress and contributions are generated from successful events by accepted players; cancelled block-place and breeding events are ignored. Regions are enrolled lazily from successful restoration actions rather than by scanning the world. Challenge runs, accepted participants, contributions, and enrolled region state are saved in SQLite. Contributors receive one random full stack from `completion-reward-items` and `completion-reward-xp` XP points when the community goal completes. Rewards for offline contributors are delivered on their next login. These completion rewards are separate from the optional `rewards-enabled` console command. The additive `challenge_runs`, `challenge_contributions`, `challenge_regions`, and `challenge_participants` tables plus the region-health target column are created/migrated without replacing existing data.

Sapling and breeding challenge progress also follows `tracking.saplings-planted` and `tracking.wildlife-births`, respectively. Disable those tracking options to disable the corresponding event tracking, including challenge credit.

## Existing settings

- `region-size`: number of chunks along each side of a tracked region.
- `autosave-seconds`: interval for persisting pending activity and health changes.
- `tracking.*`: toggles for the existing activity event counters.
- `tracking.trees-cut`, `tracking.saplings-planted`, and `tracking.wildlife-kills`: gates for ecosystem and matching mission actions.
- `messages.prefix`: chat prefix used by Env Reality commands.
