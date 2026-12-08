# FlipsDev

A development plugin for a local [Paper](https://papermc.io/) test server. It adds `/dev rebuild [module]` and
`/dev restart` (op only). The server rebuilds your Maven project, swaps in the new plugin jars and restarts, all from
inside the game or the server console.

It works together with `TestServer.java`, a single-file script that builds your plugins, deploys them to the test
server and runs it. The plugin only works when the server was started by that script.

## Requirements

FlipsDev requires [flips-commands](https://github.com/eneasinfanger/flips-commands) (the `FlipsCommands` plugin). Install
it on the test server too, otherwise FlipsDev will not load.

## Setup

Both files are attached to every [release](../../releases).

1. Put `FlipsDev-<version>.jar` and the `FlipsCommands` jar into the `plugins/` folder of your test server.
2. Copy `TestServer.java` into your project, for example to `tools/TestServer.java`.
3. Add `testserver.properties` to your `.gitignore`. The script creates it in your project root and it is specific to
   your machine.

## Usage

Run the script from your project root, the directory with the Maven `pom.xml` (Java 25, no compile step):

```bash
java tools/TestServer.java [module | --no-build]
```

| Argument     | What it does                                                          |
|--------------|-----------------------------------------------------------------------|
| *(none)*     | Clean build of all modules, deploy all plugins, start the server      |
| `module`     | Build only that module (and its dependencies), deploy it, start      |
| `--no-build` | Start the server without building                                     |

On the first run the script creates `testserver.properties` in the working directory and exits. Set `server.dir` (the
directory with your server jar), then run it again:

```properties
# Required: server directory, absolute or relative to the project root. Use forward slashes.
server.dir=testing
# Optional:
#server.jar=server.jar
#jvm.args=-Xmx1024M -Xms1024M -agentlib:jdwp=transport=dt_socket,server=y,suspend=n,address=*:5005
#java=/path/to/java
```

The modules are read from the `<modules>` of your `pom.xml`. A jar counts as a plugin when it contains a `plugin.yml`
or `paper-plugin.yml`, so a new module needs no extra setup. By default the server starts with a debugger on port 5005.

The server keeps the console. When it stops on its own, the script exits.

## Commands

| Command                | What it does                                                              |
|------------------------|---------------------------------------------------------------------------|
| `/dev rebuild`         | Rebuild all modules, then restart the server with the new jars            |
| `/dev rebuild <module>`| Rebuild one module (and its dependencies), then restart                   |
| `/dev restart`         | Restart the server without building                                       |

If the build fails, the server keeps running and the build output is in the script's console.

## How it works

The script starts the server with `-Dtestserver.modules=<modules>`. The plugin uses that for tab completion and to
detect the script. A command writes a request to `.server-request` in the server directory. The script builds while the
server keeps running and answers in `.server-result` (`ok`, or `failed` followed by messages). On `ok` the plugin stops
the server, and the script deploys the jars and starts it again.

## Development / Building from source

```bash
mvn clean package -DskipTests
```

Pushing a tag like `v1.2.3` builds the plugin and creates a GitHub release with the jar and `TestServer.java`.
