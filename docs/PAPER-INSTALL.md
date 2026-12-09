# Install Env Reality on Paper 1.21.x

1. Back up your server and stop Paper.
2. Ensure the server uses Java 21 and Paper 1.21.x.
3. Copy `env-reality-1.0.0.jar` into `<server>/plugins/`.
4. Start Paper and confirm the enable message in console.
5. Test `/envreality help`, `/envreality inspect`, `/envreality missions`, `/envreality reputation`, `/envreality challenge`, and `/envreality challenge top`.
6. Edit `plugins/EnvReality/config.yml` if needed. The SQLite database is `plugins/EnvReality/env-reality.db`.
7. Existing Env Reality databases are upgraded automatically on startup; back up the database before upgrading.
8. Configure ecosystem, mission, reputation, villager dialogue, and restoration challenge settings in `config.yml`; see [CONFIGURATION.md](CONFIGURATION.md).
9. Try `/envreality home set`, visit a village with villagers loaded nearby, and use `/envreality area` and `/envreality tasks` to verify area tracking and task status. See [CONFIGURATION.md](CONFIGURATION.md) for all detection and reward options.
10. For a practical feature and performance playtest, follow the repository's [PluginOverview.md](../PluginOverview.md) checklist.

## Java + Bedrock

Install and configure Geyser on Paper. Install Floodgate if required for your Bedrock authentication setup. Env Reality itself needs only the one JAR in `plugins/`; it receives normal server-side events from both Java and Geyser-connected Bedrock players.
