# FlipsDev

A development plugin for the local test server. It adds `/dev rebuild <plugin>` (build, then hot reload without restart) and `/dev restart [plugin]` (optionally build, then restart), op only. The same jar is the launcher (`java -jar plugins/FlipsDev.jar` from the server directory), which builds Maven/Gradle plugin projects from `testserver.yml`, deploys them and runs the server. Unit tests cover the logic that runs without a server.

## Releases

Pushing a tag like `v1.2.3` runs `.github/workflows/release.yml`, which builds the plugin and creates a GitHub release with `FlipsDev-<tag>.jar`.

## Launcher (`testserver` package)

- `testserver` and `common` must never use Bukkit, Paper or FlipsLoader classes: they don't exist outside the server.
- `testserver.yml` is read with the SnakeYAML jar Paper unpacks into `libraries/`, through its own class loader and reflection.
- The launcher passes `-Dtestserver.plugins=<names>` (tab completion, detection). Requests and results go through `.server-request` / `.server-result` (`common.Link`, `common.LinkResult`).
- When a build would replace the launcher's own jar, it is overwritten (in place on Windows) and the launcher exits right away without loading more classes from it.

## Hot reload (`reload` package)

- `HotReloader` uses only the API, plus `ServerInternals` for what the API lacks (forgetting a plugin, removing and re-registering Brigadier commands, metadata, syncing commands). Implementations are listed in `ServerInternals.IMPLEMENTATIONS` and picked by resolving their reflection at startup. All server reflection belongs in an implementation, never in `HotReloader`.
- `CommandApiInternals` cleans the CommandAPI's own dispatchers and its list of registered commands. Never use `CommandAPI.unregister` for this: it replays the removal on every datapack reload and would remove the reloaded plugin's commands.
- After a Paper or CommandAPI update, check that `PaperInternals` and `CommandApiInternals` still resolve (the startup log names the implementation), and that repeated reloads don't keep old `PluginClassLoader`s alive (`jcmd <pid> GC.class_histogram`).
