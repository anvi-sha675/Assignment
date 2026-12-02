# 17 — Configuration guide

Every setting, where it comes from, and what changing it does.

---

## 1. Where configuration comes from

Three sources, in order of precedence:

```
environment variable   →   los.yml default   →   hard-coded fallback
```

| Source | File | Notes |
|---|---|---|
| Bundled defaults | `loan-core/src/main/resources/los.yml` | Every value is written as `${ENV_VAR:default}` |
| Environment | `.env`, loaded by `scripts/windows/run-console.ps1`, or exported by hand | **The only place secrets are read from** |
| Database | `system_parameter` and `product_config` | Operational settings an administrator changes at runtime |

`LosPropertiesLoader` parses `los.yml`, resolves the placeholders, and produces an
immutable `LosProperties`. Nothing is re-read mid-run except the database-held settings,
which is what menu `8` → `4` **Reload config** refreshes.

> `java -jar` does **not** read `.env`. Use the helper script, or export the variables
> yourself. The script also falls back to `.env.local.sh` when `.env` is absent.

---

## 2. Environment variables

### 2.1 Database

| Variable | Default | Meaning |
|---|---|---|
| `DB_URL` | `jdbc:mysql://localhost:3306/los?useSSL=false&allowPublicKeyRetrieval=true&serverTimezone=Asia/Kolkata&connectionTimeZone=Asia/Kolkata&forceConnectionTimeZoneToSession=true` | JDBC URL of the application schema |
| `DB_USER` | `los` | Database user |
| `DB_PASSWORD` | *(empty)* | **Secret.** Database password |
| `DB_POOL_SIZE` | `12` | HikariCP maximum pool size |
| `VERIFY_DB_URL` | *(derived)* | JDBC URL of the isolated verification schema. **Must not** point at the application schema |

The URL parameters are not optional decoration:

| Parameter | Why it is there |
|---|---|
| `serverTimezone` / `connectionTimeZone` / `forceConnectionTimeZoneToSession` | Pins the session to Asia/Kolkata so `DATETIME` values are interpreted identically whatever the host clock is set to |
| `useAffectedRows=true` (set by the pool) | Makes `INSERT … ON DUPLICATE KEY UPDATE id = id` report **0** affected rows for an existing row, which is how the utilities count only genuinely new alerts and core records |
| `allowPublicKeyRetrieval` / `useSSL=false` | Convenience for a local MySQL with `caching_sha2_password`. **Turn SSL on for any shared database** |

### 2.2 Profile and branding

| Variable | Default | Meaning |
|---|---|---|
| `LOS_PROFILE` | `dev` | `dev`, `demo` or `prod`. Controls demo seeding, demo users, fault injection, the Verification Center and whether `KYC_ENC_KEY` is mandatory |
| `LOS_BRAND_NAME` | `Sanchay LOS` | Shown in the console header and on generated PDFs |

| Profile | Demo data | Demo users | Fault injection | Verification Center | `KYC_ENC_KEY` |
|---|:-:|:-:|:-:|:-:|---|
| `dev` | no | no | no | no | optional — a development key is used with a warning |
| `demo` | yes (`V3`) | yes (eight users) | yes | yes | optional |
| `prod` | no | no | **no** | **no** | **mandatory** |

### 2.3 Security

| Variable | Default | Meaning |
|---|---|---|
| `KYC_ENC_KEY` | *(empty)* | **Secret.** Base64 of 32 random bytes; AES-256-GCM key for Aadhaar. Mandatory in `prod` |
| `ADMIN_BOOTSTRAP_PASSWORD` | *(empty)* | **Secret.** Creates the first `ADMIN` when `app_user` is empty. That account must change it at first sign-in |
| `DEMO_USER_PASSWORD` | *(empty)* | **Secret.** Shared password of the demo users. Demo profile only |
| `LOS_SESSION_IDLE_MINUTES` | `15` | Idle timeout; the prompt itself expires |
| `LOS_SESSION_MAX_HOURS` | `8` | Absolute session limit, re-checked before each action |
| `LOS_SHOW_DEMO_CREDENTIALS` | `false` | Web build only; never enable outside a demonstration |

Not configurable, by design: BCrypt cost 12, five failed attempts, a fifteen-minute
lockout, and the password policy. These are security floors, not tuning knobs.

```bash
# generate a KYC key
openssl rand -base64 32
```

> `KYC_ENC_KEY` must stay the same for the life of a database. Change it and previously
> stored Aadhaar numbers cannot be decrypted. There is no rotation mechanism.
>
> Changing `DEMO_USER_PASSWORD` after the demo users exist does **not** change their
> passwords — they are only created when missing. Reset one through **A → 4**, or start
> from a fresh database.

### 2.4 Storage

| Variable | Default | Contents |
|---|---|---|
| `LOS_DOCUMENTS_DIR` | `./data/documents` | Application Form PDFs |
| `LOS_EXPORTS_DIR` | `./data/exports` | Report CSVs, receipt PDFs, the pending-reviews CSV |
| `LOS_LOG_DIR` | `./data/logs` | `console.log` |

Relative paths resolve against the working directory, which is why the helper script sets
it to `backend/`. Both directories must be writable by the process; they are created on
demand. On a shared installation use absolute paths on a backed-up volume.

### 2.5 Utilities

| Variable | Default | Meaning |
|---|---|---|
| `LOS_UTILITIES_ENABLED` | `true` | Whether the scheduler starts at all |

Not environment variables, but worth knowing: the core-push batch size is 100 and the
maximum backoff is 300 seconds, both fixed in `los.yml`.

The `--no-utilities` flag has the same effect as setting `LOS_UTILITIES_ENABLED=false`, for
one instance only. Run exactly **one** instance with utilities enabled per database.

### 2.6 Tests

| Variable | Meaning |
|---|---|
| `LOS_TEST_DB_URL` | JDBC URL of the disposable test schema (`los_test`) |
| `LOS_TEST_DB_USER` | Test database user |
| `LOS_TEST_DB_PASSWORD` | **Secret.** Test database password |

> The integration tests **clear transactional tables**. Never point these at an
> application database.

---

## 3. Product rules

Seeded from `los.yml` as version 1 of each product, then owned by the database. Edit them
through **8 Settings → 5 Edit product rules**, which creates a **new version** with a
mandatory reason.

### 3.1 Seeded defaults

| Setting | PERSONAL | EDUCATION |
|---|---|---|
| `min-amount` | ₹50,000.00 | ₹1,00,000.00 |
| `max-amount` | ₹5,00,000.00 | ₹10,00,000.00 |
| `min-tenure-months` | 12 | 12 |
| `max-tenure-months` | 60 | 84 |
| `min-monthly-income` | ₹20,000.00 | ₹15,000.00 |
| `annual-interest-rate` | 12.000% | 10.000% |
| `max-foir-percent` | 50.0000% | 50.0000% |
| `co-borrower-allowed` | `true` | `false` |
| `min-age-years` | 21 | 21 |
| `max-age-years` | 60 | 60 |

Version 1 is effective from `2000-01-01`, so a back-dated business date still finds a rule
set.

### 3.2 What happens when you change them

1. The new version is inserted into `product_config` with `changed_by`, `changed_at` and
   the reason.
2. A `CONFIG_CHANGE` audit row is written.
3. The five-second rule cache is invalidated, so the next submission uses the new version.
4. **Applications already submitted keep the version in their `rule_snapshot`** — reports,
   the Application Form and the audit trail stay truthful about the past.

The database refuses an incoherent version (`min > max`, a rate above 60, an age range
outside 18–100, and so on), and the service refuses a reason shorter than ten characters.

Editing `los.yml` after the first start changes **nothing**: the defaults are only used to
seed version 1 when `product_config` is empty.

---

## 4. Runtime parameters (`system_parameter`)

Changed from the console, with immediate effect.

| Key | Default | Menu | Effect |
|---|---|---|---|
| `BUSINESS_DATE` | `NULL` (today in Asia/Kolkata) | `8` → `1` / `2` | Drives the age rule, days waiting, report "as of" dates and alert dates. Security timestamps are unaffected |
| `OVERDUE_RUN_TIME` | `09:00` | `7` → `8` | Daily IST run time of Overdue Review; the task is re-scheduled at once |
| `OVERDUE_THRESHOLD_DAYS` | `2` | `7` → `8` | A review waiting **more than** this many calendar days is overdue |
| `CORE_PUSH_INTERVAL_SECONDS` | `15` | `7` → `8` | Fixed delay between CoreDataPush cycles; applied at once |

Every change writes a `BUSINESS_DATE_CHANGE` or `SCHEDULE_CHANGE` audit row naming the
administrator.

### 4.1 The business date

`BusinessClock` keeps two clocks apart on purpose:

| Used for | Clock |
|---|---|
| Age rule, days waiting, `created_at`, `submitted_at`, `performed_at`, alert dates, report "as of" | **Business** date |
| `audit_log.occurred_at`, lockout expiry, `last_login_at`, utility scheduling | **Real** clock |

So an administrator can move the business date forward to demonstrate ageing and overdue
behaviour without falsifying the security trail — and without changing *when* the utilities
fire.

---

## 5. A worked `.env`

### 5.1 Local demonstration

```dotenv
DB_URL=jdbc:mysql://127.0.0.1:3306/los?useSSL=false&allowPublicKeyRetrieval=true&serverTimezone=Asia/Kolkata
DB_USER=los
DB_PASSWORD=change-me-app
VERIFY_DB_URL=jdbc:mysql://127.0.0.1:3306/los_verify?useSSL=false&allowPublicKeyRetrieval=true&serverTimezone=Asia/Kolkata
LOS_PROFILE=demo
DEMO_USER_PASSWORD=Lending#Desk2026
KYC_ENC_KEY=<openssl rand -base64 32>
```

### 5.2 A real, empty system

```dotenv
DB_URL=jdbc:mysql://db.internal:3306/los?serverTimezone=Asia/Kolkata&useSSL=true
DB_USER=los
DB_PASSWORD=<from the secret store>
LOS_PROFILE=prod
KYC_ENC_KEY=<from the secret store>
ADMIN_BOOTSTRAP_PASSWORD=<one-time, changed at first sign-in>
LOS_DOCUMENTS_DIR=/var/lib/sanchay-los/documents
LOS_EXPORTS_DIR=/var/lib/sanchay-los/exports
LOS_LOG_DIR=/var/log/sanchay-los
LOS_SESSION_IDLE_MINUTES=10
```

---

## 6. Configuration checklist before going live

| # | Check |
|---|---|
| 1 | `LOS_PROFILE=prod` — no demo users, no fault injection, no Verification Center |
| 2 | `KYC_ENC_KEY` set from a secret store, backed up, and never rotated casually |
| 3 | `DB_PASSWORD` from a secret store; `useSSL=true` on the JDBC URL |
| 4 | `ADMIN_BOOTSTRAP_PASSWORD` set once, used once, then removed from the environment |
| 5 | `DEMO_USER_PASSWORD` **not** set |
| 6 | `VERIFY_DB_URL` empty or pointing at a genuinely separate schema |
| 7 | `LOS_TEST_DB_*` **not** set in the production environment |
| 8 | `LOS_DOCUMENTS_DIR` and `LOS_EXPORTS_DIR` on a backed-up volume |
| 9 | Exactly one instance with utilities enabled |
| 10 | `.env` outside the repository, readable only by the service account |

Related: [16_BUILD_AND_INSTALLATION.md](16_BUILD_AND_INSTALLATION.md) · [18_DEPLOYMENT_GUIDE.md](18_DEPLOYMENT_GUIDE.md) · [12_SECURITY_DESIGN.md](12_SECURITY_DESIGN.md)
