# 19 — Installation and setup

Getting the web build running from a clean machine. Settings are catalogued in
[20_CONFIGURATION_GUIDE.md](20_CONFIGURATION_GUIDE.md); shared environments are
[21_DEPLOYMENT_GUIDE.md](21_DEPLOYMENT_GUIDE.md).

---

## 1. Prerequisites

| Tool | Version | Check | Needed for |
|---|---|---|---|
| **JDK** | **21 or newer** | `java -version` must report 21+ | Building and running |
| **MySQL** | **8.0.16 or newer** (8.4 tested) | Must be reachable on port 3306 | Everything |
| **Node.js** | 22 LTS | `node -v` | **Only** for front-end hot-reload development |

Maven is **not** required — the wrapper (`mvnw`, `mvnw.cmd`) is committed. Node is not
required to build the jar either: `frontend-maven-plugin` installs its own Node inside the
Maven build.

> **Java 17 is not enough.** `UnsupportedClassVersionError … class file version 65.0` means
> the running JVM is older than 21.

> **MySQL 8.0.16 is the floor** because it is the first version that *enforces* `CHECK`
> constraints. On an older server the schema appears to load but the integrity guarantees
> silently do not exist; `Check constraint … is violated` on startup is the usual symptom of
> a near-miss version.

---

## 2. Create the databases

In a MySQL root session:

```sql
CREATE DATABASE los        CHARACTER SET utf8mb4;   -- the application
CREATE DATABASE los_verify CHARACTER SET utf8mb4;   -- the Verification Center
CREATE DATABASE los_test   CHARACTER SET utf8mb4;   -- core and console tests
CREATE DATABASE los_web    CHARACTER SET utf8mb4;   -- web API tests

CREATE USER 'los'@'%' IDENTIFIED BY 'choose-a-strong-password';
GRANT ALL ON los.*        TO 'los'@'%';
GRANT ALL ON los_verify.* TO 'los'@'%';
GRANT ALL ON los_test.*   TO 'los'@'%';
GRANT ALL ON los_web.*    TO 'los'@'%';
```

No tables need loading: **Flyway creates the entire schema on first start**.
`backend/sql/schema.sql` is a reference copy of the same DDL, kept byte-identical with
`V1__schema.sql` and checked by a test.

Four separate schemas, deliberately: `los_verify` is **reset at the start of every
verification run**, and `los_test` / `los_web` are **truncated between tests**. Pointing any
of them at the application database would destroy data.

### 2.1 MySQL in Docker, if you prefer

The project does not use containers, but this is a convenient way to get a MySQL 8 with the
right character set and time zone:

```powershell
docker run -d --name los-mysql -p 127.0.0.1:3306:3306 -e MYSQL_ROOT_PASSWORD=change-me-root -e MYSQL_DATABASE=los -e MYSQL_USER=los -e MYSQL_PASSWORD=change-me-app -e TZ=Asia/Kolkata mysql:8.4 --character-set-server=utf8mb4 --collation-server=utf8mb4_0900_ai_ci --default-time-zone=+05:30
```

```powershell
docker exec los-mysql mysql -uroot -pchange-me-root -e "CREATE DATABASE IF NOT EXISTS los_verify CHARACTER SET utf8mb4; CREATE DATABASE IF NOT EXISTS los_test CHARACTER SET utf8mb4; CREATE DATABASE IF NOT EXISTS los_web CHARACTER SET utf8mb4; GRANT ALL ON los_verify.* TO 'los'@'%'; GRANT ALL ON los_test.* TO 'los'@'%'; GRANT ALL ON los_web.* TO 'los'@'%'; FLUSH PRIVILEGES;"
```

---

## 3. Settings

Copy the template in the project folder and fill it in:

```powershell
Copy-Item .env.example .env
```

```dotenv
DB_URL=jdbc:mysql://127.0.0.1:3306/los?useSSL=false&allowPublicKeyRetrieval=true&serverTimezone=Asia/Kolkata
DB_USER=los
DB_PASSWORD=choose-a-strong-password
VERIFY_DB_URL=jdbc:mysql://127.0.0.1:3306/los_verify?useSSL=false&allowPublicKeyRetrieval=true&serverTimezone=Asia/Kolkata
SPRING_PROFILES_ACTIVE=demo
LOS_PROFILE=demo
DEMO_USER_PASSWORD=Lending#Desk2026
```

Then pick **one** way to get a first user:

| Choice | Set | You get |
|---|---|---|
| **Demo system** (recommended for a first look) | `SPRING_PROFILES_ACTIVE=demo`, `LOS_PROFILE=demo`, `DEMO_USER_PASSWORD` | Sample customers and applications, plus one user per role |
| **Empty system** | `ADMIN_BOOTSTRAP_PASSWORD` | One `ADMIN` who must change the password at first sign-in and then creates the other users |

Set both profile variables to the same value: `SPRING_PROFILES_ACTIVE` is read by Spring,
`LOS_PROFILE` by the core.

For anything beyond a local demonstration also set `KYC_ENC_KEY` — the base64 of 32 random
bytes, which encrypts Aadhaar at rest. It is **mandatory** in the production profile:

```bash
openssl rand -base64 32
```

```powershell
[Convert]::ToBase64String((1..32 | ForEach-Object { Get-Random -Maximum 256 }))
```

> Keep `KYC_ENC_KEY` for the life of the database. Change it and previously stored Aadhaar
> numbers can no longer be decrypted; there is no rotation mechanism.

`.env` is git-ignored and must never be committed. Full reference:
[20_CONFIGURATION_GUIDE.md](20_CONFIGURATION_GUIDE.md).

---

## 4. Build

From `backend/` — **not** the project root, or Maven cannot find the parent POM:

```powershell
cd backend; .\mvnw.cmd -Pweb -DskipTests package
```

```bash
cd backend && ./mvnw -Pweb -DskipTests package
```

`-Pweb` adds `../frontend` and `loan-web` to the build. The front end is built inside Maven
(its own Node is installed locally), so you need no separate npm step.

| Artefact | What |
|---|---|
| `loan-web/target/sanchay-los.jar` | **Executable: the API and the UI in one jar** (~58 MB) |
| `loan-console/target/sanchay-los-console.jar` | The console application (~30 MB) |
| `loan-core/target/loan-core-1.0.0.jar` | The domain library |

| Flag | Effect |
|---|---|
| `-DskipTests` | Skip the test run (which needs `los_test` / `los_web`) |
| `-DskipFrontend=true` | Skip the front-end build — useful when only the server changed |
| *(omit `-Pweb`)* | Build only the core and the console |

> **Use `clean` for any build you intend to run or ship.** `-DskipFrontend=true` leaves an
> empty `loan-frontend` jar in `target/`, and a later `package` without `clean` will happily
> embed that stale, empty jar — producing a `sanchay-los.jar` that serves the API but **no
> UI at all**, with no warning. `.\mvnw.cmd -Pweb clean package` rebuilds the bundle and
> embeds it properly. To confirm, the packaged `BOOT-INF/lib/loan-frontend-1.0.0.jar` should
> be around 1.3 MB and contain `static/index.html`; a 2 KB one means the UI is missing.

A full `clean package -Pweb` takes roughly two and a half minutes, most of it the Vite
build. It also runs the front-end unit tests as part of the reactor. First build downloads
dependencies and Node; later builds are quicker.

The Vite step prints a warning that the main chunk is larger than 900 kB (it is about
962 kB, 276 kB gzipped). That is informational — the threshold is set deliberately low in
`vite.config.ts` — and the build still succeeds.

> On Windows, stop a running application or console before rebuilding — a running process
> holds the jar open and the build fails with *Unable to rename …*.

---

## 5. Run

### 5.1 The web application

```powershell
powershell -ExecutionPolicy Bypass -File backend\scripts\windows\run-backend.ps1
```

The script loads `.env`, checks Java and that MySQL is reachable, then starts the jar.
Or directly, with the variables exported:

```bash
set -a; . ./.env; set +a
java -jar backend/loan-web/target/sanchay-los.jar
```

Open **http://localhost:8080**. The same jar serves the UI and the API, so there is nothing
else to start.

> `java -jar` on its own does **not** read `.env`. Use the script or export the variables.

### 5.2 Front-end development with hot reload

With the backend already running, in a second terminal:

```powershell
cd frontend; npm ci; npm run dev
```

Open **http://localhost:5173**. Vite proxies `/api` and `/actuator` to port 8080 (set
`BACKEND_PORT` if the backend is elsewhere). Edits appear instantly; this is for development
only — the packaged jar needs neither Vite nor Node.

### 5.3 The console, over the same database

```powershell
powershell -ExecutionPolicy Bypass -File backend\scripts\windows\run-console.ps1 --no-utilities
```

Pass `--no-utilities` so the schedulers run in the web application only. Guide:
[`../../backend/docs/10_CLI_USER_GUIDE.md`](../../backend/docs/10_CLI_USER_GUIDE.md).

### 5.4 What happens on first start

```
1. Read los.yml and application.yml, resolving ${ENV:default}
2. Open the HikariCP pool (READ COMMITTED)
3. Flyway: V1 schema, V2 reference data, V3 demo data (demo profile only)
4. Seed product rules v1 from los.products.* if product_config is empty
5. Create the bootstrap ADMIN, or the demo users, if no users exist
6. Start the utility scheduler (unless disabled)
7. Start the HTTP server on PORT (default 8080)
```

---

## 6. Verify the installation

| # | Check | Expected |
|---|---|---|
| 1 | `GET http://localhost:8080/actuator/health` | `{"status":"UP"}` |
| 2 | Open `http://localhost:8080` | The landing page (signed out) or the dashboard |
| 3 | Sign in | The dashboard, with the business date in the top bar |
| 4 | `SHOW TABLES IN los;` | Sixteen tables plus `flyway_schema_history` |
| 5 | `SELECT * FROM flyway_schema_history;` | `V1` and `V2` applied; `V3` only in the demo profile |
| 6 | `http://localhost:8080/swagger-ui.html` | The API browser (not in the production profile) |
| 7 | Administration → Product rules | Version 1 of both products |
| 8 | `/verification` as `ADMIN` (demo) | **14 / 14 passed** |
| 9 | Utilities | Both utilities with a schedule and a next-run time |
| 10 | Tests | See [16_TEST_STRATEGY.md](16_TEST_STRATEGY.md) §6 |

---

## 7. Directory layout after a first run

```
.
├── .env                                    your settings (git-ignored)
├── backend/
│   ├── loan-web/target/sanchay-los.jar
│   ├── loan-console/target/sanchay-los-console.jar
│   └── data/
│       ├── documents/                      Application Form PDFs
│       ├── exports/                        report CSVs, receipt PDFs, pending-reviews CSV
│       └── logs/
└── frontend/
    ├── node_modules/
    └── dist/                               the built SPA (also packaged into the jar)
```

`data/` is created on demand; its location is set by `LOS_DOCUMENTS_DIR`,
`LOS_EXPORTS_DIR` and `LOS_LOG_DIR`. Relative paths resolve against the working directory,
which is why the helper scripts set it.

---

## 8. Common first-run problems

| Symptom | Fix |
|---|---|
| `UnsupportedClassVersionError … 65.0` | Install JDK 21 and make sure `java -version` agrees in this terminal |
| Maven cannot find the parent POM | Run Maven from `backend/`, not the project root |
| `Port 8080 already in use` | Set `PORT`; for front-end development set `BACKEND_PORT` to match |
| `'vite' is not recognized` | Run `npm ci` in `frontend/` first |
| Sign-in page loads but signing in fails in dev mode | The backend is not running, or `BACKEND_PORT` points at the wrong port |
| `Check constraint … is violated` on startup | MySQL older than 8.0.16 — upgrade |
| Nobody can sign in on a fresh database | Set `ADMIN_BOOTSTRAP_PASSWORD` (10+ characters, upper, lower, digit, symbol) and restart |
| The demo password stopped working | Demo users are created only when missing, so they kept their old password. Reset the user as `ADMIN`, or start from an empty database |
| *Security token missing or expired* | The CSRF cookie expired with the session — reload the page |
| The Verification Center says access denied | Create `los_verify` and grant the application user `ALL` on it |
| Tests fail with `Access denied` or `Unknown database` | Create `los_test` and `los_web` and set `LOS_TEST_DB_PASSWORD` |

More in [22_TROUBLESHOOTING.md](22_TROUBLESHOOTING.md).

---

## 9. Upgrading an existing installation

1. Stop the application (and any console).
2. Pull the new source and run `.\mvnw.cmd -Pweb -DskipTests package` from `backend/`.
3. Start the jar. Flyway applies any new migration and records it in
   `flyway_schema_history`.
4. Keep the **same** `KYC_ENC_KEY`.
5. Hard-refresh the browser once. Assets are content-hashed and cached for a year, but
   `index.html` is not cached, so a new build is normally picked up automatically.

Migrations are forward-only; there is no down migration. Take a dump before a schema change
in an environment whose data matters.

---

## 10. Uninstalling

```sql
DROP DATABASE los;
DROP DATABASE los_verify;
DROP DATABASE los_test;
DROP DATABASE los_web;
DROP USER 'los'@'%';
```

Then delete `backend/data/`, the Maven `target/` folders and `frontend/node_modules/`.
Nothing is installed outside the project directory and the database.

Related: [20_CONFIGURATION_GUIDE.md](20_CONFIGURATION_GUIDE.md) · [21_DEPLOYMENT_GUIDE.md](21_DEPLOYMENT_GUIDE.md) · [22_TROUBLESHOOTING.md](22_TROUBLESHOOTING.md)
