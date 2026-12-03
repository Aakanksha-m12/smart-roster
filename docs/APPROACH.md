# Approach note - Smart Roster Management System

## 1. The problem I actually solved

The brief is a rostering problem, but the failure mode in the existing app was not "the
scheduler is slow". It was **the roster lied**. Coverage was rebuilt by patching a stored
counter, so a row could say "required 11, covered 9" while eleven people were on the brand.
A brand that did not buy a process still appeared as demand, and a deficit had no stated
cause. An admin could not tell who a person was, which pod they belonged to, or which brand
they served.

So the work split into three parts:

1. **Make the rules explicit** - demand, coverage, rest, weekly offs, weekends and
   publishability all get one definition, used by the engine, the validator and the UI.
2. **Make the arithmetic honest** - derive coverage from the plan that was actually built,
   never from a number that was patched in place.
3. **Make it explainable** - every gap says which brand-process, which day and why; every
   employee row says code, role, pod and brand ownership.

## 2. What I changed

### Demand is opt-in per brand-process

`brand_process.active` is a reversible flag. Inactive brand-processes are removed from the
engine snapshot, their assignments are ignored and their coverage rows are not reported.
Nothing is deleted, so history, assignments and past rosters stay intact. The Master Data
screen exposes the flag as a **Demand** toggle, and the seeded data includes a real example
(Wildflower Kids does not buy Abandoned Cart Conversions).

### Coverage is brand-day based and rebuilt, not patched

A person works a *brand*, not a process. Working brand B covers every open process of B
that the person is assigned to. Counting them once per process inflated coverage and made
the team look bigger than it was. `roster_coverage` is now deleted and re-inserted from the
current roster cells and the current demand on every change. If eleven are needed and nine
are on, the report says nine covered and two short. The headline caps each brand-process at
its requirement, so overstaffing one process cannot offset a gap in another and
**covered + deficit = required**.

### Leave cannot approve itself

Approving leave is a manager action, but a manager who also has an employee record is an
employee for their own request. After the normal scope check, `LeaveService.decide()`
rejects any decision where the caller's `employeeId` matches the requester. A second
administrator (or another manager in scope) must decide it; the integration test proves
both halves of that rule.

### Weekly offs and weekends are real constraints

Offs are placed before any brand assignment. The placer is a dynamic program over the
month, most-constrained-first. Each candidate off is charged for the coverage it destroys
per brand-process, for pushing the company or pod over the daily cap, and for removing a
working day. A sole owner is protected more than a person with a backup.

- **Rest:** never more than six consecutive working days, including a run carried in from
  the previous month.
- **FIXED:** every occurrence of the weekday is an off. A five-Sunday month needs five
  offs, and extra offs elsewhere are allowed. A missing fixed day is a publish blocker.
- **Weekend:** company and pod caps are separate and lower on Saturday/Sunday (20% by
  default versus 30%/35% on weekdays), because weekends are peak volume.
- **SHADOW:** a shadowing skill does not count as cover and does not make a sole owner
  look like two people.

### Publishability is split into integrity and business risk

Rest, leave, closed days, missing cells, unauthorised brand-processes and missing FIXED
offs are **integrity blockers**: they cannot be published past. Coverage gaps are different:
they can be published only with `acknowledgeGaps=true` and a written reason, and the count
and reason are audited. That is the difference between "we chose to accept this" and "the
tool hid it".

### Accounts are provisioned, not self-service

There is no public sign-up. An administrator creates an account with a role and a
pod/employee scope, hands over a one-time temporary password, and the user must replace it
on first login. Resetting a password revokes that user's other sessions. This matches the
data: a roster contains personal data, so access is granted by an accountable person, not
by anyone who finds the URL.

### Availability is a first-class planning input

Training, meetings and personal time are recorded as whole-day availability blocks over a
date range. The engine treats a block exactly like approved leave for placement and
validation, and the UI shows an impact preview before the block is saved: rostered working
days, affected brand-processes and days already at or below required coverage. Employees
see their own blocks, pod leads their pod, administrators everything.

### Security is enforced server-side

Role checks on controllers are backed by a scope guard in the services, so roster views,
coverage, conflicts, diffs, repairs, exports, accounts and availability all filter by the
signed-in user's actual scope. Sessions use HttpOnly/SameSite cookies with CSRF tokens and
session-id rotation on login; passwords are BCrypt(12) with a 12-character policy; failed
logins are throttled per account and IP. The Compose stack grants the runtime user
`INSERT` and `SELECT` only on `audit_log`, so application code cannot rewrite history.

### Repair keeps the plan, not just the month

Repair creates a new draft from a published version, keeps manual and locked cells, drops
non-working statuses that are stale, detects changed working process/assignment/calendar,
and re-scores the **merged** plan rather than scoring a fresh plan and copying cells over.

### UX

The roster page has a "How to read this roster" panel, employee sublabels
(code / role / pod / brands), a search box, a coverage percentage, and a "Where the gap is"
table with the cause of each gap. The gap table states the structural reason: a
single-resource brand cannot be covered on its owner's weekly off.

## 3. Architecture

The scheduler is a pure Java package (`in.datastraw.roster.engine`) with no Spring, JPA or
database types. A service assembles an immutable `EngineInput` snapshot; the engine returns
a `RosterPlan`; persistence writes cells and coverage.

```
DemandGrid -> FeasibilityChecker -> OffPlacer -> DayAssigner
           -> ReliefAssigner -> LocalSearch -> RosterScorer
```

Keeping the engine pure is what makes the rules testable without a container and keeps the
same definitions available to the validator, repair, exports and suggestions.

## 4. Bugs found while verifying

- **FIXED employees could get zero offs.** The target was the plain rest minimum (four),
  but a month with five Sundays needs five offs, so the strict fixed-day filter had no
  feasible path.
- **A legal extra rest day blocked publish.** The validator counted every off that was not
  on the fixed weekday as a miss, even when the fixed day was correct.
- **Holiday detection was inverted.** A brand that works through public holidays looked
  like a holiday on every ordinary day. Publishing March created 101 comp-off credits,
  almost all on normal working days. The fix checks whether the holiday actually closes
  every normally-open assigned process, and credits holiday comp-off only for the brand
  that was actually worked. A regression test covers the ordinary-day case.
- **Comp-off was credited across an unobservable month boundary.** A month that starts
  mid-week has a partial first ISO week. Without the previous month's roster the system
  cannot prove the employee had not already taken their weekly off, so it invented a
  credit for every Sunday worked. The fix skips that unverifiable partial week, and when a
  previous roster exists it counts its weekly offs and closed days as boundary rest. A
  focused unit test covers all four combinations.

## 5. Trade-offs and limitations

- **Structural gaps are reported, not hidden.** 16 of the 20 demo brands are served by one
  assigned person. When that person rests, the brand-process is genuinely short. The fix is
  operational (cross-train, add a person, change the minimum), not a looser schedule.
- **Employment type and allocation are planning labels**, not pro-rated capacity.
- **`ROLLING_7` is enforced through the six-day rule plus weekly entitlement**; there is no
  separate "more than one off in any rolling window" check.
- **Locked cells survive repair but are not yet a hard local-search constraint.**
- **Eligibility is API-first**; master-data screens cover the operational entities.
- **No email/Slack notifications.** Decisions and publish acknowledgements are audited.
- **No public sign-up or self-service password reset.** Accounts are administrator
  provisioned, which is appropriate for an internal roster but needs SSO/email reset at
  scale.
- **No self-service data export/deletion for employees.** Leave/availability free text may
  contain personal data; retention and DSAR handling are deployment responsibilities under
  India's DPDP Act 2023.
- **Availability blocks are whole-day**, not partial-day.
- **Audit immutability at the database level uses grants.** Compose applies them; a managed
  database needs the one-time hardening script.

## 6. Result

A deterministic, seeded plan that an admin can inspect: required, covered and deficit per
brand-process and day; a named reason for every gap; hard-rule publish blocking; and a
single Docker image plus MySQL for deployment. The same rules are used by generation,
validation, repair, exports and the UI, so the number on the dashboard is the number in the
plan.
