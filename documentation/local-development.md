# Local development

[Developer home](README.md) | [System architecture](architecture/system.md) | [Platform](architecture/platform.md)

**You need:** Docker with Compose, JDK 25, Maven, and Node.js 22. Check that `mvn --version` reports Java 25.

## Start the full stack

Run commands from the repository root. Use a fresh local database for a first install.

### 1. Configure (once)

1. Copy [`.env.example`](../.env.example) to `.env` and fill in local values. Never commit it. To get [test accounts](#test-accounts), change `APP_AUTH_FLYWAY_LOCATIONS` as shown there.
2. Start Gitea: `docker compose up -d gitea-db gitea-server`.
3. Follow the [Gitea setup](../backend-config/README.md#1-gitea-setup-steps-one-time) to publish the YAML files from `backend-config/`.
4. Set the three `SPRING_CLOUD_CONFIG_SERVER_GIT_*` values in `.env`. Use the in-container Gitea address shown in `.env.example`, not `localhost`.

### 2. Build

The Docker images copy built artifacts, so build first and after every code change.

```powershell
mvn -f backend\pom.xml clean package -DskipTests
Push-Location frontend
npm ci
npm run build:prod
Pop-Location
```

### 3. Start

Start in this order. Gene-service needs the replica, and analytics needs the tables that gene-service creates. Smaller groups also avoid health-check timeouts on a cold start.

```powershell
docker compose up -d --wait postgres-replica
docker compose up -d --build --wait gene-service
docker compose up -d --build --wait auth-service audit-service
docker compose up -d --build --wait analytics-service import-service export-service
docker compose up -d --build --wait
```

Open `http://localhost`. Gateway health is at `http://localhost:8080/actuator/health`. Stop with `docker compose stop`, which keeps your data.

### Test accounts

Test accounts are off by default, because their passwords are public. To create them on your own machine, set this in `.env` before you start auth-service:

```properties
APP_AUTH_FLYWAY_LOCATIONS=classpath:db/migration,classpath:db/dev
```

| Username | Role |
|---|---|
| `user_test` | USER |
| `admin_test` | ADMIN, needed for import |

Their passwords are in a comment in the [seed script](../backend/services/auth-service/src/main/resources/db/dev/afterMigrate__test_accounts.sql). Never enable them on a shared environment: [create an admin](services/auth-service.md#create-the-first-admin) instead.

If the accounts disappeared after an update, publish the current `backend-config/auth-service.yml` to Gitea, set the variable, and recreate auth-service with `docker compose up -d auth-service`.

The catalog starts empty. Sign in as `admin_test` and import a `.dat` file or a saved filter, or switch the data provider to UniProt to browse without importing.

## Work on one part

| Task | Command |
|---|---|
| Frontend with hot reload | `npm start` in `frontend/`, then `http://localhost:4200`. The gateway must be running on port 8080 |
| Rebuild one service | `mvn -f backend\pom.xml -pl services/gene-service -am package -DskipTests`, then `docker compose up -d --build gene-service` |
| Apply a `backend-config/` change | Push it to Gitea, then `docker compose restart <service>` |

## Test

| Scope | Command |
|---|---|
| All backend tests (same as CI) | `mvn -f backend\pom.xml test` |
| One backend service | `mvn -f backend\pom.xml -pl services/gene-service -am test` |
| Frontend unit tests (same as CI) | `npm test` in `frontend/` |
| Frontend coverage | `npm run coverage` in `frontend/` |
| End-to-end tests | `npm run test:e2e` in `frontend/` |

Backend integration tests use containers, so keep Docker running. CI is defined in [app-tests.yml](../.github/workflows/app-tests.yml).

## Troubleshooting

| Symptom | Check |
|---|---|
| A service does not start | `docker compose ps -a`, then `docker compose logs <service>` |
| First start fails | Look at `postgres-replica`, `config-server`, `gene-service`, then `analytics-service`, in that order |
| Config change has no effect | It must be pushed to Gitea; the checkout is not read |
| Flyway reports a checksum or history error | The database was created by an older migration set; use a fresh local one |
| Dashboard numbers are old | [Why are the numbers stale?](services/analytics-service.md#why-are-the-numbers-stale) |

### Port conflicts

`POSTGRES_PORT` and `SERVER_PORT_FRONTEND` change only the host port. Leave `SERVER_PORT_API_GATEWAY` at `8080`: it also changes the port inside the container, where nginx and the health check expect 8080. To publish the gateway elsewhere, use a local Compose override with `ports: !override ["127.0.0.1:18080:8080"]`, include it in every Compose command, and update the target in the [dev proxy](../frontend/proxy.conf.json).

### Helper scripts

In [`devops/scripts/`](../devops/scripts/), only `build-all.sh` is up to date. The others predate the current service list: `run-all-docker.sh` leaves out audit-service and starts analytics before gene, `build-module.sh` does not know audit-service, `start-dev.sh` starts only gene-service, and `db-migrate.sh` points to a folder that does not exist. Use the commands above instead ([GAP-11](known-gaps.md#gap-11)).
