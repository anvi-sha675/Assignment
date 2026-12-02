# 18 — Deployment guide

Running the backend + console build somewhere other than a developer's laptop.

---

## 1. Topology

The console is an **operator-run terminal application**, not a server. There is no listening
port and nothing to reverse-proxy. Each operator runs their own instance against the shared
database.

```mermaid
flowchart LR
    O1["Operator 1<br/>console instance<br/>(utilities ON)"] --> DB[("MySQL 8<br/>los")]
    O2["Operator 2<br/>console instance<br/>--no-utilities"] --> DB
    O3["Operator 3<br/>console instance<br/>--no-utilities"] --> DB
    O1 --> FS["data/<br/>documents, exports, logs"]
    O2 --> FS
    O3 --> FS
    DB --- V[("los_verify<br/>non-production only")]
```

| Component | Requirement |
|---|---|
| Host | Any OS with a JDK 21 runtime and a terminal |
| Database | MySQL 8.0.16+, `utf8mb4`, time zone data loaded |
| Shared storage | `LOS_DOCUMENTS_DIR` and `LOS_EXPORTS_DIR`, if several operators must see each other's generated documents |

### 1.1 The one rule about multiple instances

Several consoles may run against one database at the same time — the services are stateless
and every state change is protected by a row lock, a version guard and a unique key.

**Exactly one instance must run with the utilities enabled.** Every other instance should
start with `--no-utilities`, or set `LOS_UTILITIES_ENABLED=false`.

Running two schedulers is not *unsafe* — `GET_LOCK` makes the second Overdue Review record
itself as `SKIPPED`, and `FOR UPDATE SKIP LOCKED` lets two core pushes share the queue
without collision — but it makes the run log harder to read and doubles the polling for no
benefit. On a single shared host, the cleanest arrangement is a dedicated instance that
runs only the utilities.

---

## 2. Preparing the host

| # | Step |
|---|---|
| 1 | Install JDK 21 (Temurin or equivalent) and confirm `java -version` reports 21+ |
| 2 | Create a service account that owns the installation directory and `data/` |
| 3 | Create `/opt/sanchay-los` (or the Windows equivalent) and copy `sanchay-los-console.jar` plus `sql/` into it |
| 4 | Create the storage directories and give the service account write access |
| 5 | Place the environment file outside the repository, readable only by the service account |

```
/opt/sanchay-los/
├── sanchay-los-console.jar
├── sql/                          reference DDL and report SQL
└── /var/lib/sanchay-los/
    ├── documents/
    └── exports/
/var/log/sanchay-los/
/etc/sanchay-los/los.env           chmod 600, owned by the service account
```

---

## 3. Preparing the database

```sql
CREATE DATABASE los CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci;
CREATE USER 'los'@'10.%' IDENTIFIED BY '<from the secret store>';
GRANT SELECT, INSERT, UPDATE, DELETE, CREATE, ALTER, INDEX, REFERENCES, EXECUTE ON los.* TO 'los'@'los-app-host';
```

Notes:

* `CREATE`, `ALTER` and `INDEX` are needed because **Flyway** creates and migrates the
  schema on startup. If your policy forbids DDL from the application account, apply
  `sql/schema.sql` and the `V2` reference data with a privileged account first, insert the
  matching rows into `flyway_schema_history`, and then drop those grants.
* `EXECUTE` is required for `GET_LOCK`, which the Overdue Review utility uses.
* `DROP` is **not** required and should not be granted.
* Confirm the server is 8.0.16 or newer: `SELECT VERSION();`. Below that, `CHECK`
  constraints are parsed and ignored, and the integrity guarantees silently disappear.
* Load the time zone tables, or pin the session time zone on the JDBC URL as the default
  configuration already does.

### 3.1 Non-production only: the verification schema

`los_verify` is **reset at the start of every verification run**. Create it only in
`dev`/`demo` environments, and never grant the production account access to a schema that
matters. In `prod` the Verification Center is disabled anyway.

---

## 4. Environment

Use the production template in
[17_CONFIGURATION_GUIDE.md](17_CONFIGURATION_GUIDE.md) §5.2. The essentials:

| Variable | Production value |
|---|---|
| `LOS_PROFILE` | `prod` — no demo users, no fault injection, no Verification Center |
| `DB_URL` | With `useSSL=true` and `serverTimezone=Asia/Kolkata` |
| `DB_PASSWORD` | From the secret store |
| `KYC_ENC_KEY` | **Mandatory.** From the secret store, backed up separately from the database |
| `ADMIN_BOOTSTRAP_PASSWORD` | Set for the very first start only, then removed |
| `DEMO_USER_PASSWORD` | **Not set** |
| `LOS_DOCUMENTS_DIR`, `LOS_EXPORTS_DIR`, `LOS_LOG_DIR` | Absolute paths on backed-up storage |
| `LOS_TEST_DB_*` | **Not set** |

Secrets reach the process as environment variables and are never written to a log, a CSV or
a PDF. A `.env` file is acceptable if it is outside the repository, owned by the service
account and `chmod 600`; a secret manager is better.

---

## 5. First start

```bash
set -a; . /etc/sanchay-los/los.env; set +a
cd /opt/sanchay-los
java -jar sanchay-los-console.jar
```

On the first start Flyway creates the schema and the bootstrap `ADMIN` is created from
`ADMIN_BOOTSTRAP_PASSWORD`. Sign in as `ADMIN`, change the password when prompted, then
create the real users from menu `A`. Afterwards remove `ADMIN_BOOTSTRAP_PASSWORD` from the
environment — it only has an effect while `app_user` is empty, but there is no reason to
leave a password lying around.

Sanity checks:

| Check | Expected |
|---|---|
| `SHOW TABLES IN los;` | Sixteen tables plus `flyway_schema_history` |
| `SELECT * FROM flyway_schema_history;` | `V1` and `V2` applied, `V3` **absent** in `prod` |
| `8` → `3` View product config | Version 1 of both products |
| `7` Utilities | A schedule and a next-run time on the instance that owns the utilities |
| `A` → `5` Audit log | A `LOGIN_SUCCESS` row for the bootstrap admin, on the **real** clock |

---

## 6. Running the utilities as a service

A dedicated instance that only runs the background work. On Linux, a systemd unit:

```ini
[Unit]
Description=Sanchay LOS background utilities
After=network-online.target mysql.service

[Service]
User=sanchay
WorkingDirectory=/opt/sanchay-los
EnvironmentFile=/etc/sanchay-los/los.env
ExecStart=/usr/bin/java -jar /opt/sanchay-los/sanchay-los-console.jar --no-color
Restart=on-failure
RestartSec=10

[Install]
WantedBy=multi-user.target
```

Two caveats, both important:

1. The console is **interactive** — it waits for a sign-in. A supervised instance therefore
   sits at the prompt with the scheduler running, which does work but is not elegant. If
   the utilities need to run unattended in a serious deployment, run the **web module**
   from the full product, which is a proper long-running service, and point every console
   at it with `--no-utilities`.
2. `--no-color` keeps escape sequences out of the journal.

Shutdown is graceful: the scheduler is given `shutdown()` and then up to thirty seconds of
`awaitTermination`, so a cycle in flight finishes rather than being killed mid-transaction.

---

## 7. Operational routine

| Frequency | Task | How |
|---|---|---|
| Daily | Confirm Overdue Review ran | `7` → `3` View runs — one `SCHEDULED` `SUCCESS` row per day |
| Daily | Review alerts | `7` → `4`, acknowledge with `7` → `6` |
| Daily | Confirm the pipeline is moving | `D` Dashboard |
| Daily | Reconcile against core banking | `7` → `5` — expect *no missing records, no duplicates* |
| Weekly | Review the audit log | `A` → `5`, filter on `LOGIN_FAILURE`, `ACCOUNT_LOCKED`, `KYC_REVEAL`, `CONFIG_CHANGE` |
| Weekly | Check disk use under `data/` | PDFs and CSVs accumulate |
| Monthly | Check `audit_log` growth | The fastest-growing table; archive by `occurred_at` if needed |
| As needed | Review product-rule history | `8` → `6` |

### 7.1 What a healthy reconciliation looks like

A few **missing** records for a few seconds after a disbursement is normal — the push
happens on the next cycle. **Persistently** missing records mean the push is failing: look
at `core_push_last_error` and `core_push_attempts` on the application, and at
`7` → `3` View runs. **Duplicates** cannot be produced by the application at all, so they
would indicate direct SQL against the database.

---

## 8. Backup and restore

Three things must be backed up **together**, because a restore needs all three to agree:

| # | What | How |
|---|---|---|
| 1 | The database | `mysqldump --single-transaction --routines --triggers los > los.sql` |
| 2 | `LOS_DOCUMENTS_DIR` and `LOS_EXPORTS_DIR` | File-level backup |
| 3 | `KYC_ENC_KEY` | In the secret store, backed up **separately** from the database |

`--single-transaction` gives a consistent snapshot on InnoDB without locking writers.

### 8.1 Restore

```bash
mysql -u root -p los < los.sql
# restore data/ to the same paths
# set the SAME KYC_ENC_KEY in the environment
```

Without the original key the restored database is usable, but every stored Aadhaar number
is undecryptable. There is no recovery from that, so treat the key as part of the backup
set and test a restore at least once.

### 8.2 Retention

`application_history` and `audit_log` are the evidence trail — they must be retained for as
long as the lending records themselves. Do not prune them to save space; archive instead.

---

## 9. Monitoring

This build has no HTTP endpoint, so monitoring is done against the database:

```sql
-- Did the daily Overdue Review run?
SELECT * FROM utility_run
 WHERE utility_name = 'OVERDUE_REVIEW'
 ORDER BY started_at DESC LIMIT 5;

-- Is anything stuck mid-push?
SELECT application_number, core_push_attempts, core_push_last_error
  FROM loan_application
 WHERE status = 'CORE_BANKING_PUSH';

-- Disbursed but not yet booked
SELECT COUNT(*) FROM disbursement d
 WHERE NOT EXISTS (SELECT 1 FROM ng_core_banking c WHERE c.application_id = d.application_id);

-- Failed sign-ins in the last hour
SELECT user_code, COUNT(*) FROM audit_log
 WHERE event_type = 'LOGIN_FAILURE' AND occurred_at > NOW() - INTERVAL 1 HOUR
 GROUP BY user_code;
```

Alert on: no `OVERDUE_REVIEW` run in the last 25 hours; any application in
`CORE_BANKING_PUSH` with `core_push_attempts > 5`; a non-zero
disbursed-but-not-booked count that does not clear within a few minutes; a spike in
`LOGIN_FAILURE` or any `ACCOUNT_LOCKED`.

> The full product's web module exposes the same signals as Actuator health and metrics
> (`los.corepush.pending`, `los.corepush.missing`, `los.utility.runs`), which is the better
> option if you already have a metrics stack.

---

## 10. Upgrades

1. Announce a short window; ask operators to exit their consoles.
2. Back up the database and `data/`.
3. Replace the jar.
4. Start one instance. Flyway applies new migrations and records them.
5. Verify as in §5, then let operators back in.

Migrations are forward-only. A roll-back means restoring the backup, so take one.

---

## 11. Hardening checklist

| # | Item |
|---|---|
| 1 | `LOS_PROFILE=prod` |
| 2 | `KYC_ENC_KEY` set, backed up, never rotated casually |
| 3 | `useSSL=true` to the database; the account limited to the application host |
| 4 | No `DROP` grant; DDL grants removed if migrations are applied out of band |
| 5 | `ADMIN_BOOTSTRAP_PASSWORD` removed after the first sign-in |
| 6 | `DEMO_USER_PASSWORD` and `LOS_TEST_DB_*` unset |
| 7 | `VERIFY_DB_URL` unset, or pointing at a disposable schema |
| 8 | Environment file `chmod 600`, outside the repository |
| 9 | `data/` and the log directory writable only by the service account |
| 10 | Exactly one instance running the utilities |
| 11 | Database and document backups scheduled and a restore tested |
| 12 | Monitoring in place for the four signals in §9 |

Related: [16_BUILD_AND_INSTALLATION.md](16_BUILD_AND_INSTALLATION.md) · [17_CONFIGURATION_GUIDE.md](17_CONFIGURATION_GUIDE.md) · [12_SECURITY_DESIGN.md](12_SECURITY_DESIGN.md)
