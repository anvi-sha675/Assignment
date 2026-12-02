# 16 — Build and installation

Getting the backend + console build running from a clean machine. Settings are described in
[17_CONFIGURATION_GUIDE.md](17_CONFIGURATION_GUIDE.md); running it in a shared environment
is [18_DEPLOYMENT_GUIDE.md](18_DEPLOYMENT_GUIDE.md).

---

## 1. Prerequisites

| Tool | Version | Check | Needed for |
|---|---|---|---|
| JDK | **21 or newer** | `java -version` must report 21+ | Building and running |
| MySQL | **8.0.16 or newer** (8.4 tested) | Must be reachable on port 3306 | Everything |
| PowerShell | Any (Windows) | | The helper scripts only |

Maven is **not** required — the wrapper (`mvnw`, `mvnw.cmd`) is committed. Node.js is not
required: there is no front end in this build.

> **Java 17 is not enough.** `UnsupportedClassVersionError … class file version 65.0` means
> the running JVM is older than 21. The project compiles with `--release 21`.

> **MySQL 8.0.16 is the floor** because it is the first version that *enforces* `CHECK`
> constraints. On an older server the schema appears to load but the integrity guarantees
> silently do not exist, and `Check constraint … is violated` on startup is the usual
> symptom of a near-miss version.

---

## 2. Create the databases

In a MySQL root session:

```sql
CREATE DATABASE los        CHARACTER SET utf8mb4;   -- the application
CREATE DATABASE los_verify CHARACTER SET utf8mb4;   -- the verification scenarios
CREATE DATABASE los_test   CHARACTER SET utf8mb4;   -- the automated tests

CREATE USER 'los'@'%' IDENTIFIED BY 'choose-a-strong-password';
GRANT ALL ON los.*        TO 'los'@'%';
GRANT ALL ON los_verify.* TO 'los'@'%';
GRANT ALL ON los_test.*   TO 'los'@'%';
```

No tables need to be loaded. Flyway creates the entire schema on first start —
`sql/schema.sql` is a **reference copy** of the same DDL, kept byte-identical with
`V1__schema.sql` and checked by a test.

Three separate schemas, deliberately: `los_verify` is reset at the start of every
verification run, and `los_test` is truncated between integration tests. Pointing either at
the application database would destroy data.

### 2.1 MySQL in Docker, if you prefer

```powershell
docker run -d --name los-mysql -p 127.0.0.1:3306:3306 -e MYSQL_ROOT_PASSWORD=change-me-root -e MYSQL_DATABASE=los -e MYSQL_USER=los -e MYSQL_PASSWORD=change-me-app -e TZ=Asia/Kolkata mysql:8.4 --character-set-server=utf8mb4 --collation-server=utf8mb4_0900_ai_ci --default-time-zone=+05:30
```

Then create the two extra schemas:

```powershell
docker exec los-mysql mysql -uroot -pchange-me-root -e "CREATE DATABASE IF NOT EXISTS los_verify CHARACTER SET utf8mb4; CREATE DATABASE IF NOT EXISTS los_test CHARACTER SET utf8mb4; GRANT ALL ON los_verify.* TO 'los'@'%'; GRANT ALL ON los_test.* TO 'los'@'%'; FLUSH PRIVILEGES;"
```

The application itself does not use containers; this is purely a convenient way to get a
MySQL 8 with the right character set and time zone.

---

## 3. Settings

Copy the template and fill it in, in the `backend/` folder:

```powershell
Copy-Item .env.example .env
```

```dotenv
DB_URL=jdbc:mysql://127.0.0.1:3306/los?useSSL=false&allowPublicKeyRetrieval=true&serverTimezone=Asia/Kolkata
DB_USER=los
DB_PASSWORD=choose-a-strong-password
VERIFY_DB_URL=jdbc:mysql://127.0.0.1:3306/los_verify?useSSL=false&allowPublicKeyRetrieval=true&serverTimezone=Asia/Kolkata
```

Then pick **one** of two ways to get a first user:

| Choice | Set | You get |
|---|---|---|
| **Demo system** (recommended for a first look) | `LOS_PROFILE=demo` and `DEMO_USER_PASSWORD=<10+ chars, upper, lower, digit, symbol>` | Sample customers and applications, plus one user per role |
| **Empty system** | `ADMIN_BOOTSTRAP_PASSWORD=<10+ chars, upper, lower, digit, symbol>` | One `ADMIN` who must change the password at first sign-in and then creates the other users |

For anything beyond a local demonstration also set `KYC_ENC_KEY` — the base64 of 32 random
bytes, which encrypts Aadhaar at rest:

```bash
openssl rand -base64 32
```

```powershell
[Convert]::ToBase64String((1..32 | ForEach-Object { Get-Random -Maximum 256 }))
```

> Keep `KYC_ENC_KEY` for the life of the database. Change it and previously stored Aadhaar
> numbers can no longer be decrypted.

`.env` is git-ignored and must never be committed. The run script also reads
`.env.local.sh` when `.env` does not exist. Full variable reference:
[17_CONFIGURATION_GUIDE.md](17_CONFIGURATION_GUIDE.md).

---

## 4. Build

From the `backend/` folder — **not** the repository root, or Maven cannot find the parent
POM:

```powershell
.\mvnw.cmd package
```

```bash
./mvnw package
```

Add `-DskipTests` to skip the test run, which needs `los_test` and the
`LOS_TEST_DB_*` variables.

Artefacts:

| Path | What |
|---|---|
| `loan-core/target/loan-core-1.0.0.jar` | The domain library |
| `loan-console/target/sanchay-los-console.jar` | The executable console application |

First build downloads dependencies and takes a few minutes; later builds are quick.

> On Windows, exit a running console (`0`) before rebuilding. A running instance holds the
> jar open and the build fails with *Unable to rename … sanchay-los-console.jar*.

---

## 5. Run

### 5.1 With the helper script (Windows)

```powershell
powershell -ExecutionPolicy Bypass -File scripts\windows\run-console.ps1
```

The script loads `.env`, verifies Java and that MySQL is reachable, builds the jar if it is
missing, and starts the console. Flags are passed through:

```powershell
powershell -ExecutionPolicy Bypass -File scripts\windows\run-console.ps1 --no-color
powershell -ExecutionPolicy Bypass -File scripts\windows\run-console.ps1 --no-utilities
```

### 5.2 By hand (any platform)

```bash
export DB_URL='jdbc:mysql://127.0.0.1:3306/los?useSSL=false&allowPublicKeyRetrieval=true&serverTimezone=Asia/Kolkata'
export DB_USER=los DB_PASSWORD='choose-a-strong-password'
export LOS_PROFILE=demo DEMO_USER_PASSWORD='Lending#Desk2026'
java -jar loan-console/target/sanchay-los-console.jar
```

`java -jar` does **not** read `.env`; export the variables or use the script.

### 5.3 What happens on first start

```
1. Read los.yml, resolving ${ENV:default} placeholders
2. Open the HikariCP pool (READ COMMITTED, size DB_POOL_SIZE)
3. Flyway: V1 schema, V2 reference data, V3 demo data (demo profile only)
4. Seed product rules v1 from los.products.* if product_config is empty
5. Create the bootstrap ADMIN, or the demo users, if no users exist
6. Start the utility scheduler (unless --no-utilities)
7. Show the sign-in prompt
```

Expected first screen:

```
Sanchay LOS  console  |  profile demo
User code:
```

If it says `profile dev` when you expected `demo`, the `.env` was not read — check that
`LOS_PROFILE=demo` is present and that you started through the script.

Sign in, and press `0` to exit. The console guide is
[10_CLI_USER_GUIDE.md](10_CLI_USER_GUIDE.md).

---

## 6. Verify the installation

| # | Check | Expected |
|---|---|---|
| 1 | The console starts and shows the right profile | `Sanchay LOS  console  |  profile demo` |
| 2 | Sign in as `ADMIN` | The main menu, with the business date in the header |
| 3 | `8` → `3` View product config | PERSONAL and EDUCATION, version 1 |
| 4 | `D` Dashboard | Pipeline counts (populated in the demo profile) |
| 5 | `9` → `2` Verification scenarios (demo, `ADMIN`) | `14 / 14 passed` |
| 6 | `7` Utilities | Both utilities with a schedule and a next-run time |
| 7 | Tables exist | `SHOW TABLES IN los;` lists sixteen tables plus `flyway_schema_history` |
| 8 | Automated tests | `BUILD SUCCESS`, 174 + 2 tests — see [14_TEST_STRATEGY.md](14_TEST_STRATEGY.md) |

---

## 7. Directory layout after a first run

```
backend/
├── .env                              your settings (git-ignored)
├── data/
│   ├── documents/                    Application Form PDFs
│   ├── exports/                      report CSVs, receipt PDFs, pending-reviews CSV
│   └── logs/console.log              Logback output
├── loan-core/target/
└── loan-console/target/sanchay-los-console.jar
```

`data/` is created on demand and its location is configurable with `LOS_DOCUMENTS_DIR`,
`LOS_EXPORTS_DIR` and `LOS_LOG_DIR`.

---

## 8. Upgrading an existing installation

1. Exit every running console.
2. Pull the new source and run `.\mvnw.cmd package` from `backend/`.
3. Start the console. Flyway applies any new migration automatically and records it in
   `flyway_schema_history`.
4. Keep the **same** `KYC_ENC_KEY`, or stored Aadhaar numbers become undecryptable.

Migrations are forward-only; there is no down-migration. Take a dump before a schema change
in an environment whose data matters.

---

## 9. Uninstalling

```sql
DROP DATABASE los;
DROP DATABASE los_verify;
DROP DATABASE los_test;
DROP USER 'los'@'%';
```

Then delete the `data/` folder and the build output. Nothing is installed outside the
project directory and the database.

Related: [17_CONFIGURATION_GUIDE.md](17_CONFIGURATION_GUIDE.md) · [18_DEPLOYMENT_GUIDE.md](18_DEPLOYMENT_GUIDE.md) · [19_TROUBLESHOOTING.md](19_TROUBLESHOOTING.md)
