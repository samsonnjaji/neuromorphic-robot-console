# Run an NRC server

One container serves the API and the web client. PostgreSQL stores experiments. Object storage is optional and is needed only for recordings uploaded by the edge gateway.

1. Build the server from the repository root:

   ```powershell
   .\gradlew.bat :platform-api:installDist
   ```

2. Create `deploy/server/.env` with your own values. It is ignored by Git. The token must be 24 to 256 characters from letters, digits, `.`, `_`, `~` and `-`.

   ```text
   NRC_DB_CREDENTIAL=
   NRC_API_TOKEN=
   ```

3. Start it, then open `http://localhost:8080` and enter the token in Settings:

   ```powershell
   docker compose -f deploy/server/compose.yaml up -d --build
   ```

The port is published on this machine only. To let other machines connect, put a reverse proxy with a TLS certificate (Caddy, nginx, Traefik) in front and forward the original `Host` header. If the proxy also sends `X-Forwarded-Proto`, as most do, the server moves plain `http://` visitors to `https://`. The apps refuse plain `http://` for remote servers because it would expose the access token.

## Connect a robot

Run the [edge gateway](../../services/edge-gateway/README.md) on the robot, or on a computer in the same ROS 2 network, with the server's address and token. The robot then appears in the app under Settings.

## Back up

Experiments live in the `nrc-server-postgres` volume. Back them up with:

```powershell
docker compose -f deploy/server/compose.yaml exec -T postgres pg_dump -U nrc -Fc -f /tmp/nrc.dump nrc
```

```powershell
docker compose -f deploy/server/compose.yaml cp postgres:/tmp/nrc.dump ./nrc.dump
```

Missions recorded in the apps stay on each device. Export the ones you need to keep.

## Configuration

| Variable | Purpose |
| --- | --- |
| `NRC_API_TOKEN` | Shared access token. Required whenever `NRC_API_HOST` is not a loopback address; the server will not start without it. |
| `NRC_API_HOST`, `NRC_API_PORT` | Listen address. Defaults to `127.0.0.1:8080` outside the container. |
| `NRC_WEB_DIR` | Folder with the web client. Leave unset to serve the API only. |
| `NRC_DATABASE_URL`, `NRC_DATABASE_USER`, `NRC_DATABASE_PASSWORD` | PostgreSQL. Required; the server will not start without it. |
| `NRC_LOG_LEVEL` | `INFO` by default. |

`GET /api/v1/health` reports that the process is up. `GET /api/v1/ready` returns 503 when the database is unreachable. Neither needs a token.

## Limits

- Everyone with the token has full access. There are no user accounts, roles or organisations yet.
- Live telemetry fan-out is in memory, so run one API instance.
