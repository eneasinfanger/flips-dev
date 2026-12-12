# FlipsDev

A development plugin for the local test server. It adds `/dev rebuild <plugin>` (build, then hot reload without restart) and `/dev restart [plugin]` (optionally build, then restart), op only. It only works when the server was started by `tools/TestServer.java`, which is run from the server directory and reads the plugin projects from `testserver.yml` there. Unit tests cover the logic that runs without a server.

## Releases

Pushing a tag like `v1.2.3` runs `.github/workflows/release.yml`, which builds the plugin and creates a GitHub release with `FlipsDev-<tag>.jar` and `TestServer.java`.

## How it talks to the script

- The script starts the server with `-Dtestserver.plugins=<comma-separated plugin names>`. The plugin uses it for tab completion and to detect that the script is running.
- It also passes `-Dtestserver.protocol=<n>`. The `PROTOCOL` constants in the script and in `TestServerLink` must be raised together whenever the request/result format changes. On a mismatch the plugin only logs a warning on startup and still tries requests.
- `TestServerLink` writes the request to `.server-request` in the server directory. The script builds while the server keeps running and writes `.server-result`: `ok`, or `failed` followed by message lines.
- `build <plugin>`: `ok` is followed by `jar <path>` lines, and the plugin hot reloads them. `restart [plugin]`: on `ok` the plugin shuts the server down, and the script deploys the jar and starts the server again. If the server stops without a pending restart, the script exits.
- `testserver.yml` is parsed by a small parser in the script (a fixed YAML subset), since the script has no dependencies.

## Hot reload (`reload` package)

- `HotReloader` uses only the API, plus `ServerInternals` for what the API lacks (forgetting a plugin, removing and re-registering Brigadier commands, metadata, syncing commands). Implementations are listed in `ServerInternals.IMPLEMENTATIONS` and picked by resolving their reflection at startup. All server reflection belongs in an implementation, never in `HotReloader`.
- `CommandApiInternals` cleans the CommandAPI's own dispatchers and its list of registered commands. Never use `CommandAPI.unregister` for this: it replays the removal on every datapack reload and would remove the reloaded plugin's commands.
- After a Paper or CommandAPI update, check that `PaperInternals` and `CommandApiInternals` still resolve (the startup log names the implementation), and that repeated reloads don't keep old `PluginClassLoader`s alive (`jcmd <pid> GC.class_histogram`).
