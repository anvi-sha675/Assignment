# 21 — Deployment guide

Running the web build somewhere other than a developer's laptop.

---

## 1. Topology

One executable jar serves the API **and** the UI. There is no second deployment unit, no
static-file host and no CORS configuration.

```mermaid
flowchart LR
    U[Users] -->|HTTPS 443| N["Reverse proxy<br/>TLS termination (optional)"]
    N -->|HTTP 8080| A["sanchay-los.jar<br/>Java 21 — API + SPA<br/>utilities ON"]
    U -->|"8080, locally"| A
    A --> M[("MySQL 8<br/>los")]
    A --> V[("los_verify<br/>non-production only")]
    A --> FS[("data/<br/>documents, exports")]
    C["sanchay-los-console.jar<br/>--no-utilities"] --> M
```

| Component | Requirement |
|---|---|
| Application host | JDK 21 runtime; about 512 MB of heap is ample |
| Database | MySQL 8.0.16+, `utf8mb4`, time-zone data loaded |
| Storage | `LOS_DOCUMENTS_DIR` and `LOS_EXPORTS_DIR` on a backed-up volume |
| TLS | A reverse proxy, or a load balancer, in front — the application speaks plain HTTP |

No containers are required. The application runs as a plain Java process; CI does the same.

### 1.1 Scaling out

The web layer is stateless apart from the HTTP session, so several instances can serve one
database. Two conditions:

1. **Sessions.** Session storage is in-memory, so either pin sessions to an instance at the
   load balancer or introduce a shared session store. This is a known limitation
   ([14_SECURITY_DESIGN.md](14_SECURITY_DESIGN.md) §15).
2. **Utilities.** Run exactly **one** instance with `LOS_UTILITIES_ENABLED=true`. More than
   one is *safe* — `GET_LOCK` records the second overdue run as `SKIPPED`, and
   `FOR UPDATE SKIP LOCKED` lets core pushes share the queue — but it muddies the run log
   and doubles the polling for nothing.

---

## 2. Preparing the host

| # | Step |
|---|---|
| 1 | Install JDK 21 and confirm `java -version` reports 21+ |
| 2 | Create a service account that owns the installation and the data directories |
| 3 | Create `/opt/sanchay-los` and copy `sanchay-los.jar` (and `sql/` for reference) into it |
| 4 | Create the storage directories, writable by the service account |
| 5 | Put the environment file outside the repository, readable only by the service account |

```
/opt/sanchay-los/
├── sanchay-los.jar
└── sql/                         reference DDL and report SQL
/var/lib/sanchay-los/{documents,exports}
/var/log/sanchay-los/
/etc/sanchay-los/los.env          chmod 600, owned by the service account
```

---

## 3. Preparing the database

```sql
CREATE DATABASE los CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci;
CREATE USER 'los'@'app-host' IDENTIFIED BY '<from the secret store>';
GRANT SELECT, INSERT, UPDATE, DELETE, CREATE, ALTER, INDEX, REFERENCES, EXECUTE
   ON los.* TO 'los'@'app-host';
```

| Note | Detail |
|---|---|
| DDL grants | `CREATE`, `ALTER` and `INDEX` are needed because **Flyway** migrates on startup. If policy forbids DDL from the application account, apply `backend/sql/schema.sql` and the `V2` reference data with a privileged account, insert the matching `flyway_schema_history` rows, then drop those grants |
| `EXECUTE` | Required for `GET_LOCK`, used by the Overdue Review utility |
| `DROP` | **Not** required and should not be granted |
| Version | Confirm with `SELECT VERSION();` — below 8.0.16 the `CHECK` constraints are parsed and ignored |
| Time zone | Load the time-zone tables, or rely on the JDBC URL pinning the session zone as the default configuration does |

### 3.1 Non-production only: `los_verify`

The Verification Center **resets** that schema at the start of every run, and it is disabled
in the production profile anyway. Create it only in `dev`/`demo`, and never give the
production account access to a schema that matters.

---

## 4. Environment

Use the production template in
[20_CONFIGURATION_GUIDE.md](20_CONFIGURATION_GUIDE.md) §5.2. The essentials:

| Variable | Production value |
|---|---|
| `SPRING_PROFILES_ACTIVE`, `LOS_PROFILE` | `prod` — no demo users, no fault injection, no Verification Center, no Swagger UI, `Secure` cookies, ECS JSON logs |
| `DB_URL` | With `useSSL=true` and `serverTimezone=Asia/Kolkata` |
| `DB_PASSWORD` | From the secret store |
| `KYC_ENC_KEY` | **Mandatory.** From the secret store, backed up separately from the database |
| `ADMIN_BOOTSTRAP_PASSWORD` | For the very first start only, then removed |
| `DEMO_USER_PASSWORD`, `LOS_SHOW_DEMO_CREDENTIALS`, `LOS_TEST_DB_*` | **Not set** |
| `PORT` | `8080`, or whatever the proxy expects |
| `FORWARD_HEADERS` | `framework`, **only** behind a trusted proxy |
| `LOS_DOCUMENTS_DIR`, `LOS_EXPORTS_DIR` | Absolute paths on backed-up storage |

Secrets reach the process as environment variables and never appear in a log, a CSV, a PDF
or an API response. A `.env` outside the repository, `chmod 600` and owned by the service
account is acceptable; a secret manager is better.

---

## 5. Running as a service

```ini
[Unit]
Description=Sanchay LOS
After=network-online.target mysql.service

[Service]
User=sanchay
WorkingDirectory=/opt/sanchay-los
EnvironmentFile=/etc/sanchay-los/los.env
ExecStart=/usr/bin/java -XX:MaxRAMPercentage=75 -jar /opt/sanchay-los/sanchay-los.jar
Restart=on-failure
RestartSec=10
TimeoutStopSec=60

[Install]
WantedBy=multi-user.target
```

`server.shutdown: graceful` plus the scheduler's `shutdown()` and `awaitTermination(30 s)`
mean in-flight requests and utility cycles finish rather than being killed mid-transaction —
hence `TimeoutStopSec=60`.

### 5.1 Reverse proxy

```nginx
server {
    listen 443 ssl http2;
    server_name los.example.com;

    location / {
        proxy_pass         http://127.0.0.1:8080;
        proxy_set_header   Host              $host;
        proxy_set_header   X-Real-IP         $remote_addr;
        proxy_set_header   X-Forwarded-For   $proxy_add_x_forwarded_for;
        proxy_set_header   X-Forwarded-Proto $scheme;
    }
}
```

Three things to get right:

* Set `FORWARD_HEADERS=framework` so the application trusts `X-Forwarded-*` — otherwise the
  client IP in the audit log is the proxy's, and `Secure` cookie handling can misbehave.
* **Do not** add CSP, HSTS or frame headers at the proxy: the application already sets them,
  and duplicates can be weaker than the original.
* No special rewriting is needed for client-side routes. `SpaForwardFilter` forwards unknown
  non-API paths to `index.html` inside the application.

---

## 6. First start

```bash
set -a; . /etc/sanchay-los/los.env; set +a
java -jar /opt/sanchay-los/sanchay-los.jar
```

Flyway creates the schema and the bootstrap `ADMIN` is created from
`ADMIN_BOOTSTRAP_PASSWORD`. Sign in, change the password when prompted, then create the real
users in **Administration → Users**. Afterwards remove `ADMIN_BOOTSTRAP_PASSWORD` from the
environment — it only has an effect while `app_user` is empty, but there is no reason to
leave a password lying around.

| Check | Expected |
|---|---|
| `GET /actuator/health` | `{"status":"UP"}` |
| `SHOW TABLES IN los;` | Sixteen tables plus `flyway_schema_history` |
| `SELECT * FROM flyway_schema_history;` | `V1` and `V2` applied; **`V3` absent** in `prod` |
| `GET /swagger-ui.html` | **404** in `prod` — the docs are disabled |
| Administration → Product rules | Version 1 of both products |
| Audit log | A `LOGIN_SUCCESS` row for the bootstrap admin, on the **real** clock |
| `SELECT COUNT(*) FROM app_user;` | 1 — no demo users in `prod` |

---

## 7. Operational routine

| Frequency | Task | How |
|---|---|---|
| Continuous | Health | Monitor `/actuator/health` |
| Daily | Overdue Review ran | Utilities → run history: one `SCHEDULED` `SUCCESS` per day |
| Daily | Alerts | Utilities → alerts; acknowledge them |
| Daily | Reconciliation | Core banking → expect no missing and no duplicate records |
| Daily | Pipeline | Dashboard |
| Weekly | Security review | Audit log filtered on `LOGIN_FAILURE`, `ACCOUNT_LOCKED`, `KYC_REVEAL`, `CONFIG_CHANGE`, `USER_CHANGE` |
| Weekly | Disk use under `data/` | PDFs and CSVs accumulate |
| Monthly | `audit_log` growth | The fastest-growing table; archive by `occurred_at` if needed |
| As needed | Product-rule history | Administration → Product rules → history |

### 7.1 What healthy looks like

A few **missing** reconciliation records for a few seconds after a disbursement is normal —
the push books them on its next cycle. **Persistently** missing means the push is failing:
look at `core_push_last_error` and `core_push_attempts`, and at the utility run log.
**Duplicates** cannot be produced through the application at all, so they would indicate
direct SQL access.

---

## 8. Monitoring

| Signal | Source | Alert when |
|---|---|---|
| Liveness | `/actuator/health/liveness` | not `UP` |
| Readiness, including the database | `/actuator/health/readiness` | not `UP` |
| `los.corepush.pending` | `/actuator/metrics` | sustained above a handful |
| `los.corepush.missing` | `/actuator/metrics` | non-zero for more than a few minutes |
| `los.utility.runs` | `/actuator/metrics` | no overdue run in 25 hours |
| HTTP 5xx rate | standard Spring metrics | any sustained rate |
| `LOGIN_FAILURE` / `ACCOUNT_LOCKED` | `audit_log` | a spike |

Equivalent SQL, if you prefer to monitor the database directly:

```sql
-- Did the daily Overdue Review run?
SELECT * FROM utility_run WHERE utility_name = 'OVERDUE_REVIEW' ORDER BY started_at DESC LIMIT 5;

-- Anything stuck mid-push?
SELECT application_number, core_push_attempts, core_push_last_error
  FROM loan_application WHERE status = 'CORE_BANKING_PUSH';

-- Disbursed but not booked
SELECT COUNT(*) FROM disbursement d
 WHERE NOT EXISTS (SELECT 1 FROM ng_core_banking c WHERE c.application_id = d.application_id);

-- Failed sign-ins in the last hour
SELECT user_code, COUNT(*) FROM audit_log
 WHERE event_type = 'LOGIN_FAILURE' AND occurred_at > NOW() - INTERVAL 1 HOUR GROUP BY user_code;
```

Logs are ECS structured JSON in production, and every line carries the trace id, so a user's
error report (which shows the trace id) finds the exact request.

---

## 9. Backup and restore

Three things must be backed up **together**, because a restore needs all three to agree:

| # | What | How |
|---|---|---|
| 1 | The database | `mysqldump --single-transaction --routines --triggers los > los.sql` |
| 2 | `LOS_DOCUMENTS_DIR` and `LOS_EXPORTS_DIR` | File-level backup |
| 3 | `KYC_ENC_KEY` | In the secret store, backed up **separately** from the database |

`--single-transaction` gives a consistent InnoDB snapshot without locking writers.

### 9.1 Restore

```bash
mysql -u root -p los < los.sql
# restore data/ to the same paths
# set the SAME KYC_ENC_KEY
```

Without the original key the restored database works, but every stored Aadhaar number is
undecryptable, and there is no recovery from that. Treat the key as part of the backup set
and **test a restore at least once**.

### 9.2 Retention

`application_history` and `audit_log` are the evidence trail and must be retained as long as
the lending records themselves. Archive rather than prune.

---

## 10. Upgrades

1. Announce a short window.
2. Back up the database and `data/`.
3. Replace the jar.
4. Restart the service. Flyway applies new migrations and records them.
5. Verify as in §6, then open it up.

Static assets are content-hashed and cached for a year while `index.html` is not cached, so
browsers pick up the new build on their next load without a forced refresh.

Migrations are forward-only. A roll-back means restoring the backup, so take one.

---

## 11. Hosting notes

| Target | Notes |
|---|---|
| A VM or bare metal | The reference deployment: systemd unit plus a reverse proxy, as above |
| A PaaS (Railway, Render, Fly and similar) | Works unchanged: one jar, one `PORT`, environment variables for the rest. Attach a managed MySQL 8, set `FORWARD_HEADERS=framework`, and mount a **persistent volume** for `data/` — an ephemeral filesystem loses generated PDFs, and the `application_document` rows would then point at missing files |
| Containers | Nothing prevents it; the project simply does not require it. A `java -jar` base image is enough |
| Serverless | Not suitable: the background utilities need a long-running process |

In every case the state that matters is MySQL plus `data/` plus `KYC_ENC_KEY`.

---

## 12. Hardening checklist

| # | Item |
|---|---|
| 1 | `SPRING_PROFILES_ACTIVE=prod` and `LOS_PROFILE=prod` |
| 2 | TLS in front; HSTS is sent on HTTPS; `FORWARD_HEADERS=framework` only behind a trusted proxy |
| 3 | `KYC_ENC_KEY` set, backed up separately, never rotated casually |
| 4 | `useSSL=true` to the database; the account limited to the application host |
| 5 | No `DROP` grant; DDL grants removed if migrations are applied out of band |
| 6 | `ADMIN_BOOTSTRAP_PASSWORD` removed after the first sign-in |
| 7 | `DEMO_USER_PASSWORD`, `LOS_SHOW_DEMO_CREDENTIALS` and `LOS_TEST_DB_*` unset |
| 8 | `VERIFY_DB_URL` unset, or a disposable schema |
| 9 | `/actuator/**` beyond health and info restricted to `ADMIN` (the default) |
| 10 | Swagger UI confirmed **404** |
| 11 | Environment file `chmod 600`, outside the repository |
| 12 | `data/` and the log directory writable only by the service account |
| 13 | Exactly one instance running the utilities |
| 14 | Backups scheduled **and a restore tested** |
| 15 | Monitoring on the signals in §8 |

Related: [19_INSTALLATION_AND_SETUP.md](19_INSTALLATION_AND_SETUP.md) · [20_CONFIGURATION_GUIDE.md](20_CONFIGURATION_GUIDE.md) · [14_SECURITY_DESIGN.md](14_SECURITY_DESIGN.md)
