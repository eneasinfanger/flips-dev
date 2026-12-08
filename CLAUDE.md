# FlipsDev

A development plugin for the local test server. It adds `/dev rebuild [module]` and `/dev restart` (op only) and only works when the server was started by `tools/TestServer.java` (kept in this repo, run it from the Maven project root, e.g. `java ../FlipsDev/tools/TestServer.java` from `plugins/Flips`). There are no tests.

## Releases

Pushing a tag like `v1.2.3` runs `.github/workflows/release.yml`, which builds the plugin and creates a GitHub release with `FlipsDev-<tag>.jar` and `TestServer.java`. To use it, put the jar into the test server's `plugins/`, copy `TestServer.java` into your project (e.g. `tools/`) and add `testserver.properties` to its `.gitignore`.

## How it talks to the script

- The script starts the server with `-Dtestserver.modules=<comma-separated modules>`. The plugin uses it for tab completion and to detect that the script is running.
- It also passes `-Dtestserver.protocol=<n>`. The `PROTOCOL` constants in the script and in `TestServerLink` must be raised together whenever the request/result format changes. On a mismatch the plugin only logs a warning on startup and still tries requests.
- `TestServerLink` writes the request (`rebuild [module]` or `restart`) to `.server-request` in the server directory. The script builds while the server keeps running and writes `.server-result`: `ok`, or `failed` followed by message lines.
- On `ok` the plugin shuts the server down. The script then deploys the jars and starts the server again. If the server stops without a pending result, the script exits.
