# 04 — Frontend architecture

The browser application: `frontend/` in the repository, Maven module `loan-frontend`,
built by Vite and packaged into `sanchay-los.jar` as `classpath:/static`.

---

## 1. Stack

| Concern | Choice | Version | Why this one |
|---|---|---|---|
| UI library | React | 18.3.1 | — |
| Language | TypeScript | 5.7.2 | `tsc -b` is part of `npm run build`, so a type error fails the build |
| Build tool | Vite | 6.0.5 | Fast dev server, content-hashed output, `assetsInlineLimit: 0` so nothing is inlined and the CSP can forbid inline scripts and styles |
| Routing | React Router | 6.28.0 | Nested routes with a layout route |
| Server state | TanStack Query | 5.62.7 | Caching, invalidation and request de-duplication without a global store |
| Forms | React Hook Form + Zod | 7.54.1 / 3.24.1 | Schema validation that mirrors the server's Bean Validation |
| Charts | Recharts | 2.15.0 | — |
| Icons | lucide-react | 0.468.0 | — |
| Styling | CSS Modules over design tokens | — | No stock UI kit; locally scoped class names; tokens in one file |
| Fonts | IBM Plex Sans, IBM Plex Mono, Source Serif 4, Plus Jakarta Sans — **self-hosted** via `@fontsource` | — | No third-party origin, so the CSP needs no font exception |
| Unit tests | Vitest | 2.1.8 | |
| End-to-end | Playwright | 1.49.1 | Real Chromium against the real application |
| Lint | ESLint 9 + typescript-eslint | | `npm run lint` runs with `--max-warnings 0`; `no-console` is an error |

There is **no** client-side state-management library and no component framework. Server
state lives in TanStack Query, the little UI state there is lives in component state or the
URL, and the component kit is written in this repository.

### 1.1 How a screen gets its data

```mermaid
flowchart TD
    subgraph app["The SPA"]
        MAIN["main.tsx<br/>mount + QueryClient"]
        APP["App.tsx<br/>routes + RequireAuth"]
        AUTH["lib/auth.tsx<br/>AuthProvider · useAuth · idle warning"]
        LAYOUT["components/Layout.tsx<br/>rail · top bar · Ctrl+K palette"]
        PAGE["pages/*.tsx<br/>one file per screen"]
        HOOKS["lib/hooks.ts<br/>query hooks · URL-synced filters"]
        UI["components/ui.tsx · domain.tsx · actions.tsx"]
        FMT["lib/format.ts<br/>Indian grouping · BigInt sums"]
        API["lib/api.ts<br/>CSRF · credentials · ApiError"]
    end
    Q[("TanStack Query cache")]
    SRV["loan-web<br/>/api/v1"]

    MAIN --> APP --> LAYOUT --> PAGE
    APP --> AUTH
    PAGE --> HOOKS --> Q
    Q -->|"miss, or invalidated"| API
    API -->|"fetch, session cookie + X-XSRF-TOKEN"| SRV
    SRV -->|"JSON — money as strings"| API --> Q --> HOOKS --> PAGE
    PAGE --> UI --> FMT
    API -.->|"401 → los:unauthorized event"| AUTH
    AUTH -.->|"clears user + cache"| Q

    style API fill:#1E4C7C,color:#fff
    style Q fill:#C9A227,color:#000
    style SRV fill:#0E2A47,color:#fff
```

Two edges carry most of the design. Everything server-shaped goes **through the query
cache**, so a mutation invalidates keys rather than pages pushing state around. And a 401
anywhere raises one window event that clears both the user and the cache, so the whole app
falls back to sign-in from a single place.

---

## 2. Source layout

```
frontend/
├── index.html                      the only HTML document
├── vite.config.ts                  dev proxy, build options, Vitest config
├── playwright.config.ts
├── pom.xml                         Maven module: npm ci + npm run build, dist/ -> jar
├── public/                         static files copied verbatim
├── e2e/
│   ├── happy-path.spec.ts          five roles, capture to EXIT
│   ├── rejection-and-tour.spec.ts  rejection at submission, plus the screenshot tour
│   └── helpers.ts
└── src/
    ├── main.tsx                    mount, QueryClient, font imports
    ├── App.tsx                     routes, RequireAuth, providers
    ├── styles/
    │   ├── tokens.css              colour, type, spacing, radius, shadow tokens
    │   └── global.css              resets, base type, print rules
    ├── lib/
    │   ├── api.ts                  fetch wrapper: CSRF, RFC 7807, ApiError
    │   ├── auth.tsx                AuthProvider, useAuth, idle warning
    │   ├── hooks.ts                query hooks, URL-synced filters, pagination
    │   ├── types.ts                shared types mirroring the API
    │   ├── format.ts               Indian grouping, dates, money as strings
    │   └── format.test.ts
    ├── components/
    │   ├── Layout.tsx              rail, top bar, breadcrumbs, command palette
    │   ├── Brand.tsx               logo and wordmark
    │   ├── Public.tsx              shell for the signed-out pages
    │   ├── ui.tsx                  the component kit
    │   ├── domain.tsx              domain widgets (status pill, FOIR gauge, tracker…)
    │   ├── actions.tsx             the action modals (submit, decide, disburse…)
    │   └── DateInput.tsx
    └── pages/                      one file per screen
```

Three rules keep this navigable: one file per screen, co-located `*.module.css` next to
the component that owns it, and nothing in `pages/` imported by anything else in `pages/`.

## 3. Routing

From `App.tsx`:

| Path | Screen | Role gate |
|---|---|---|
| `/login` | Sign in | public |
| `/signup` | Explains that accounts are administrator-created | public |
| `/` (signed out) | Public landing page | public |
| `/change-password` | Forced or voluntary change | authenticated |
| `/` (signed in) | Dashboard | authenticated |
| `/customers`, `/customers/:id` | Customers, Customer 360 | authenticated |
| `/applications`, `/applications/new`, `/applications/:id` | List, wizard, detail | authenticated |
| `/review` | Review queue | `REVIEWER`, `AUDITOR`, `ADMIN` |
| `/credit` | Credit approval queue | `CREDIT_OFFICER`, `AUDITOR`, `ADMIN` |
| `/disbursement` | Disbursement queue | `DISBURSEMENT_OFFICER`, `AUDITOR`, `ADMIN` |
| `/core-banking` | Core banking + reconciliation | authenticated |
| `/reports`, `/reports/:code` | Reports | authenticated |
| `/utilities` | Utilities | authenticated |
| `/admin` | Administration | `ADMIN`, `AUDITOR` |
| `/audit` | Audit log | `ADMIN`, `AUDITOR` |
| `/verification` | Verification Center | `ADMIN` (demo profile only) |
| `/applications/:id/form/print`, `/applications/:id/receipt` | Print views, outside the layout | authenticated |
| `*` | Not found | — |

### 3.1 `RequireAuth`

```tsx
if (loading) return null;
if (!user && location.pathname === '/') return <LandingPage />;
if (!user) return <Navigate to="/login" state={{ from: … }} />;
if (user.mustChangePassword && pathname !== '/change-password') return <Navigate to="/change-password" />;
if (roles && !hasRole(...roles)) return <NotFoundPage forbidden />;
```

Four behaviours worth noting:

* `/` is the **front door**: a signed-out visitor gets the landing page rather than a
  redirect, and the same path becomes the dashboard once signed in.
* The intended path is remembered in router state, so sign-in returns the user there.
* A pending password change traps every route.
* A role failure renders a **forbidden** page rather than a blank screen or a redirect loop.

The gate is a convenience, not the security boundary: the server enforces the same matrix
three times over (see [11_AUTHENTICATION_AND_AUTHORIZATION.md](11_AUTHENTICATION_AND_AUTHORIZATION.md)).

## 4. The API client

`lib/api.ts` is a thin `fetch` wrapper with four jobs.

**CSRF.** Before any non-`GET` request it ensures the `XSRF-TOKEN` cookie exists — fetching
`/api/v1/auth/csrf` once if not, with a shared in-flight promise so parallel mutations
trigger only one fetch — and sends the value as `X-XSRF-TOKEN`.

**Credentials.** Always `credentials: 'same-origin'`; the session cookie is `HttpOnly` and
never read by JavaScript.

**Errors.** A non-2xx response becomes an `ApiError` carrying `status`, `code`,
`errors[]`, `details` and `traceId`, with `fieldMap()` turning `errors[]` into
`{ field: message }` for direct use by React Hook Form. The message shown to the user is
the server's `detail`.

**Session loss.** A 401 on anything other than sign-in or `/auth/me` dispatches a
`los:unauthorized` window event; `AuthProvider` clears the user and the query cache, so the
whole application falls back to the sign-in page at once, from anywhere.

A `204` returns `undefined` rather than attempting to parse a body — which is why the
anonymous `/auth/me` returns 204 instead of 401, keeping the browser console clean on the
landing page.

## 5. Authentication state

`lib/auth.tsx` provides `AuthProvider` and `useAuth`:

| Member | Purpose |
|---|---|
| `user` | The `Me` record: user code, name, roles, branch, `mustChangePassword` |
| `loading` | True until the first `/auth/me` resolves — routes render nothing meanwhile, so no screen flashes |
| `login`, `logout`, `refresh`, `setUser` | — |
| `hasRole(...roles)` | Used by both `RequireAuth` and the navigation |
| `idleWarning`, `stayActive` | Idle handling |

Idle handling mirrors the server: a warning at **13 minutes** and expiry at **15**
(`SESSION_MS` / `WARN_MS`), matching `LOS_SESSION_IDLE_MINUTES`. The user is warned before
the server drops them, rather than discovering it on their next click. A
`los:password-change` event (raised when the server reports a change is required) navigates
to `/change-password` from anywhere.

## 6. Server state

TanStack Query owns everything that comes from the API. Conventions:

| Convention | Detail |
|---|---|
| Query keys | Hierarchical and derived from the URL, e.g. `['applications', filters]`, `['application', id, 'history']` |
| Mutations | Invalidate the narrowest set of keys that could have changed, then show a toast |
| Lists | Server-paginated; `page` and `size` are query parameters and live in the URL |
| Filters | URL-synced, so a filtered view is a shareable link and the back button works |
| Polling | Only where it earns its place: the utilities heartbeat and the core-push pending count |
| Loading | Skeletons shaped like the content, so the layout does not jump |
| Errors | Rendered in place with the server's message and the trace id, with a retry |

There is no Redux-style store because there is almost no client state: what the user sees is
server state plus the URL.

## 7. Components

### 7.1 `Layout.tsx`

The authenticated shell:

* **Ink rail** — collapsible navigation grouped as Overview, Lending, Operations, Control.
  Items declare `roles` and `demoOnly`, and are filtered with `hasRole`, so the rail shows
  only what the user can actually open. `countKey` puts a live waiting-count badge on the
  review and credit items.
* **Top bar** — breadcrumbs derived from the route, a Ctrl/⌘+K command palette for pages
  and records, a global search, the **business-date badge** (amber and linking to Admin when
  overridden), a core-push heartbeat pill that turns red when the push is unhealthy, an
  alert bell with a count, and a user chip with role labels.
* **Mobile** — the rail becomes a sheet behind a labelled menu button.

### 7.2 `ui.tsx` — the kit

Button, Input, Select, Textarea, Checkbox, Field (label, hint, error), Card, Table with
sortable headers, Pagination, Modal, Drawer, Tabs, Badge, Pill, Skeleton, EmptyState,
ErrorState, Toast with `ToastProvider` (announced through `aria-live`), Tooltip,
CopyButton, and `DateInput`.

### 7.3 `domain.tsx` — domain widgets

StatusPill (using the server's display label, so `APPROVED` reads *Credit Approval*),
StageTracker, RuleChecklist (pass/fail with expected and actual), FoirGauge, MoneyText
(renders the exact string), AmortisationTable, HistoryTimeline, DocumentList,
ReconciliationPanel, SqlDrawer.

### 7.4 `actions.tsx` — the action modals

One modal per workflow action: Submit, Review decision, Credit decision, Disburse,
Acknowledge alert, Run utility, Reset password. Each one owns the confirmation text, the
reason field with its minimum length, and the mapping of server field errors back onto its
inputs. Keeping them together is what makes the confirmation wording consistent — and the
disburse modal is the one that requires typed confirmation and shows the amount locked.

## 8. Styling

`styles/tokens.css` holds the design tokens — the sapphire `#0E2A47`, blue `#1E4C7C` and
gold `#C9A227` palette, the type scale, spacing, radii and shadows. Every component reads
tokens; no component hard-codes a colour.

| Rule | Reason |
|---|---|
| CSS Modules, co-located with the component | Class names are locally scoped; dead CSS is obvious |
| Tabular numerals for every figure | Columns of money line up |
| `assetsInlineLimit: 0` in Vite | Nothing is inlined, so the CSP can forbid inline scripts and styles outright |
| Self-hosted fonts | No third-party origin in the CSP |
| Print stylesheets | The Application Form and receipt print views are real pages, not screenshots |
| Contrast chosen by computed ratio | Text at 4.5:1 or better; status pills use dark text on tints |

Dark theme was optional in the brief and is **not** built — see
[SELF_AUDIT.md](SELF_AUDIT.md).

## 9. Money and formatting in the browser

The API sends money as **strings**. `lib/format.ts`:

* formats with Indian digit grouping (`1,00,000.00`, `12,34,56,789.00`);
* keeps the exact string for display — every amount on screen is the server's value,
  never a re-computed one;
* does the little arithmetic it needs (summing a column) with **`BigInt` on minor units**,
  never `Number`;
* converts to a JS number **only** for chart geometry, where the value drives pixels and
  not a decision.

`format.test.ts` covers zero, sub-rupee values, lakh and crore grouping and negatives
against the same cases as the Java `IndianCurrencyFormatterTest`, so the two formatters
cannot drift.

## 10. Development and build

```powershell
cd frontend; npm ci; npm run dev     # http://localhost:5173
```

The dev server proxies `/api` and `/actuator` to `http://localhost:8080`, overridable with
`BACKEND_PORT`. `target/`, `playwright-report/` and `test-results/` are excluded from the
file watcher because this folder is also a Maven module and watching jars there can crash
the dev server with `EBUSY` on Windows.

| Script | Does |
|---|---|
| `npm run dev` | Vite dev server with HMR |
| `npm run build` | `tsc -b` then `vite build` into `dist/` |
| `npm run typecheck` | Types only |
| `npm run lint` | ESLint, `--max-warnings 0` |
| `npm test` | Vitest |
| `npm run e2e` | Playwright |

In the Maven build, `frontend-maven-plugin` installs Node locally and runs `npm ci` and
`npm run build`, then `dist/` is packaged as a resource jar on the web module's classpath.
CI therefore needs no separate front-end step, and a release cannot ship a stale bundle.

## 11. Accessibility and UX

| Area | What is done |
|---|---|
| Keyboard | Full tab order; Ctrl/⌘+K palette; Escape closes modals and drawers; shortcuts on the queues |
| Screen readers | Labelled regions and controls, `aria-expanded` on disclosures, `aria-live` toasts, navigation counts announced ("Review queue, 3 waiting") |
| Contrast | Chosen by computed ratio: text 4.5:1 or better |
| States | Skeletons, empty states and error states on every data surface — never a blank panel |
| Feedback | Server field errors inline on the field that caused them, with the `traceId` available for support |

Measured gaps, stated honestly: axe and Lighthouse were not run, and browser-console
output was not asserted on every page. See [SELF_AUDIT.md](SELF_AUDIT.md).

Related: [03_SYSTEM_ARCHITECTURE.md](03_SYSTEM_ARCHITECTURE.md) · [09_API_DOCUMENTATION.md](09_API_DOCUMENTATION.md) · [18_FRONTEND_USER_GUIDE.md](18_FRONTEND_USER_GUIDE.md)
