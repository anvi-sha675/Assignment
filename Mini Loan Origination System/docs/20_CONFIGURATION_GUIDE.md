# 20 — Configuration guide

Every setting of the web build, where it comes from, and what changing it does.

---

## 1. Where configuration comes from

```
environment variable  →  los.yml / application.yml default  →  hard-coded fallback
```

| Source | File | Notes |
|---|---|---|
| Shared core defaults | `backend/loan-core/src/main/resources/los.yml` | Every value written as `${ENV_VAR:default}`. Read by **both** front ends; the web module imports it with `spring.config.import` |
| Spring settings | `backend/loan-web/src/main/resources/application.yml` | Server, session cookie, Jackson, Actuator, springdoc, logging, and the three profile blocks |
| Environment | `.env` (loaded by the helper scripts) or real environment variables | **The only place secrets are read from** |
| Database | `system_parameter`, `product_config` | Operational settings administrators change at runtime |

One shared `los.yml` is what makes "the console and the API read the same settings" true
rather than aspirational.

> `java -jar` does **not** read `.env`. Use `backend/scripts/windows/run-backend.ps1`, or
> export the variables yourself.

---

## 2. Environment variables

### 2.1 Database

| Variable | Default | Meaning |
|---|---|---|
| `DB_URL` | `jdbc:mysql://localhost:3306/los?useSSL=false&allowPublicKeyRetrieval=true&serverTimezone=Asia/Kolkata&connectionTimeZone=Asia/Kolkata&forceConnectionTimeZoneToSession=true` | JDBC URL of the application schema |
| `DB_USER` | `los` | Database user |
| `DB_PASSWORD` | *(empty)* | **Secret** |
| `DB_POOL_SIZE` | `12` | HikariCP maximum pool size |
| `VERIFY_DB_URL` | *(derived)* | JDBC URL of the isolated verification schema. **Must not** point at the application schema — it is reset on every run |

The URL parameters are not decoration:

| Parameter | Why |
|---|---|
| `serverTimezone` / `connectionTimeZone` / `forceConnectionTimeZoneToSession` | Pins the session to Asia/Kolkata so `DATETIME` values mean the same thing whatever the host clock says |
| `useAffectedRows=true` (set by the pool) | Makes `INSERT … ON DUPLICATE KEY UPDATE id = id` report **0** affected rows for an existing row — how the utilities count only genuinely new alerts and core records |
| `allowPublicKeyRetrieval` / `useSSL=false` | Local convenience with `caching_sha2_password`. **Set `useSSL=true` for any shared database** |

### 2.2 Profile and branding

| Variable | Default | Meaning |
|---|---|---|
| `SPRING_PROFILES_ACTIVE` | `dev` | Spring profile: `dev`, `demo` or `prod` |
| `LOS_PROFILE` | `dev` | Core profile. **Keep it the same as the Spring profile** |
| `LOS_BRAND_NAME` | `Sanchay LOS` | Shown in the UI, the console header and generated PDFs |

| | `dev` | `demo` | `prod` |
|---|:-:|:-:|:-:|
| Demo data (`V3`) | no | yes | no |
| Demo users | no | yes | no |
| Fault injection | no | yes | **no** |
| Verification Center | no | yes | **no** |
| Swagger UI, `/v3/api-docs` | yes | yes | **no** |
| Session cookie `Secure` | no | no | **yes** |
| `KYC_ENC_KEY` | optional (dev key, with a warning) | optional | **mandatory** |
| Logs | plain text | plain text | ECS JSON |

### 2.3 Security

| Variable | Default | Meaning |
|---|---|---|
| `KYC_ENC_KEY` | *(empty)* | **Secret.** Base64 of 32 random bytes; the AES-256-GCM key for Aadhaar. Mandatory in `prod` |
| `ADMIN_BOOTSTRAP_PASSWORD` | *(empty)* | **Secret.** Creates the first `ADMIN` when `app_user` is empty; that account must change it at first sign-in |
| `DEMO_USER_PASSWORD` | *(empty)* | **Secret.** Shared password of the demo users. Demo profile only |
| `LOS_SESSION_IDLE_MINUTES` | `15` | Servlet session timeout; the SPA warns at 13 |
| `LOS_SESSION_MAX_HOURS` | `8` | Absolute session limit, enforced by `SessionValidationFilter` |
| `LOS_SHOW_DEMO_CREDENTIALS` | `false` | Shows the shared demo password on the sign-in page. Demo profile only; **never** enable otherwise |
| `FORWARD_HEADERS` | `none` | Set to `framework` behind a reverse proxy so `X-Forwarded-*` are honoured |

Not configurable, by design: BCrypt cost 12, five failed attempts, a fifteen-minute lockout,
and the password policy. These are security floors, not tuning knobs.

```bash
openssl rand -base64 32      # generate KYC_ENC_KEY
```

> `KYC_ENC_KEY` must stay the same for the life of a database. Change it and previously
> stored Aadhaar numbers cannot be decrypted. There is no rotation mechanism.
>
> Changing `DEMO_USER_PASSWORD` after the demo users exist does **not** change their
> passwords — they are created only when missing. Reset in Administration → Users, or start
> from a fresh database.

### 2.4 HTTP

| Variable | Default | Meaning |
|---|---|---|
| `PORT` | `8080` | HTTP port |
| `BACKEND_PORT` | `8080` | Which backend port the Vite dev server proxies to (development only) |
| `E2E_BASE_URL` | `http://localhost:8080` | Where Playwright points |

Fixed in `application.yml`: graceful shutdown; session cookie `LOS_SESSION` with
`HttpOnly` and `SameSite=Strict`; no stack trace or message in error responses; compression
for JSON, CSS, JS, HTML and SVG; multipart **disabled** (there is no upload); static assets
cached for 365 days (filenames are content-hashed, and `index.html` is not cached).

### 2.5 Storage

| Variable | Default | Contents |
|---|---|---|
| `LOS_DOCUMENTS_DIR` | `./data/documents` | Application Form PDFs |
| `LOS_EXPORTS_DIR` | `./data/exports` | Report CSVs, receipt PDFs, the pending-reviews CSV |
| `LOS_LOG_DIR` | `./data/logs` | Log files, for the console |

Relative paths resolve against the working directory. Both directories must be writable and
are created on demand; on a shared installation use absolute paths on backed-up storage.

### 2.6 Utilities

| Variable | Default | Meaning |
|---|---|---|
| `LOS_UTILITIES_ENABLED` | `true` | Whether the scheduler starts in this instance |

Fixed in `los.yml`: core-push batch size 100, maximum backoff 300 seconds.

Run exactly **one** instance with the utilities enabled per database. The locking makes more
than one safe, but it muddies the run log and doubles the polling for no benefit.

### 2.7 Tests

| Variable | Meaning |
|---|---|
| `LOS_TEST_DB_URL` | JDBC URL of the disposable test schema (`los_test`; the web suite defaults to `los_web`) |
| `LOS_TEST_DB_USER` | Test database user |
| `LOS_TEST_DB_PASSWORD` | **Secret** |

> The integration tests **clear transactional tables**. Never point these at an application
> database, and never set them in a production environment.

---

## 3. Product rules

Seeded from `los.yml` as **version 1** of each product, then owned by the database. Edited
in **Administration → Product rules**, which shows a diff, requires a reason and creates a
new version.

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

### 3.2 What a change does

1. Inserts a new `product_config` version with `changed_by`, `changed_at` and the reason.
2. Writes a `CONFIG_CHANGE` audit row.
3. Invalidates the five-second rule cache, so the next submission uses the new version.
4. **Applications already submitted keep the version in their `rule_snapshot`** — reports,
   the Application Form and the Assessment tab stay truthful about the past.

Validation: the database refuses an incoherent version (`min > max`, a rate above 60, an
age range outside 18–100); the service requires `ADMIN` and a reason of 10–300 characters.

Editing `los.yml` after the first start changes **nothing** — the defaults are only used to
seed version 1 when `product_config` is empty.

---

## 4. Runtime parameters (`system_parameter`)

Changed from Administration, with immediate effect.

| Key | Default | Where | Effect |
|---|---|---|---|
| `BUSINESS_DATE` | `NULL` (today in Asia/Kolkata) | Admin → Business date; `PUT`/`DELETE /api/v1/admin/business-date` | The age rule, days waiting, report "as of" dates, alert dates. Security timestamps are unaffected |
| `OVERDUE_RUN_TIME` | `09:00` | Admin → Utility schedule | Daily IST run time of Overdue Review; the task is re-scheduled at once |
| `OVERDUE_THRESHOLD_DAYS` | `2` | Admin → Utility schedule | A review waiting **more than** this many calendar days is overdue |
| `CORE_PUSH_INTERVAL_SECONDS` | `15` | Admin → Utility schedule | Fixed delay between CoreDataPush cycles; applied at once |

Every change writes a `BUSINESS_DATE_CHANGE` or `SCHEDULE_CHANGE` audit row naming the
administrator.

### 4.1 The business date

`BusinessClock` keeps two clocks apart deliberately:

| Used for | Clock |
|---|---|
| Age rule, days waiting, `created_at`, `submitted_at`, `performed_at`, alert dates, report "as of" | **Business** date |
| `audit_log.occurred_at`, lockout expiry, `last_login_at`, utility scheduling | **Real** clock |

An administrator can therefore move the business date forward to demonstrate ageing and
overdue behaviour without falsifying the security trail — and without changing *when* the
utilities fire. The top-bar badge turns amber while an override is in force.

---

## 5. Worked `.env` files

### 5.1 Local demonstration

```dotenv
DB_URL=jdbc:mysql://127.0.0.1:3306/los?useSSL=false&allowPublicKeyRetrieval=true&serverTimezone=Asia/Kolkata
DB_USER=los
DB_PASSWORD=change-me-app
VERIFY_DB_URL=jdbc:mysql://127.0.0.1:3306/los_verify?useSSL=false&allowPublicKeyRetrieval=true&serverTimezone=Asia/Kolkata
SPRING_PROFILES_ACTIVE=demo
LOS_PROFILE=demo
DEMO_USER_PASSWORD=Lending#Desk2026
KYC_ENC_KEY=<openssl rand -base64 32>
```

### 5.2 A real, empty system behind a proxy

```dotenv
DB_URL=jdbc:mysql://db.internal:3306/los?serverTimezone=Asia/Kolkata&useSSL=true
DB_USER=los
DB_PASSWORD=<from the secret store>
SPRING_PROFILES_ACTIVE=prod
LOS_PROFILE=prod
KYC_ENC_KEY=<from the secret store>
ADMIN_BOOTSTRAP_PASSWORD=<one-time, changed at first sign-in>
PORT=8080
FORWARD_HEADERS=framework
LOS_DOCUMENTS_DIR=/var/lib/sanchay-los/documents
LOS_EXPORTS_DIR=/var/lib/sanchay-los/exports
LOS_SESSION_IDLE_MINUTES=10
```

---

## 6. Checklist before going live

| # | Check |
|---|---|
| 1 | `SPRING_PROFILES_ACTIVE=prod` **and** `LOS_PROFILE=prod` — no demo users, no fault injection, no Verification Center, no Swagger UI, secure cookies, ECS logs |
| 2 | `KYC_ENC_KEY` from a secret store, backed up **separately from the database**, never rotated casually |
| 3 | `DB_PASSWORD` from a secret store; `useSSL=true` on the JDBC URL |
| 4 | `ADMIN_BOOTSTRAP_PASSWORD` set once, used once, then removed from the environment |
| 5 | `DEMO_USER_PASSWORD` and `LOS_SHOW_DEMO_CREDENTIALS` **not** set |
| 6 | `VERIFY_DB_URL` unset, or pointing at a genuinely disposable schema |
| 7 | `LOS_TEST_DB_*` **not** set |
| 8 | `FORWARD_HEADERS=framework` only if a trusted proxy terminates TLS |
| 9 | `LOS_DOCUMENTS_DIR` and `LOS_EXPORTS_DIR` on backed-up storage, writable only by the service account |
| 10 | Exactly one instance with `LOS_UTILITIES_ENABLED=true` |
| 11 | `.env` outside the repository, `chmod 600`, owned by the service account — or a secret manager instead |
| 12 | `/actuator/health` reachable by your monitoring, and `/actuator/metrics` restricted to `ADMIN` |

Related: [19_INSTALLATION_AND_SETUP.md](19_INSTALLATION_AND_SETUP.md) · [21_DEPLOYMENT_GUIDE.md](21_DEPLOYMENT_GUIDE.md) · [14_SECURITY_DESIGN.md](14_SECURITY_DESIGN.md)
