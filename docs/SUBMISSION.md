# Submission pack

This file holds the non-code deliverables: the demo-video script, the LinkedIn post, the
submission email and the final checklist. The eight reasoning answers are in `README.md`
section 12, and the approach note is `docs/APPROACH.md`.

> **Status (December 2026):** the assessment is closed and the public demo has been shut
> down. The Render service and TiDB cluster were deleted, so the `onrender.com` URL no
> longer resolves and the hosted demo accounts are gone. The email and recording notes
> below are kept as a record; the app runs locally with the Docker Compose stack in
> README section 3.

## 0. Links

| Item | Value |
| --- | --- |
| GitHub repository | <https://github.com/Aakanksha-m12/smart-roster> |
| Live demo | Retired - Render service and TiDB cluster deleted |
| Demo admin | `admin@datastraw.in` / `Admin@12345` |
| Demo pod lead | `alpha.lead@datastraw.in` / `PodLead@12345` |
| Demo employee | `employee@datastraw.in` / `Employee@12345` |
| Approach note | `docs/APPROACH.md` |
| Reasoning answers | `README.md` section 12 |

The demo instance ran on Render's free tier, so the first request after 15 minutes idle
took 30-60 seconds to wake. Generate a month before recording so the grid is instant.

Before recording:

1. Open the demo URL two minutes early so the instance had time to wake.
2. Use **April 2026** as the draft month. March 2026 was already published on the demo
   instance, so its publish button would not show the refusal.
3. Sign in as `alpha.lead@datastraw.in` and submit a leave request for **May 2026** before
   recording. The seed has a pending request only for employee 13 (Beta Growth); the pod
   lead's own request is what makes the self-approval refusal visible.
4. Keep the admin signed in in one browser and the pod lead in a second profile so the
   switch at 3:40 is quick.

## 1. Demo video script (4-5 minutes)

Record at 1440x900 or larger, browser zoom 100%. Keep the mouse deliberate. The assessment
asks for 3-5 minutes, so this script is cut to the decisions that show judgement, not every
screen. Record against **April 2026** on the demo instance (when it was running): March was
already published, so April is the draft that lets you show the publish refusal,
acknowledgement and repair. The free instance takes 60-90 seconds to generate, so generate
April before recording; if you need a fresh draft, generate May and use that instead.

| Time | Screen | Say / do |
| --- | --- | --- |
| 0:00 | Login | "This is a multi-brand roster planner. The hard part is not drawing a calendar - it is telling an admin the truth about who is covered." Point at the note under the button: accounts are admin-provisioned, and the demo buttons only fill the form. Sign in as `admin@datastraw.in` / `Admin@12345`. Land on the **Summary**. |
| 0:20 | Summary | "Before the grid: coverage, the structural gap, pending leave and the brands at risk. Structural gaps are capacity; fixable scheduling violations are listed separately." Point at **Brands at risk**. |
| 0:40 | Master Data -> Brand-processes | "Demand is opt-in per brand-process. Wildflower Kids does not buy Abandoned Cart Conversions, so the Demand chip is **Not bought**. The row and its assignments stay for history." Toggle it on, then back off. |
| 1:05 | Roster -> April 2026 | "The planner places weekly offs first, then fills brands, then adds relief, then improves the plan with a seeded search. Same input and seed produces the same roster." Point at the coverage card: "Required, covered and deficit are derived from the plan. If 11 are needed and 9 are on, it says 9 and 2 short - it never rounds up." |
| 1:40 | Structural coverage gaps | Pick a single-resource brand. "The gap is the owner's weekly off. The fix is a trained backup or a bench assignment, not pretending the slot is covered." Contrast with **Fixable scheduling issues**. |
| 2:10 | Roster grid | Open "How to read this roster". Point at role/pod/brand sublabels and process codes in cells. Relief and multi-brand cells carry the brand too (`AUR·CS*`). Mention the weekend cap and the FIXED off. |
| 2:40 | Conflicts | Show a BLOCKER and a soft warning. "Integrity blockers cannot be published past. Coverage gaps are different: they need an explicit acknowledgement and a reason." |
| 3:00 | Publish without acknowledgement | "Refused. The server validates the persisted plan, not the generator's bookkeeping." |
| 3:15 | Publish with reason | Enter a reason and publish. "The reason and the gap count are audited." Then **Repair**: "Manual and locked cells survive; the merged plan is re-scored." |
| 3:40 | Logout -> pod lead | Sign in as `alpha.lead@datastraw.in` / `PodLead@12345`. "A pod lead sees their pod, not the company." |
| 3:55 | Self-approval guard | The pod lead requests leave, then tries to approve it. "Refused. A second administrator must decide - no one signs off their own leave." |
| 4:10 | Export | Download the `.xlsx`. "The export is scoped to the signed-in role." |
| 4:25 | Close | "One Docker image, one MySQL-compatible database, and every rule defined once and reused by the engine, the validator, repair, exports and the UI." |

Optional 20-second insert if time allows: **Accounts** - create a pod-lead account, show the
one-time temporary password, and note that the user must replace it on first login.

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
> Code: https://github.com/Aakanksha-m12/smart-roster
> Live demo: https://smart-roster-elq5.onrender.com
>
> #Java #SpringBoot #React #TypeScript #Scheduling #D2C #BuildInPublic

## 3. Submission email

Send to **ozair.shaikh@datastraw.in** and **aryan.jaiswal@datastraw.in**, CC
**talent@datastraw.in**.

> Subject: Smart Roster Management System Assignment - Aakanksha Mestry
>
> Hi Ozair and Aryan,
>
> Please find my submission for the Smart Roster Management System assignment.
>
> 1. Application URL:
> https://smart-roster-elq5.onrender.com
>
> 2. GitHub Repository:
> https://github.com/Aakanksha-m12/smart-roster
>
> 3. LinkedIn Profile:
> https://www.linkedin.com/in/aakanksha-mestry-9a3515423
>
> 4. Demo Video:
> https://www.loom.com/share/c34e743474fc4808aa9fd9ebdb9b883c
> MP4 backup: https://github.com/Aakanksha-m12/smart-roster/releases/download/demo-video/Smart-Roster-Demo.mp4
>
> Approach note:
> I modelled pods, employees, brands, processes and brand-process assignments as separate
> entities, driven by per-brand operating calendars and eligibility rules. The scheduler
> places weekly offs first, fills each brand-day with qualified people, adds relief, then
> improves the plan with a seeded local search, while a separate validator re-derives every
> hard rule from the persisted roster before publish. Coverage is counted per brand-day and
> every gap is reported with its cause, so the system surfaces a real deficit instead of
> hiding it.
>
> Demo access: the public instance runs on Render's free tier, so the first load can take up
> to a minute if it has been idle. Sign in as `admin@datastraw.in` / `Admin@12345`
> (pod lead: `alpha.lead@datastraw.in` / `PodLead@12345`; employee: `employee@datastraw.in` /
> `Employee@12345`). Accounts are administrator-provisioned - there is no public sign-up - and
> the login page explains this; the demo buttons only pre-fill the form.
>
> The README covers setup, architecture, the scheduling rules, the API surface, tests,
> deployment and the eight reasoning answers in section 12.
>
> Thank you,
> Aakanksha Mestry

## 4. Final submission checklist

- [x] Source code in the working tree, README with setup, architecture and rules.
- [x] `.env.example` with every environment variable.
- [x] One-command local stack: `docker compose --profile full up -d --build`.
- [x] Production override: `docker-compose.prod.yml` (demo off, secure cookie, bootstrap admin).
- [x] Least-privilege database grants, including append-only `audit_log`.
- [x] Admin-only accounts with forced first-login password change; no public sign-up.
- [x] Scoped availability blocks with impact preview.
- [x] Health endpoint: `GET /actuator/health`.
- [x] Demo accounts and the production bootstrap path documented.
- [x] Eight reasoning answers in `README.md` section 12.
- [x] Approach note in `docs/APPROACH.md`.
- [x] Demo-video script above (4-5 minutes).
- [x] LinkedIn draft above.
- [x] GitHub repository created and `main` pushed: <https://github.com/Aakanksha-m12/smart-roster>.
- [x] Deployed to a public HTTPS URL during the assessment; service and database since deleted.
- [x] Live smoke test: login, role scoping, generate, publish, CSV/XLSX export.
- [x] Demo video edited to 3:19 with captions and an end card (no voice track).
- [x] Demo video hosted on Loom and as a repo release asset: <https://www.loom.com/share/c34e743474fc4808aa9fd9ebdb9b883c> · <https://github.com/Aakanksha-m12/smart-roster/releases/tag/demo-video>.
- [x] LinkedIn post published: <https://lnkd.in/p/gi6AzaKe>.
- [ ] Send the submission email with the repo, live URL, video and LinkedIn links.
- [ ] On a managed database, run `docker/hardening/10-app-grants.sql` where grants allow it.
      The public demo runs on TiDB Cloud Starter, which does not expose the separate
      runtime-user grant; see the grants caveat in `README.md` section 10.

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
- Render + TiDB instance (before shutdown): admin login, employee/pod-lead scoping, March
  publish and CSV/XLSX export verified; April 2026 generated in 72.5 s (990 day rows, 67
  uncovered person-days).

## 5. Deployment in one page

The image is self-contained. Any Docker host with MySQL works.

1. Create a MySQL 8 (or TiDB Cloud Starter) database. Run
   `backend/src/main/resources/db/migration` through Flyway on first start (the app does
   this itself).
2. Build and run the image, or point Render/Railway at the repository and let it use the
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
   a roster. Demo users are disabled under `prod` unless `APP_DEMO_USERS_ENABLED=true` is
   set deliberately (the assessment deployment did this).
5. If the database is managed and grants allow it, run
   `docker/hardening/10-app-grants.sql` once as an administrator after the first migration.
   It is idempotent and makes `audit_log` append-only for the runtime user. TiDB Cloud
   Starter does not expose that separate runtime user, so the assessment deployment kept
   the cluster user and relied on the application never mutating `audit_log`.

Compose on one host:

```bash
docker compose -f docker-compose.yml -f docker-compose.prod.yml --profile full up -d --build
```

The `db-grants` service applies the same hardening automatically in Compose.

If the host provides only one database user, set `DB_USER` and `FLYWAY_USER` to the same
value. The separation is a hardening choice, not a functional requirement.
