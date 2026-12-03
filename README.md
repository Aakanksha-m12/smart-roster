# DATASTRAW Smart Roster Management System

A production-shaped roster planner for a multi-brand D2C support operation. It turns
brand operating calendars, process demand, people, skills, leave and weekly-off policy
into a monthly roster that is **honest about what it cannot cover**, explains every gap,
and refuses to publish a roster that breaks a hard rule.

- **Backend:** Java 17, Spring Boot 4, Spring Security (session + CSRF), Spring Data JPA,
  Flyway, MySQL 8.4
- **Scheduler:** pure Java, deterministic, seeded, no framework dependencies
- **Frontend:** React 19 + TypeScript + Vite, served by the same Spring Boot jar
- **Deploy:** one Docker image + one MySQL database

---

> **Assessment build.** Backend `mvn verify` passes **48 unit + 41 integration tests**;
> frontend production build passes.

**Live demo:** <https://smart-roster-elq5.onrender.com>

The public instance runs the Docker image on Render's free tier against a TiDB Cloud
Starter (MySQL-compatible) database. It is seeded with synthetic demo data and the five
demo logins below, so the assessment can be opened without setup. A free Render service
sleeps after 15 minutes idle: the first request can take 30-60 seconds to wake.

**Stack:** Java 17 · Spring Boot 4 · Spring Security · MySQL 8.4 / TiDB · Flyway · React 19 · TypeScript · Docker

---

## 1. What it does

| Area | Behaviour |
| --- | --- |
| Roster generation | Builds weekly offs first, then fills each day's brands, then adds qualified relief, then improves the plan with a seeded local search. Same input + same seed = same roster. |
| Coverage | Counts a person once per **brand-day**. Working brand B credits every open process of B the employee is assigned to. The headline caps each brand-process at its requirement, so **covered + deficit = required**; overstaffing one process can never hide a gap in another. Required, covered and deficit are reported per brand-process and per day. |
| Demand opt-in | A brand only creates demand for processes it actually buys. `brand_process.active = false` removes that demand without deleting history. The demo data seeds **Wildflower Kids / Abandoned Cart** as inactive, so the effect is visible without editing anything. |
| Weekly offs | Rest rule: never more than 6 consecutive working days. `ROLLING_7` and `ONE_PER_ISO_WEEK` are supported. `FIXED`, `PREFERRED` and `FLEXIBLE` preferences are distinct. |
| Weekends | Company and pod off caps are separate for Saturday/Sunday (default 20%) because weekends are peak-volume days. |
| Validation | Hard blockers: uncovered demand, under-minimum headcount, leave clash, working on a closed day, >6 consecutive days, missing ISO-week rest, missing FIXED off, unauthorised brand-process, missing/corrupt cells, unknown employee. Soft warnings: off-cap pressure, resource contention, preference misses, coverage gaps. |
| Publish | Integrity blockers always block publish. Coverage gaps can be published only with an explicit acknowledgement and a written reason, and the decision is audited. |
| Repair | Creates a new draft from a published version, keeps manual/locked cells, re-scores the merged plan, and drops stale non-working statuses. |
| Comp-off | Earned from holiday work (and flexible weekly-off work where policy allows) on publish, one credit per employee-day. A credit is never invented for a partial first ISO week whose earlier rest days are unobservable; the previous month's roster supplies those boundary rest days when it exists. Taking a comp-off on a draft consumes the credit and refreshes coverage. |
| Explainability | Every conflict says who, which day and which brand-process, with a suggested fix. Administrators land on a **Summary** (coverage, structural gaps, pending leave, brands at risk) before the grid. The roster page has a "How to read this roster" panel, employee role/pod/brand labels, coverage percentage, and a "Where the gap is" table. Relief and multi-brand cells show the brand code (`AUR·CS*`), and structural capacity gaps are labelled separately from fixable scheduling violations. |
| Exports | Real `.csv` and Apache POI `.xlsx` downloads, scoped to what the signed-in role may see. |
| Accounts | Administrators provision logins from the **Accounts** tab. There is no public sign-up. A generated (or supplied) temporary password must be changed at first login, and resetting a password revokes that user's other sessions. |
| Availability | Employees and managers can record date-range unavailability (`TRAINING` / `MEETING` / `PERSONAL` / `OTHER`), preview the roster impact, and have the engine treat the block as non-workable. |
| Security | Session cookie + CSRF, BCrypt(12), login throttling, forced password change, server-side role and pod scoping on every query, append-only audit grants, strict CSP/HSTS/frame headers. |

---

## 2. Demo accounts

Demo users are created only when demo mode is enabled **and** `app_user` is empty. The
`local` profile enables it by default; the public assessment instance enables it explicitly
with `APP_DEMO_USERS_ENABLED=true` (see section 10). A normal `prod` deployment leaves it
off and uses the bootstrap administrator instead. In the Docker Compose stack the demo
logins are enabled with the passwords below.

| Email | Role | Scope |
| --- | --- | --- |
| `admin@datastraw.in` | ADMIN | Everything |
| `admin2@datastraw.in` | ADMIN | Everything (second approver) |
| `alpha.lead@datastraw.in` | POD_LEAD | Pod 1 (Alpha Support) |
| `beta.lead@datastraw.in` | POD_LEAD | Pod 2 (Beta Growth) |
| `employee@datastraw.in` | EMPLOYEE | One employee |

Default demo passwords (override with `DEMO_*_PASSWORD`):

- Admin (both admin accounts): `Admin@12345`
- Pod lead: `PodLead@12345`
- Employee: `Employee@12345`

> These are demo credentials. The `prod` profile disables demo users by default and
> requires `APP_BOOTSTRAP_ADMIN_EMAIL` / `APP_BOOTSTRAP_ADMIN_PASSWORD` for the first
> admin. The public assessment instance is the deliberate exception: it sets
> `APP_DEMO_USERS_ENABLED=true` and holds only synthetic data. Do not copy that setting to
> a deployment with real employee data.
>
> The seeded second admin exists so an account that is linked to an employee cannot
> approve its own leave; in production create the second ADMIN in **Accounts** before
> an administrator takes leave.

The login page does **not** advertise these accounts by default. The clickable demo list
and the pre-filled administrator form are compiled in only when the frontend is built with
`VITE_DEMO_ACCOUNTS=true`; the default is `false`, so a normal build shows an empty form.
The public assessment instance is built with `VITE_DEMO_ACCOUNTS=true` so a reviewer can
sign in in one click. Local builds keep the accounts in the database, so you can still type
them by hand. The sign-in card also states that accounts are administrator-provisioned;
the demo buttons only fill the form, and any account created in **Accounts** signs in
through the same email/password fields. For a throwaway demo build that should advertise
them:

```powershell
$env:VITE_DEMO_ACCOUNTS = "true"
docker compose --profile full up -d --build app
```

There is deliberately **no public sign-up**. A roster contains personal data, so accounts
are provisioned by an administrator: sign in as an admin, open **Accounts**, choose the
role and pod/employee scope, and hand over the one-time temporary password. The new user
must change it on first login. Resetting a password also invalidates that user's other
active sessions.

---

## 3. Quick start

### Option A - full Docker stack (recommended)

Requires Docker Desktop with Compose. The first build downloads Maven/npm dependencies,
so it needs internet access.

```bash
cp .env.example .env          # Windows: copy .env.example .env
docker compose --profile full up -d --build
```

Open **http://localhost:8080**.

Useful commands:

```bash
docker compose --profile full ps
docker compose --profile full logs -f app
docker compose --profile full down          # keep the database volume
docker compose --profile full down -v       # wipe the database too
```

The MySQL container initialises two users on first start:

- `roster_migrator` - DDL, used only by Flyway
- `roster_app` - DML, used by the running application

The one-shot `db-grants` service then replaces the broad schema grant with per-table
grants. In particular `roster_app` gets `INSERT` and `SELECT` only on `audit_log`, so an
application bug cannot rewrite history. It exits `0` when the grants are applied; check it
with `docker compose --profile full logs db-grants`.

### Option B - local development

1. Start MySQL only:

   ```bash
   docker compose up -d mysql
   ```

2. Run the backend with the local profile:

   ```powershell
   cd backend
   $env:SPRING_PROFILES_ACTIVE="local"
   $env:DB_URL="jdbc:mysql://localhost:3306/rosterdb?useSSL=false&allowPublicKeyRetrieval=true&serverTimezone=Asia/Kolkata"
   $env:DB_USER="roster_app"; $env:DB_PASSWORD="apppw"
   $env:FLYWAY_USER="roster_migrator"; $env:FLYWAY_PASSWORD="migratorpw"
   $env:DEMO_USERS_ENABLED="true"
   $env:DEMO_ADMIN_PASSWORD="Admin@12345"
   $env:DEMO_LEAD_PASSWORD="PodLead@12345"
   $env:DEMO_EMPLOYEE_PASSWORD="Employee@12345"
   .\mvnw.cmd spring-boot:run
   ```

3. Run the frontend dev server in another terminal:

   ```bash
   cd frontend
   npm ci
   npm run dev
   ```

   Vite serves on `http://localhost:5173` and proxies `/api` to `http://localhost:8080`.

### Option C - build a jar and run it

```powershell
cd frontend; npm ci; npm run build

cd ..
New-Item -ItemType Directory -Force backend\src\main\resources\static | Out-Null
Copy-Item -Recurse -Force frontend\dist\* backend\src\main\resources\static\

cd backend
.\mvnw.cmd package -DskipTests
java -jar target/roster-0.0.1-SNAPSHOT.jar
```

The copy step is required: Maven does not bundle the SPA on its own, so the jar would
serve the API and a blank `/` without it. The Dockerfile performs the same copy. With
`frontend/dist` in `src/main/resources/static`, the jar serves the API and the SPA from
one port.

---

## 4. Configuration

All secrets and environment-specific values come from the environment. There are no
committed database or Flyway passwords.

| Variable | Purpose | Default |
| --- | --- | --- |
| `PORT` | HTTP port | `8080` |
| `SPRING_PROFILES_ACTIVE` | `local` or `prod` | unset |
| `DB_URL` | JDBC URL | local MySQL |
| `DB_USER` / `DB_PASSWORD` | Runtime DML user | `roster_app` / blank |
| `FLYWAY_USER` / `FLYWAY_PASSWORD` | Migration DDL user | `roster_migrator` / blank |
| `OFF_CAP_COMPANY_SHARE` | Max share of the company off on a weekday | `0.30` |
| `OFF_CAP_POD_SHARE` | Max share of a pod off on a weekday | `0.35` |
| `OFF_CAP_WEEKEND_SHARE` | Max share off on Sat/Sun | `0.20` |
| `SESSION_COOKIE_SECURE` | Require HTTPS for the session cookie | `false` |
| `CORS_ALLOWED_ORIGINS` | Extra SPA origins (prod only) | blank |
| `DEMO_USERS_ENABLED` | Create demo logins | `true` in local only |
| `APP_DEMO_USERS_ENABLED` | Explicit `prod` opt-in for demo logins (synthetic data only) | `false` |
| `DEMO_ADMIN_PASSWORD` / `DEMO_LEAD_PASSWORD` / `DEMO_EMPLOYEE_PASSWORD` | Demo passwords | generated if blank |
| `VITE_DEMO_ACCOUNTS` | Show demo logins on the login page (build-time) | `false` |
| `APP_BOOTSTRAP_ADMIN_EMAIL` / `APP_BOOTSTRAP_ADMIN_PASSWORD` | First production admin | blank |
| `LOGIN_MAX_FAILURES` / `LOGIN_MAX_IP_FAILURES` / `LOGIN_WINDOW_MINUTES` | Login throttling | `5` / `20` / `15` |
| `TRUST_FORWARDED_HEADERS` | Trust `X-Forwarded-For` from a known proxy | `false` |

`.env.example` documents the same values. Copy it to `.env`; never commit `.env`.

---

## 5. Architecture

```
React SPA (Vite build)
   |  session cookie + X-XSRF-TOKEN
   v
Spring MVC controllers  ->  services  ->  repositories (JPA / JdbcTemplate)
                                   |
                                   v
                    EngineInputAssembler (pure data snapshot)
                                   |
                                   v
   DemandGrid -> FeasibilityChecker -> OffPlacer -> DayAssigner
              -> ReliefAssigner -> LocalSearch -> RosterScorer
                                   |
                                   v
                    RosterPersistenceService (roster, roster_day, coverage)
```

The scheduler is deliberately a **pure Java package** (`engine`) with no Spring, JPA or
database types. It can be unit-tested with plain records. Services assemble an
`EngineInput` snapshot and persist the resulting `RosterPlan`.

Key engine classes:

| Class | Responsibility |
| --- | --- |
| `DemandGrid` | Expands brand-process calendars into required headcount per day. |
| `FeasibilityChecker` | Proves which gaps are structural and gives each a cause. |
| `OffPolicy` / `RestRules` | One definition of weekly-off entitlement and the 6-day rest rule. |
| `OffPlacer` | Dynamic program that places offs most-constrained-first, with FIXED days hard. |
| `DayAssigner` | Fills each brand-day, crediting every open process the person owns. |
| `ReliefAssigner` | Adds qualified idle people without changing master-data assignments. |
| `LocalSearch` | Seeded, capped improvement over swap/move/steal moves. |
| `CoverageCounter` | The single brand-day coverage rule used everywhere. |
| `RosterValidator` | Re-derives every rule from the persisted plan. |
| `RosterScorer` | Explains the score as weighted components. |

---

## 6. Scheduling rules

### Hard rules (publish blockers)

1. No employee works more than six consecutive days, including a run carried in from
   the previous month.
2. `ONE_PER_ISO_WEEK` employees get their rest credit in every ISO week, with boundary
   credits carried from the previous month.
3. A `FIXED` weekday is an off on every occurrence the employee could work. Extra offs
   elsewhere are allowed; a missing fixed day is a blocker.
4. Approved leave and availability blocks are never rostered.
5. No work on a brand-closed day or a brand public holiday.
6. Every required brand-process slot must have its minimum headcount.
7. Every working cell must name a process the employee is actually assigned to.
8. Every employee-day cell must exist and carry a valid status.
9. A comp-off must be backed by a credit when taken through the API.

### Soft rules (reported, not silently ignored)

- Company/pod daily off caps, including the lower weekend cap.
- Off-preference misses for `PREFERRED` employees.
- Resource contention: a qualified person is working another brand while this one is short.
- Coverage gaps that are structurally unavoidable.

Coverage gaps stay blockers in the conflict report, but an administrator may publish
with `acknowledgeGaps=true` and a reason. The acknowledgement and count are audited.
That is the difference between "we chose to accept this" and "the tool hid it".

---

## 7. Data dictionary

| Table | Meaning |
| --- | --- |
| `pod` | Team that owns people. |
| `employee` | Person, code, role title, employment type, status, pod. |
| `brand` | Client brand. |
| `process` | Business process (CS, ACC, NDR, Retention, Catalog). |
| `brand_process` | A brand buying a process, with its calendar, minimum headcount, priority and `active` flag. Inactive means "no demand", not "deleted". |
| `operating_calendar` | Weekday mask and public-holiday behaviour for a brand-process. |
| `assignment` | Employee assigned to a brand-process with allocation %, primary flag and effective dates. |
| `employee_eligibility` | `PRIMARY` / `TRAINED` / `SHADOW` skill links. SHADOW does not count as cover. |
| `weekly_off_policy` | Rule (`ROLLING_7` / `ONE_PER_ISO_WEEK`), offs per week, preferred days, `FIXED`/`PREFERRED`/`FLEXIBLE`. |
| `leave_request` | Leave with status, dates and decision audit. |
| `availability_block` | Whole-day unavailability over a date range (training, meeting, personal, other); never rostered. |
| `public_holiday` | Company-wide or brand-scoped holiday. |
| `coverage_override` | Per brand-process per day headcount override. |
| `roster` | One month/version with status, seed, score, config hash and row version. |
| `roster_day` | One employee-day: status, brand, brand-process, manual/relief/locked flags, note. |
| `roster_coverage` | Persisted required/covered/deficit per brand-process/day, rebuilt on change. |
| `comp_off_ledger` | Earned/availed/expired/revoked comp-off credits, one per employee-day. |
| `app_user` | Login, role, employee/pod scope, must-change-password flag. |
| `audit_log` | Who changed what, including publish acknowledgements. |

---

## 8. API surface

All endpoints are under `/api` and require a session except `/api/auth/login`,
`/api/auth/me`, and the health endpoint. Mutations require the `X-XSRF-TOKEN` header
whose value is the `XSRF-TOKEN` cookie.

| Method | Path | Purpose |
| --- | --- | --- |
| `GET` | `/api/auth/me` | Session state, role and CSRF token bootstrap. |
| `POST` | `/api/auth/login` | Sign in. |
| `POST` | `/api/auth/logout` | Sign out. |
| `POST` | `/api/auth/change-password` | Change own password. |
| `GET` | `/api/rosters?month=YYYY-MM` | List versions visible to the user. |
| `GET` | `/api/rosters/{month}` | Full roster view (`version` optional). |
| `POST` | `/api/rosters/{month}/generate` | Generate a new draft. |
| `GET` | `/api/rosters/{month}/coverage` | Required/covered/deficit + per-brand-process gaps. |
| `GET` | `/api/rosters/{month}/conflicts` | Validated conflict report. |
| `PATCH` | `/api/rosters/{month}/cells` | Edit one cell. |
| `POST` | `/api/rosters/{month}/off-swap` | Move a weekly off. |
| `POST` | `/api/rosters/{month}/comp-off` | Take a comp-off on a draft. |
| `POST` | `/api/rosters/{month}/publish` | Publish (gaps need `acknowledgeGaps` + `reason`). |
| `POST` | `/api/rosters/{month}/repair` | Create a repaired draft. |
| `GET` | `/api/rosters/{month}/diff` | Diff two versions. |
| `GET` | `/api/rosters/{month}/export.csv` / `.xlsx` | Download the roster. |
| `GET/POST/PATCH/DELETE` | `/api/master-data/**` | Pods, brands, processes, employees, assignments, calendars, holidays, brand-processes, overrides, eligibility. |
| `GET/POST/PATCH` | `/api/leave/**` | Leave requests, impact preview and decisions. |
| `GET/POST` | `/api/comp-off/**` | Credit list, per-employee summary, manual grant. |
| `GET/POST/PATCH` | `/api/accounts/**` | Administrator-only account provisioning, role/scope changes and password reset. |
| `GET/POST/PATCH/DELETE` | `/api/availability/**` | Scoped unavailability blocks plus a roster impact preview. |

---

## 9. Tests and verification

```powershell
cd backend
.\mvnw.cmd -o test -DskipITs        # 48 unit tests
.\mvnw.cmd -o verify                # 48 unit + 41 integration tests (needs MySQL/Docker)
```

```bash
cd frontend
npm run build                        # TypeScript + Vite production build
```

What the unit tests cover:

- Determinism: same seed produces the same roster.
- Rest rule, carry-over, holiday handling and ISO-week rest.
- Brand-day coverage: one person covers all their open processes.
- Structural gap lower bound for a single-process team.
- FIXED weekly offs, including extra rest days and a 5-Sunday month.
- A brand that works through a public holiday is not treated as holiday-closed on ordinary days.
- SHADOW skill not counting as cover or as a second owner.
- Weekend cap lower than the weekday cap.
- ISO week 52/53 boundary.
- Validator coverage, leave, closed-day and corruption rules.
- Comp-off boundary: a partial first ISO week is not credited when the earlier rest days
  are unobservable, and a prior roster's rest days count against the entitlement.
- Config hashing, CSV and XLSX exports.

The integration test (`RosterPipelineIT`) runs the full pipeline against MySQL,
including Flyway migrations, 33 ACTIVE employees, BENCH exclusion, the inactive
brand-process exclusion, persistence and coverage rows. `SecurityIT` covers the
authorization surface: CSRF, session fixation, login throttling, forced password change,
self-approval refusal (a second admin must decide), cross-pod diff scoping, admin-only
account provisioning, and scoped availability CRUD.

### Clean-database verification (March 2026)

`docker compose --profile full down -v` then `up -d`, then generate and publish:

- Flyway V1–V10 applied; health `UP`; 34 employees, 20 brands, 61 brand-processes
  (60 active, 1 inactive), 5 demo users.
- March 2026 generated with seed `20260301`: **required 1718, covered 1644, deficit 74,
  74 gap days**; Wildflower / Abandoned Cart absent from coverage; **0 hard blockers**
  (the only `blocker` rows are the 74 acknowledgeable coverage gaps).
- Publish refused without acknowledgement; accepted with `acknowledgeGaps=true` and a
  reason. Audit detail records `acknowledgedCoverageGaps: 74` and `compOffCredits: 39`.
- Comp-off after publish: 22 holiday credits (21 on Holi, 1 on Aurelia founder day) and
  17 weekly-off credits. The 18 unverifiable 1 March boundary credits are not created.
- The generator seed changes the exact gap total by a few slots. What stays fixed is the
  arithmetic and the refusal to hide a gap; quote the seed alongside any exact number.
- Demand toggle on Aurelia / Customer Support: required falls 1718 → 1686 and the row
  disappears immediately; reactivating restores 1718. Both changes are audited.
- Repair from published v1 keeps a locked manual `WEEKLY_OFF` cell in the new draft.
- Pod-lead scope: 6 Alpha employees, 11 brand-processes, coverage required 318; the CSV
  and XLSX exports contain the same 6 people.

### Production Compose verification

The production override was also run once against a clean volume, behind a local HTTPS
proxy (Caddy with an internal certificate):

- `SPRING_PROFILES_ACTIVE=prod`, demo users off, `SESSION_COOKIE_SECURE=true`; the
  bootstrap admin was the only account on the fresh database.
- The bootstrap login returned `mustChangePassword: true`; the roster API refused requests
  until the password was changed (HTTP 403), then allowed them.
- December 2026, seed `20261201`: required **1660**, covered **1620**, deficit **40**,
  40 gap days. The capped arithmetic holds: 1620 + 40 = 1660.
- Admin-provisioned pod-lead and employee accounts were created through `/api/accounts`;
  the pod lead saw only Alpha scope (required 318), and a pod lead linked to employee 1
  received HTTP 403 when trying to approve their own leave.
- `db-grants` exited `0`; `roster_app` has `SELECT, INSERT` only on `audit_log`, and an
  attempted `UPDATE` as that user failed with `ERROR 1142`.
- Response headers over HTTPS: HSTS, CSP with `frame-ancestors 'none'`, `X-Frame-Options:
  DENY`, `X-Content-Type-Options: nosniff`; the session cookie is
  `Secure; HttpOnly; SameSite=Lax`.

### Live deployment verification (Render + TiDB)

The public instance at <https://smart-roster-elq5.onrender.com> was smoke-tested through the
API after deploy:

- `/api/auth/me` returns the CSRF bootstrap JSON; admin login with `Admin@12345` succeeds.
- March 2026 was generated, published (score 777494, no hard blockers) and exported:
  CSV 19,178 bytes and XLSX 9,729 bytes with the expected columns.
- April 2026 generated on the free instance in **72.5 s**: 990 day rows, 1,624 coverage
  rows, 67 uncovered person-days.
- Role scoping holds: the employee sees only their own row (employee 7), the Alpha pod lead
  sees 6 people and one pod, and an employee `POST /publish` returns **403**.
- The served bundle contains the demo block and the demo emails, and no database host or
  password string.

---

## 10. Deployment

The app is a single container plus MySQL. Any Docker host works (Railway, Render, Fly.io,
Azure Container Apps, a VPS).

### Compose on a single host (self-contained)

```bash
cp .env.example .env
docker compose -f docker-compose.yml -f docker-compose.prod.yml --profile full up -d --build
```

The production override disables demo users, enables secure cookies, requires the
bootstrap admin variables, and keeps MySQL on the private Compose network. Put HTTPS in
front of the app (Caddy, nginx, Traefik or the platform's load balancer): secure cookies
and HSTS mean the app is not usable over plain HTTP.

### Railway (fastest path)

1. Create a project and add the **MySQL** plugin.
2. Create a service from the GitHub repo; Railway detects the `Dockerfile`.
3. Set:

   ```
   SPRING_PROFILES_ACTIVE=prod
   DB_URL=jdbc:mysql://<mysql-host>:<port>/<database>?useSSL=true&serverTimezone=Asia/Kolkata
   DB_USER=<runtime user>
   DB_PASSWORD=<runtime password>
   FLYWAY_USER=<migration user>
   FLYWAY_PASSWORD=<migration password>
   SESSION_COOKIE_SECURE=true
   APP_BOOTSTRAP_ADMIN_EMAIL=<your admin email>
   APP_BOOTSTRAP_ADMIN_PASSWORD=<strong password>
   ```

4. Deploy and open the generated HTTPS URL. The first start runs Flyway and creates the
   bootstrap admin.

   Managed databases do **not** run the Compose `db-grants` job. After the first start,
   run the hardening script once as an administrator against that database (or translate
   it to the provider's grant UI):

   ```bash
   mysql -h <host> -u <admin> -p < docker/hardening/10-app-grants.sql
   ```

   If the provider's runtime user is not `roster_app`, replace that name in the script
   first. It is idempotent. Without it the runtime user keeps the broader grant created by the
   platform; the app still works, but `audit_log` is no longer append-only at the database
   level.

### Render + TiDB Cloud (how the live demo runs)

The assessment instance is a Render **Web Service** (Docker, `main`, Ohio, free plan) with
a **TiDB Cloud Starter** database. Both have a free tier and neither needs a card. This is
the exact path used for <https://smart-roster-elq5.onrender.com>.

1. **Database.** Create a TiDB Cloud Starter cluster, then create a database (for example
   `rosterdb`) and copy the connection details. TiDB is MySQL-compatible, so the same
   Flyway migrations and JDBC driver work. Use the cluster's public endpoint and keep TLS
   on.
2. **Service.** In Render: **New -> Web Service**, connect the GitHub repo, choose
   **Docker**, branch `main`, region Ohio, instance type **Free**. Render reads the
   `Dockerfile`; no build command or start command is needed.
3. **Environment variables.** Set at minimum:

   ```
   SPRING_PROFILES_ACTIVE=prod
   DB_URL=jdbc:mysql://<host>:4000/rosterdb?sslMode=REQUIRED&allowPublicKeyRetrieval=true&connectionTimeZone=%2B05:30
   DB_USER=<tidb user>
   DB_PASSWORD=<tidb password>
   FLYWAY_USER=<tidb user>
   FLYWAY_PASSWORD=<tidb password>
   APP_DEMO_USERS_ENABLED=true
   DEMO_ADMIN_PASSWORD=Admin@12345
   DEMO_LEAD_PASSWORD=PodLead@12345
   DEMO_EMPLOYEE_PASSWORD=Employee@12345
   VITE_DEMO_ACCOUNTS=true
   TRUST_FORWARDED_HEADERS=true
   JAVA_OPTS=-Xmx300m -XX:MaxMetaspaceSize=128m -XX:+UseSerialGC -Duser.timezone=Asia/Kolkata
   ```

   `VITE_DEMO_ACCOUNTS` is a **build-time** variable: Render passes environment variables
   to the Docker build as build args, so the demo block is compiled into the SPA. The
   `DEMO_*_PASSWORD` values must match the credentials shown on the login page.
   `APP_DEMO_USERS_ENABLED` is the explicit production opt-in from `application-prod.yml`;
   omit it (or set `false`) for a real deployment.
4. **Health and memory.** The free plan gives 512 MB and 0.1 CPU, which is enough for this
   app with the `JAVA_OPTS` above. Health is `GET /actuator/health`. The service sleeps
   after 15 minutes idle and cold-starts on the next request.
5. **Migrations.** The app runs Flyway on boot. The migrations avoid multi-clause `ALTER`
   forms that TiDB cannot resolve (a column added in the same statement as a key that
   references it), so the same scripts run on MySQL 8 and TiDB. The app also sets the
   session time zone to Asia/Kolkata.
6. **Grants caveat.** TiDB Cloud does not let you run the Compose `db-grants` job against a
   separate runtime user in the free Starter setup, so the live demo runs as the cluster
   user with broader privileges. The application code still never updates or deletes
   `audit_log`; the database-level guarantee needs the hardening script on a host where you
   control the grants. See `docker/hardening/10-app-grants.sql`.

> Free-tier caveat: generation on the live instance takes roughly 60-90 seconds for a
> month (the engine is CPU-bound and the free instance has 0.1 CPU). The UI shows
> "Generating." and has no client timeout, so this is a wait, not a failure.

### Any other Docker host

Use the same environment variables. Provide HTTPS and keep `SESSION_COOKIE_SECURE=true`.
If MySQL is external, allow the host's outbound IP.

### Production checklist

- [ ] `SPRING_PROFILES_ACTIVE=prod` (demo users off, secure cookie on).
- [ ] `APP_DEMO_USERS_ENABLED=false` (leave unset) unless this is a synthetic public demo.
- [ ] Strong `APP_BOOTSTRAP_ADMIN_PASSWORD`; change it after first login if shared.
- [ ] Separate DDL (`FLYWAY_*`) and DML (`DB_*`) users.
- [ ] Run `docker/hardening/10-app-grants.sql` on a managed database (Compose does it
      automatically through `db-grants`).
- [ ] HTTPS in front of the app before enabling secure cookies/HSTS.
- [ ] Database backups enabled.
- [ ] `CORS_ALLOWED_ORIGINS` set only if the SPA is hosted separately.
- [ ] `TRUST_FORWARDED_HEADERS=true` only behind a trusted proxy.
- [ ] Health check on `/actuator/health`.
- [ ] Confirm `docker compose --profile full logs db-grants` exited `0` (Compose only).

### Docker notes

- The image builds the React app, copies `dist` into the Spring static resources, and
  builds the jar in a Maven stage. The first build needs internet for Maven Central and
  npm.
- The runtime image runs as a non-root `app` user.
- `docker-compose.yml` uses the `full` profile for the app so `docker compose up` alone
  starts only MySQL, which is convenient for local development.

### Security and data-protection notes

**Authentication.** There is no public sign-up. Accounts are created by an administrator
and start with a temporary password that must be replaced at first login. Passwords are
BCrypt-hashed (cost 12) and checked against a 12-character upper/lower/digit/symbol policy.
Failed logins are throttled per account and per IP. Login rotates the session id (session
fixation protection), logout invalidates the session, and a password reset revokes the
user's other sessions. In production the session cookie is `HttpOnly`, `SameSite=Lax` and
`Secure`, and CSRF tokens are required for every mutation.

**Authorization.** Controllers use method-level role checks, and services apply a
server-side scope guard: a pod lead can only read or change their pod, and an employee only
their own row. Roster views, coverage, conflicts, diffs, repairs and exports all use the
same scoped snapshot, so a crafted request cannot widen the result set. Account
provisioning, master-data calendar impact and destructive master-data operations are
ADMIN-only.

**Database roles.** The application connects as a DML user and Flyway as a DDL user. In the
single-container Compose setup the app process also holds the Flyway credential so it can
migrate on first boot; for strict separation, run Flyway as a separate job and start the
app with `SPRING_FLYWAY_ENABLED=false`. The runtime grant hardening below still applies.

**Audit trail.** Who did what, when, from which IP, and the before/after detail are written
to `audit_log`. The Compose stack replaces the broad schema grant with per-table grants:
the runtime user has `INSERT` and `SELECT` only on `audit_log`, so the application cannot
update or delete history even if a code path is wrong. `TRUST_FORWARDED_HEADERS` is off by
default; turn it on only behind a trusted proxy, otherwise the client controls the logged
IP.

**Personal data.** The system stores employee names, codes, role titles, pod, brand
assignments, leave dates and free-text leave/availability notes. Under India's DPDP Act
2023 this is personal data and the deployer is the data fiduciary. The demo dataset is
synthetic. Before using real employee data:

- keep leave and availability notes factual and avoid health details in free text;
- define a retention period for `audit_log`, `login_attempt` and rosters;
- provide a data-principal access/correction/deletion process (there is no self-service
  export or delete endpoint in this build);
- confirm the rest rules and working-hour limits against applicable labour law and
  contracts (the six-day rule is a scheduling guard, not legal advice; state Shops and
  Establishments Acts and the Factories Act may impose additional weekly-off, spread-over
  and overtime requirements);
- use HTTPS, encrypted backups, a secrets manager, and restrict database access.

**Out of scope for this build:** MFA/SSO, email verification and delivery, WAF/edge rate
limiting, SIEM integration, field-level encryption, and a formal consent/DSAR workflow.
Those are deployment or product decisions, not silently claimed.

---

## 11. Demo script (for the video)

This is the full walkthrough. The timed 4-5 minute cut for the assessment is in
`docs/SUBMISSION.md` section 1.

1. Sign in as admin. The landing **Summary** shows coverage, the structural gap, pending
   leave and brands at risk. **Open roster grid** goes to the calendar.
2. Open **Master Data** and show a brand-process. Point out the **Demand** column and the
   active toggle: a process the brand does not buy is off, so it creates no demand.
3. Generate a month.
4. Read the coverage card: required, covered, deficit and percentage.
5. Open **Structural coverage gaps**. Pick a brand-process and explain the cause: a sole
   owner's weekly off, leave, a closed day, or too few trained people. Contrast it with
   **Fixable scheduling issues** (rest, double-booking, a missed FIXED off).
6. Point at an employee row: code, role, pod and brand ownership are visible. For relief
   or multi-brand people the cell shows the brand too (`AUR·CS*`).
7. Open **Conflicts**. Show a BLOCKER and a soft warning. Try to publish without
   acknowledging gaps - it is refused.
8. Repair or edit one cell, then publish with a written reason. Show the audit entry.
9. Export the `.xlsx`.
10. Sign in as a pod lead and show that only their pod is visible. Sign in as a second
    admin and show that the pod lead cannot approve their own leave.

---

## 12. Assumptions and known limitations

These are deliberate, documented trade-offs rather than hidden behaviour.

1. **Structural deficits are real.** 16 of the 20 demo brands are served by a single
   assigned person. When that person takes a weekly off, the brand-process has a genuine
   gap. The system reports the gap and its cause; it does not invent cover. The fix is
   operational (train a backup, add a person, or change the brand's minimum headcount).
   The demo deliberately seeds no floating relief pool; backups count only when they are
   actually assigned or trained on the process in master data.
2. **Coverage is brand-day based.** A person working a brand covers every open process of
   that brand they are assigned to. This is intentional: otherwise one person would be
   counted once per process and the roster would look overstaffed.
3. **FIXED means every occurrence of the weekday.** A month with five Sundays needs five
   offs for a fixed-Sunday employee. Extra offs for a second weekly off are allowed and
   are not counted as fixed misses.
4. **Employment type and allocation are planning labels.** They are stored and shown but
   do not pro-rate capacity. Part-time/contract hours are a future enhancement.
5. **`ROLLING_7` is enforced through the rest rule plus the weekly entitlement.** The
   validator does not add a separate "more than one off in any rolling 7-day window"
   rule; the six-day maximum and ISO-week checks are the hard constraints.
6. **Regional holidays are brand-scoped or company-wide.** There is no state/city-level
   holiday calendar yet.
7. **Comp-off validation is complete on the API path.** A credit is checked and consumed
   when a comp-off is taken through the roster API. A row edited directly in the database
   could bypass that check; the application has no such edit path.
8. **Locked cells survive repair but are not yet a hard local-search constraint.** Repair
   keeps manual cells and re-scores the merged plan; a future version should feed locks
   into the search itself.
9. **No notification delivery.** Leave decisions, publish events and repairs are audited
   in-app; email/Slack delivery is out of scope.
10. **Eligibility is API-first.** Master-data screens cover the operational entities; the
    eligibility endpoints (`POST`, `PUT`, `DELETE`) are available but not yet a full
    screen.
11. **Demo data is illustrative.** Names, brands and demand are seeded for demonstration,
    not real client data.
12. **Accounts are administrator-provisioned.** There is no public sign-up, email
    verification or self-service password reset. This is deliberate for an internal
    roster, but it means an administrator must deliver temporary passwords out of band.
    Add SSO or email-based reset before using this with a large workforce.
13. **Personal-data operations are manual.** The system does not expose a data-principal
    export or deletion endpoint, and `audit_log` / `login_attempt` retention is left to
    the operator. See the security and compliance notes in section 10.
14. **Database-level audit immutability depends on grants.** Compose applies them via
    `db-grants`; a managed database needs the one-time hardening script. The application
    itself never updates or deletes `audit_log`, but the database guarantee is the grant.
15. **Availability blocks are whole-day.** A training that occupies only the morning
    blocks the whole day. Partial-day capacity is a future enhancement.

---

## 13. Assessment reasoning - eight answers

The questions below are answered from the implementation, not from a slide deck.

**1. How does the scheduler decide who is off, and why that order?**
Offs are placed before any brand assignment, most-constrained-first. A sole owner of an
open process is protected more than a person with a backup. The placer uses a dynamic
program over the month: each candidate off is charged for the coverage it destroys per
brand-process, for pushing the company or pod over the daily cap (lower on weekends), and
for removing a working day. A FIXED weekday is a hard filter; if the calendar cannot
provide enough fixed days, the validator reports the miss instead of silently moving it.
Placement before assignment matters because an off chosen after the fact would either
break the rest rule or look like a coverage bug.

**2. How is coverage counted, and why is that the honest number?**
Coverage is counted once per brand-day: a person working brand B credits every open
process of B they are assigned to. The old model counted the same person once per process,
which inflated both coverage and the apparent size of the team. `required`, `covered` and
`deficit` are persisted per brand-process per day and rebuilt on every change. If 11 are
needed and 9 are on, the report says 9 covered and 2 short - it never rounds up.

**3. Why can a roster with gaps still be published?**
Because some gaps are a business decision, not a bug. A brand with one trained person
will be short when that person rests. The integrity blockers (rest, leave, closed days,
missing cells, unauthorised assignment, FIXED misses) always block publish. Coverage
gaps block too unless an administrator explicitly acknowledges them with a written
reason, and that acknowledgement is audited with the count. Hiding the gap would be
worse than accepting it visibly.

**4. How do you stop a brand that does not buy a process from creating demand?**
`brand_process.active` is an explicit opt-in flag. Inactive brand-processes are filtered
out when the engine input is assembled, their assignments are excluded from demand, and
their coverage rows are not rebuilt. They are not deleted, so history, assignments and
past rosters remain intact. The Master Data screen exposes the flag as a Demand toggle.

**5. How are weekends treated differently?**
Saturday and Sunday carry the highest customer volume, so the daily off cap is separate
and lower: 30% company / 35% pod on weekdays, 20% on weekends by default. Both the placer
and the validator use the same `OffCaps` type, so generation and inspection cannot
disagree. The shares are environment variables, not constants.

**6. How do you know the roster is deterministic and correct?**
The engine takes a seed and an iteration cap; the only randomness is one `Random`
instance, and no move is accepted on a tie. The tests generate the same month twice and
compare every cell and the score. Correctness is checked by re-deriving every rule from
the persisted plan, not by trusting the generator's own bookkeeping. The validator,
repair, exports and UI all call the same `CoverageCounter`, `RestRules` and `OffPolicy`.

**7. What was the hardest bug you found, and how did you fix it?**
Four, all in the rules rather than the UI. First, the off placer could place **zero** offs
for a FIXED employee: the target was the plain rest minimum (four), but a month with five
Sundays needs five offs, so the strict fixed-day filter had no feasible path. The fix grows
the target to the number of fixed days the calendar offers. Second, the validator counted
every off that was not on the fixed weekday as a violation, so a person with two weekly offs
was blocked even though their fixed Saturday was correct. The fix checks that every
schedulable fixed day has an off, and allows extra rest days elsewhere. Third - and the most
expensive in data - `DemandGrid.isHolidayForEmployee` inverted the holiday test, so a brand
that stays open on public holidays looked like a holiday on **every** day. Publishing March
silently created 101 comp-off credits, almost all on ordinary days. The function now tests
whether the holiday actually closes every normally-open assigned process, and comp-off is
credited only when the brand that was actually worked has a holiday. A regression test locks
the ordinary-day case in place. Fourth, weekly-off comp-off was credited across an
unobservable month boundary: a month starting mid-week has a partial first ISO week, and
without the previous roster the system cannot prove the person had not already taken their
weekly off. That is now skipped, and a real previous roster contributes its boundary rest
days instead. Both ledger bugs were found by inspecting the audit trail after publish, not
by the UI, which is exactly why the ledger and the audit trail matter.

**8. What would you do next with more time?**
Feed locked cells into the local search as hard constraints; add employment-type and
allocation-aware capacity; add state-level holiday calendars; add a comp-off ledger check
for any row that bypasses the API; add an eligibility screen; and replace the demo
single-owner brands with a realistic training matrix. The first two change scheduling
quality; the rest close audit and UX gaps.

---

## 14. Troubleshooting

| Symptom | Likely cause | Fix |
| --- | --- | --- |
| App container exits with `Unable to access jarfile` | Old image entrypoint path | Rebuild: `docker compose --profile full up -d --build app`. Current image uses `/app/app.jar`. |
| `Access denied` for `roster_app` | MySQL volume created before `docker/init/01-users.sh` | `docker compose down -v` and start again, or create the users manually. |
| `db-grants` exits non-zero / times out | Flyway did not finish, or the grant script was edited | Check `docker compose --profile full logs app db-grants`; run `docker/hardening/10-app-grants.sql` by hand as root. |
| Flyway fails with no password | `FLYWAY_PASSWORD` not set | Set it in `.env` or the host environment. |
| Login returns 403 | Missing CSRF token | The SPA bootstraps `/api/auth/me` first; API clients must send `X-XSRF-TOKEN`. |
| Cookie not sent over HTTPS | `SESSION_COOKIE_SECURE=false` in production | Set it to `true` in the `prod` profile. |
| Docker build cannot reach Maven Central | Restricted network | Build the jar on a networked machine or allow `repo.maven.apache.org` and `registry.npmjs.org`. |
| Publish refused with coverage blockers | Gaps not acknowledged | Review the gap table, then publish with `acknowledgeGaps=true` and a reason. |
| Publish refused with `OFF_PREFERENCE_MISS` | A fixed weekday has no off | Restore the fixed day, or change the policy to `PREFERRED`/`FLEXIBLE` in Master Data. |

---

## 15. Repository layout

```
backend/                 Spring Boot app, engine, migrations, tests
frontend/                React + TypeScript SPA
docker/init/             MySQL users created on first start (env-driven)
docker/hardening/        Least-privilege grant script (audit_log is append-only)
docs/APPROACH.md         One-page approach note for the submission
docs/SUBMISSION.md       Demo-video script, LinkedIn draft, deployment checklist
Dockerfile               Multi-stage web + api + runtime image
docker-compose.yml       MySQL always; app under the "full" profile; one-shot grants
docker-compose.prod.yml  Production override: demo off, secure cookie, bootstrap admin
.env.example             Every supported environment variable
```

---

## 16. License and data

This repository contains demonstration data created for the assessment. It is not
affiliated with any real brand. No open-source license is granted; the code is provided
for assessment review.

The public assessment instance deliberately enables the documented demo logins so the
reviewer can sign in without setup; all of its data is synthetic. Do not reuse that
configuration for a deployment that holds real employee data: use the `prod` profile with
demo users off and the bootstrap administrator instead.