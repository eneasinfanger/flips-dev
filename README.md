# FlipsDev

A development plugin for a local [Paper](https://papermc.io/) test server. It adds `/dev rebuild <plugin>` and
`/dev restart [plugin]` (op only). `/dev rebuild` builds a plugin's Maven or Gradle project and swaps the new version
into the running server, without a restart. `/dev restart` builds and restarts. Both work from inside the game or the
server console.

The FlipsDev jar is also the launcher that builds your plugins, deploys them to the test server and runs it. The plugin
only works when the server was started by the launcher.

## Requirements

FlipsDev requires [flips-commands](https://github.com/eneasinfanger/flips-commands) (the `FlipsCommands` plugin). Install
it on the test server too, otherwise FlipsDev will not load.

## Setup

1. Put `FlipsDev-<version>.jar` from the [releases](../../releases) and the `FlipsCommands` jar into the `plugins/`
   folder of your test server.
2. Start the server once with `java -jar <server jar>`, so Paper unpacks its libraries. The launcher reads its config
   with Paper's SnakeYAML from `libraries/`.

## Usage

Run the launcher from the test server directory (Java 25):

```bash
java -jar plugins/FlipsDev-<version>.jar [plugin | --no-build]
```

| Argument     | What it does                                                    |
|--------------|-----------------------------------------------------------------|
| *(none)*     | Build all plugins, deploy them, start the server                |
| `plugin`     | Build only that plugin, deploy it, start                        |
| `--no-build` | Start the server without building                               |

On the first run the launcher creates `testserver.yml` in the server directory and exits. List your plugin projects,
then run it again:

```yaml
# The server jar in this directory
server-jar: paper.jar
# Optional. With a JVM that supports -XX:+AllowEnhancedClassRedefinition (e.g. the JetBrains Runtime),
# the launcher adds that flag, so HotSwap can also change method signatures and add methods or fields.
#java: /path/to/java
#jvm-args: -Xmx1024M -Xms1024M -agentlib:jdwp=transport=dt_socket,server=y,suspend=n,address=*:5005
# The plugin projects (Maven or Gradle), absolute or relative to this directory. Use forward slashes.
# A module of a multi-module project is built from its root project.
plugins:
  - ../my-plugin
  - ../my-project/my-module
  # Optional per project: build replaces the build command (run in the project directory),
  # jars is the directory with the built plugin jars, relative to the project.
  - path: ../my-other-plugin
    build: ./gradlew shadowJar
    jars: build/libs
```

A plugin is named after the `name` in its `src/main/resources/plugin.yml` (or `paper-plugin.yml`), or after its
directory if the name is filled in by the build. When deploying, the launcher replaces the jars in `plugins/` that
contain a plugin with the same name. By default the server starts with a debugger on port 5005.

The server keeps the console. When it stops on its own, the launcher exits.

### Builds

Before a build, the launcher deletes the jars in the project's jar directory, so an outdated jar is never deployed.

- **Maven** (a `pom.xml`): `mvn clean package -DskipTests`, one run per root project. Jars come from `target/`.
- **Gradle** (`build.gradle(.kts)` or `settings.gradle(.kts)`): `assemble` with the root project's `gradlew`, or
  `gradle` from the `PATH`. The build is incremental, without `clean`. Jars come from `build/libs/`. A subproject is
  built through its task path (`:dir:subdir:assemble`), so it must use the default project directory layout. Otherwise,
  set `build` and `jars`.

Jars without a `plugin.yml` or `paper-plugin.yml` are ignored, as are `original-`, `-sources`, `-javadoc`, `-plain`,
`-dev` and `-dev-all` jars. If Shadow built both `X.jar` and `X-all.jar`, only `X-all.jar` is deployed.

### Updating FlipsDev itself

If FlipsDev is one of your plugin projects, a new build would replace the jar the launcher runs from. The launcher
overwrites its jar (keeping the file name), then exits instead of starting the server. Start it again. If the jar cannot
be overwritten, it tells you which jar to copy there. Unchanged builds are skipped, so a normal start does not stop.

## Commands

| Command                  | What it does                                                                        |
|--------------------------|-------------------------------------------------------------------------------------|
| `/dev rebuild <plugin>`  | Build the plugin, then hot reload it and the plugins that depend on it              |
| `/dev restart <plugin>`  | Build the plugin, then restart the server with the new jar                          |
| `/dev restart`           | Restart the server without building                                                 |

If the build fails, the server keeps running and the build output is in the launcher's console.

### Hot reload

`/dev rebuild` unloads the plugin and every plugin that depends on it (also through `softdepend`), copies the new jar
into `plugins/` and loads them again. Their commands, including CommandAPI commands, are removed and registered again.
This takes a few dozen milliseconds instead of a restart.

`/dev rebuild` refuses, before building, when the server cannot load one of the affected plugins while it runs:

- Paper plugins (`paper-plugin.yml`)
- FlipsDev itself, and plugins FlipsDev depends on (such as FlipsCommands)
- servers whose internals FlipsDev does not know (see below)

Use `/dev restart <plugin>` for those.

A hot reload only works well for plugins that clean up in `onDisable`: threads, static caches and connections that
outlive the plugin keep running and keep the old version in memory. Recipes the plugin added are not removed.

### HotSwap

For changes inside methods you don't need to rebuild at all. Attach your IDE's debugger to port 5005 and reload the
changed classes (in IntelliJ: Build Project, then reload the classes). Run the server on the
[JetBrains Runtime](https://github.com/JetBrains/JetBrainsRuntime) (`java:` in `testserver.yml`) to also add methods
and fields or change signatures. The launcher then enables `-XX:+AllowEnhancedClassRedefinition` automatically.
HotSwap does not run `onEnable` again, so new listeners or commands need `/dev rebuild`.

## How it works

The launcher starts the server with `-Dtestserver.plugins=<plugins>`. The plugin uses that for tab completion and to
detect the launcher. A command writes a request to `.server-request` in the server directory. The launcher builds while
the server keeps running and answers in `.server-result` (`ok`, or `failed` followed by messages):

- `build <plugin>`: on `ok` the result lists the built jars and the build time, and the plugin hot reloads the jars.
- `restart [plugin]`: on `ok` the plugin stops the server, and the launcher deploys the jar and starts it again.

A hot reload needs a few server internals that the API does not offer, e.g. to remove a plugin from the plugin manager.
They are only accessed through the `ServerInternals` interface, whose implementation is picked at startup by checking
which internals the server has. Supporting another server version only needs another implementation.

## Development / Building from source

```bash
mvn clean package
```

Pushing a tag like `v1.2.3` builds the plugin and creates a GitHub release with the jar.
