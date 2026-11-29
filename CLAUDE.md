# FlipsDev

A development plugin for the local test server. It adds `/dev rebuild [module]` and `/dev restart` (op only) and only works when the server was started by `tools/TestServer.java` in the parent repo. There are no tests.

## How it talks to the script

- The script starts the server with `-Dtestserver.modules=<comma-separated modules>`. The plugin uses it for tab completion and to detect that the script is running.
- `TestServerLink` writes the request (`rebuild [module]` or `restart`) to `.server-request` in the server directory. The script builds while the server keeps running and writes `.server-result`: `ok`, or `failed` followed by message lines.
- On `ok` the plugin shuts the server down. The script then deploys the jars and starts the server again. If the server stops without a pending result, the script exits.
