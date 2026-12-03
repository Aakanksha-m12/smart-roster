# Submission pack

This file holds the non-code deliverables: the demo-video script, the LinkedIn post and the
final submission checklist. The eight reasoning answers are in `README.md` section 13, and
the approach note is `docs/APPROACH.md`.

## 1. Demo video script (7-8 minutes)

Record at 1440x900 or larger, browser zoom 100%. Keep the mouse deliberate.

| Time | Screen | Say / do |
| --- | --- | --- |
| 0:00 | Login | "This is a multi-brand roster planner. The hard part is not drawing a calendar - it is telling an admin the truth about who is covered." Sign in as `admin@datastraw.in` / `Admin@12345`. Land on the **Summary**. |
| 0:20 | Summary | "Before the grid: coverage, the structural gap, pending leave and the brands at risk. Structural gaps are capacity; fixable scheduling violations are listed separately." Point at **Brands at risk**. |
| 0:30 | Master Data -> Brand-processes | "Demand is opt-in per brand-process. Wildflower Kids does not buy Abandoned Cart Conversions, so the Demand chip is **Not bought**. The row and its assignments stay for history." Toggle it on, show it become Active, toggle it back off. |
| 1:15 | Master Data -> Employees | Point at a row: employee code, role, pod, brand ownership. "Every person is identifiable, not just a name in a grid." |
| 1:45 | Roster -> March 2026 -> Generate | "The planner places weekly offs first, then fills brands, then adds relief, then improves the plan with a seeded search. Same input and seed produces the same roster." |
| 2:30 | Coverage card | "Required, covered and deficit are derived from the plan. If 11 are needed and 9 are on, it says 9 and 2 short - it never rounds up." Read the percentage. |
| 3:00 | Structural coverage gaps | Pick a single-resource brand. "The gap is the owner's weekly off. The fix is a trained backup or a bench assignment, not pretending the slot is covered." Contrast with **Fixable scheduling issues**. |
| 4:00 | Roster grid | Open "How to read this roster". Search an employee. Point at role/pod/brand sublabels and at process codes in cells. Relief and multi-brand cells carry the brand too (`AUR·CS*`). Explain the weekend cap and the FIXED off. |
| 5:00 | Conflicts | Show a BLOCKER and a soft warning. "Integrity blockers cannot be published past. Coverage gaps are different: they need an explicit acknowledgement and a reason." |
| 5:45 | Publish without acknowledgement | "Refused. The server validates the persisted plan, not the generator's bookkeeping." |
| 6:15 | Publish with reason | Enter a reason and publish. "The reason and the gap count are audited." |
| 6:45 | Repair | Create a repaired draft from the published version. "Manual/locked cells survive; the merged plan is re-scored." |
| 7:15 | Logout -> pod lead | Sign in as `alpha.lead@datastraw.in` / `PodLead@12345`. "A pod lead sees their pod, not the company." |
| 7:30 | Self-approval guard | The pod lead requests leave, then tries to approve it. "Refused. A second administrator must decide - no one signs off their own leave." |
| 7:40 | Export | Download the `.xlsx`. "The export is scoped to the signed-in role." |

Optional closing shot: `docker compose --profile full ps` showing the app healthy, and
`http://localhost:8080/actuator/health`.

Optional 30-second shots if time allows:

- **Accounts** (sign in as admin): create a pod-lead account, show the one-time temporary
  password, and note that the user must replace it on first login. Point out that there is
  no public sign-up, and that a reset revokes the user's other sessions.
- **Availability**: add a two-day training block for an employee, run the impact preview,
  and explain that the engine will not roster them on those days. Show that an
  administrator can see all pods while an employee sees only their own blocks.

## 2. LinkedIn post (draft)

> **A roster is only useful if it tells the truth.**
>
> I built a Smart Roster Management System for a multi-brand D2C support operation:
> brand calendars, process demand, people, skills, leave, weekly offs and weekends in one
> planner.
>
> The part I am proudest of is not the scheduler. It is that the numbers are honest.
>
> - Coverage is counted per brand-day. A person covers every open process of the brand
>   they serve. If 11 are needed and 9 are on, the report says 9 and 2 short.
> - A brand that does not buy a process creates no demand. The flag is reversible, so
>   history is never deleted.
> - Weekly offs are placed before shifts. Six consecutive days is a hard limit, a FIXED
>   weekday is a hard off, and Saturday/Sunday have their own lower off cap.
> - A roster that breaks rest, leave, closed days or a FIXED off cannot be published.
>   Coverage gaps can be accepted only with a written reason - and the decision is audited.
> - Every gap names the brand-process, the day and the cause. Every employee row shows
>   code, role, pod and brand ownership.
> - Accounts are admin-provisioned (no public sign-up), passwords are BCrypt-hashed, and
>   the audit log is append-only at the database-grant level.
>
> Built with Java 17 + Spring Boot, a pure-Java scheduling engine, MySQL/Flyway and a
> React/TypeScript SPA, shipped as one Docker image.
>
> Demos and code: [GitHub repo] · [deployed URL]
>
> #Java #SpringBoot #React #TypeScript #Scheduling #D2C #BuildInPublic

## 3. Final submission checklist

- [x] Source code in the working tree, README with setup, architecture and rules.
- [x] `.env.example` with every environment variable.
- [x] One-command local stack: `docker compose --profile full up -d --build`.
- [x] Production override: `docker-compose.prod.yml` (demo off, secure cookie, bootstrap admin).
- [x] Least-privilege database grants, including append-only `audit_log`.
- [x] Admin-only accounts with forced first-login password change; no public sign-up.
- [x] Scoped availability blocks with impact preview.
- [x] Health endpoint: `GET /actuator/health`.
- [x] Demo accounts and the production bootstrap path documented.
- [x] Eight reasoning answers in `README.md` section 13.
- [x] Approach note in `docs/APPROACH.md`.
- [x] Demo-video script above.
- [x] LinkedIn draft above.
- [ ] Record the video and upload it.
- [ ] Create the GitHub repository and push `main`.
- [ ] Deploy to a public HTTPS URL and replace `[deployed URL]`.
- [ ] Run `docker/hardening/10-app-grants.sql` if the deployment uses a managed database.
- [ ] Replace `[GitHub repo]` and paste the final links into the submission form.
- [ ] Do not ship demo credentials to a public production instance; use the `prod`
      profile and `APP_BOOTSTRAP_ADMIN_*`.

If the form asks for a zip instead of a repository link, archive the working tree only:
exclude `.env`, `*.log`, `node_modules/`, `target/`, `dist/` and any local database dump.
The repository's `.gitignore` already covers those paths.

### Verified on a clean database

These are the numbers to quote in the video and the form:

- Flyway V1–V10, health `UP`, 34 employees, 20 brands, 61 brand-processes (60 active).
- March 2026, seed `20260301`: required **1718**, covered **1644**, deficit **74**, gap
  days **74**, **0 structural blockers** (the 74 coverage gaps are acknowledgeable);
  Wildflower / Abandoned Cart absent from coverage. Exact gap totals move by a few slots
  with the generator seed; the arithmetic does not.
- Publish refused without acknowledgement, accepted with a reason; audit detail
  `acknowledgedCoverageGaps: 74`, `compOffCredits: 39`.
- Comp-off: 22 holiday credits + 17 weekly-off credits (no unverifiable boundary credits).
- Demand toggle, repair lock preservation, pod-lead scoping and CSV/XLSX exports verified.
- Accounts: admin creates a scoped user, temporary password is forced to change, and a
  reset revokes other sessions; non-admins receive `403`.
- Leave: a manager linked to an employee cannot decide their own request; a second admin
  can. The guard is covered by `SecurityIT`.
- Availability: self/pod/admin scoping, overlap rejection and impact preview verified.
- Backend: 48 unit tests + 41 integration tests (`SecurityIT` covers CSRF, login throttling,
  self-approval, cross-pod diff scoping, accounts and availability); frontend: production build.
- Docker: clean bootstrap, `db-grants` exits `0`, `audit_log` grants are INSERT/SELECT only,
  health `UP`.
- Production override on a clean volume behind HTTPS: bootstrap admin forced to change
  password, December 2026 required **1660**, covered **1620**, deficit **40**; secure
  cookies, HSTS/CSP headers and admin-provisioned pod/employee accounts verified.

## 4. Deployment in one page

The image is self-contained. Any Docker host with MySQL works.

1. Create a MySQL 8 database and two users: one DDL user for Flyway, one DML user for the
   app. Run `backend/src/main/resources/db/migration` through Flyway on first start (the
   app does this itself).
2. Build and run the image, or point Railway/Render at the repository and let it use the
   `Dockerfile`.
3. Set:

   ```
   SPRING_PROFILES_ACTIVE=prod
   PORT=8080
   DB_URL=jdbc:mysql://HOST:3306/DB?useSSL=true&serverTimezone=Asia/Kolkata
   DB_USER=roster_app
   DB_PASSWORD=...
   FLYWAY_USER=roster_migrator
   FLYWAY_PASSWORD=...
   SESSION_COOKIE_SECURE=true
   APP_BOOTSTRAP_ADMIN_EMAIL=you@example.com
   APP_BOOTSTRAP_ADMIN_PASSWORD=...
   ```

4. Open the HTTPS URL, sign in with the bootstrap admin, change the password, and generate
   a roster. Demo users are disabled under `prod`.
5. If the database is managed, run `docker/hardening/10-app-grants.sql` once as an
   administrator after the first migration. It is idempotent and makes `audit_log`
   append-only for the runtime user.

Compose on one host:

```bash
docker compose -f docker-compose.yml -f docker-compose.prod.yml --profile full up -d --build
```

The `db-grants` service applies the same hardening automatically in Compose.

If the host provides only one database user, set `DB_USER` and `FLYWAY_USER` to the same
value. The separation is a hardening choice, not a functional requirement.
