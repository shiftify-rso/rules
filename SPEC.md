# `rules` — Service Spec

## Purpose
- **Tier:** scheduling-generic (general SPEC §10)
- **Responsibility:** Own configurable scheduling rules, validate proposed assignments, and later cache public holidays.
- **Initial validation:** a fixed Slovenian adult employee baseline plus the employee's saved recurring weekly availability. Organization rule CRUD is retained, but custom rules are not evaluated yet. No age or student data/rules.
- **Limit:** validation is a first check set, not a legal compliance certificate. It assumes a regular 40-hour week without overtime, uses 12-hour daily rest because work-pattern exceptions are not modeled, and evaluates weekly rest in rolling seven-day UTC windows using the supplied schedule snapshot. Intra-shift breaks, overtime exceptions, collective-agreement differences, and work outside Shiftify are not checked yet. Schedule publishing remains disabled.

## Resolved open decisions
| ID | Choice | Why |
|---|---|---|
| O-db (rules) | PostgreSQL database `rules` on `services-db`, with `org_id` and forced RLS | Matches the general SPEC database baseline |
| O-api (rules) | Admin-only REST CRUD under `/v1/rules`; department scope overrides global rules of the same type; RFC 9457 errors | Lets the UI manage policy independently from internal validation |
| O-proto (validate) | gRPC `shiftify.rules.v1.RulesValidator/Validate` on port 9090; request carries the complete proposed schedule snapshot and manager/admin JWT is forwarded in gRPC metadata | Follows the general validation input and allows rules to read availability through its protected API |
| O-law (initial validator) | Hard: >40 scheduled hours per Monday–Sunday week, <12 hours between consecutive shifts, <24 continuous weekly rest hours, overlap with `unavailable`. Soft: overlap with `prefer_not`. `prefer` is not a violation. | Ordinary-employee baseline; no overtime approval, uneven-shift or under-18 rules are modeled |
| O-senior (initial behavior) | Store `min_seniority_count` as configurable hard or soft rule data; the one-senior warning is off unless configured and is not evaluated yet | Preserve the later extension without changing current checks |
| O-age (initial behavior) | No age/student data or enforcement | First version treats everyone as ordinary employees |
| O-holidays (provider/cache) | Calendarific; cache per country and year | Follows the general SPEC default; later work |

## Owned data
- `rules`: `id`, `org_id`, `type`, `scope` (`global` or `department`), optional `department_id`, `hard`, `weight`, JSON `params`, `enabled`, timestamps.
- `public_holidays`: future cache owned by this service.
- Legal checks are fixed validator code, separate from organization-managed rule rows. Editing a rule cannot disable or weaken these checks. Configurable CRUD is implemented in this service but custom rule rows are not evaluated by this validation slice.
- Each database transaction sets `app.org_id` from the authenticated JWT. Tenant tables use `ENABLE` and `FORCE ROW LEVEL SECURITY`.

## API
- REST contract: [`contracts/openapi.yaml`](contracts/openapi.yaml).
- `POST /v1/rules`, `GET /v1/rules`, `GET /v1/rules/{id}`, `PUT /v1/rules/{id}`, `DELETE /v1/rules/{id}` manage rule data.
- gRPC contract: [`contracts/rules.proto`](contracts/rules.proto). `Validate` accepts shifts and assignments for one proposed schedule, checks org id against JWT, then returns hard legal/availability violations and soft preference warnings. It does not mutate schedule state.
- `can_publish` means no hard conflicts were found in this limited check set. Schedule keeps publishing disabled until full legal checks and override flow exist.
- A failure to load availability is gRPC `UNAVAILABLE`, never an empty/clean result.

## Events
| Direction | Event | Schema (Apicurio ID) | Notes |
|---|---|---|---|
| produces | `rule.changed` | `rules.rule.changed.v1` (future) | Outbox and draft revalidation are follow-up |

## Dependencies
| Needs | From | Mechanism | Protocol |
|---|---|---|---|
| Rule storage | `services-db`, database `rules` | Transaction | JDBC |
| Weekly employee availability | `availability` | Read for every assigned employee; forward caller JWT | REST |
| Validation callers | `schedule`, later `swap` and `autoscheduler` | Synchronous validation | gRPC |

## Failure behaviour
- Database unavailable: CRUD fails with 503; readiness is false.
- Availability unavailable or caller token rejected: validation returns `UNAVAILABLE`; callers must show validation unavailable and not treat it as clean.
- Availability read uses a 2-second connect timeout and 3-second response timeout.
- `unavailable` is hard. `prefer_not` returns a soft warning. `prefer` is not a violation.

## Config & secrets
- `RULES_DB_URL`, `RULES_DB_USER`, `RULES_DB_PASSWORD`.
- `RULES_JWT_ISSUER_URI`, `RULES_JWT_JWK_SET_URI`.
- `RULES_AVAILABILITY_BASE_URL` (default `http://availability`).
- Future provider secret: `RULES_HOLIDAYS_API_KEY`; never commit values.

## Acceptance checks
- Manager/admin JWT required for gRPC; request `organization_id` must match token `org_id`.
- Check the 40-hour weekly baseline, 12-hour consecutive-shift rest, 24-hour rolling weekly rest, hard `unavailable` overlap, soft `prefer_not` overlap, and fail-closed behavior when availability is down.
- Tenant rule CRUD stays isolated. Custom rule rows and the optional senior warning are not part of this validator slice.

## Legal basis and incomplete coverage
ZDR-1 Article 143 gives the regular full-time baseline of 40 hours per week absent another lawful full-time definition. Article 155 gives 12 hours of daily rest, or 11 hours when working time is unevenly or temporarily redistributed; the employee model lacks that distinction, so 12 hours is used. Article 156 requires 24 uninterrupted hours of weekly rest in each seven-day period, with an averaging exception over 14 days. The initial checker uses rolling seven-day UTC windows because the organization IANA time zone is not modeled and evaluates only the supplied snapshot, so neighboring schedule periods and work outside Shiftify can affect correctness. Overtime (Article 144), intra-shift breaks (Article 154), and special collective-agreement regimes remain outside this check set. Sources: [ZDR-1 on PISRS](https://pisrs.si/pregledNpb?idPredpisa=ZAKO5944&idPredpisaChng=ZAKO8096), [SPOT work conditions](https://spot.gov.si/sl/poslovanje/zaposlovanje-in-delovno-razmerje/delovno-razmerje/delovni-pogoji-pri-delovnem-razmerju).
