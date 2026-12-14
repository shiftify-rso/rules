# `rules` — Service Spec

## Purpose
- **Tier:** scheduling-generic (general SPEC §10)
- **Responsibility:** own each organization's scheduling rules (general SPEC §3), validate proposed schedules against them, and later cache public holidays.
- **Limit:** validation is a first check set, not a legal compliance certificate (see README → Default rules).

## Resolved open decisions
| ID | Choice | Why |
|---|---|---|
| O-db (rules) | PostgreSQL database `rules` on `services-db`, with `org_id` and forced RLS | General SPEC database baseline |
| O-api (rules) | REST CRUD under `/v1/rules`: admins write, admins and managers read; RFC 9457 errors with `code` and `field` | The UI manages policy; managers see what applies |
| O-effective | A department rule overrides the global rule of its type, which overrides the built-in default (config `rules.defaults`). A disabled rule turns its type off at its scope | Every organization starts with a sensible baseline, with no seeding job |
| O-defaults | `max_hours_per_week` 40 h, `min_rest_between_shifts` 12 h, `max_consecutive_days` 6 (all hard), `respect_unavailability` (hard), `respect_preferences` (soft, weight 1) | Slovenian baseline for ordinary employees (ZDR-1); 6 days in a row stands in for 24 h weekly rest |
| O-proto (validate) | gRPC `shiftify.rules.v1.RulesValidator/Validate` on port 9090. The request carries one schedule's shifts and assignments plus the organization's IANA time zone; the organization comes only from the caller's JWT in metadata | Snapshot validation as in general SPEC §3; no org id in messages to trust |
| O-validated | Evaluated now: `max_hours_per_day`, `max_hours_per_week`, `min_rest_between_shifts` (overlap counts), `max_consecutive_days`, `respect_unavailability`, `respect_preferences`. Stored only: seniority, skills, contract hours, fair distribution | Those need staff data or are solver objectives |
| O-strictest | Per-employee totals (day, week, consecutive days) use the strictest rule among the shifts involved | One employee can work in departments with different overrides |
| O-availability | One call to availability's batch read (`GET /v1/availability/employees?ids=`, ≤100 ids a call) with the caller's token, only when an availability rule applies; Resilience4j retry, circuit breaker, bulkhead | One round trip per validation instead of one per employee |
| O-age | No age or student data or rules | First version treats everyone as an ordinary employee |
| O-holidays | Calendarific; cache per country and year | General SPEC default; later work |

## Owned data
- `rules`: `id`, `org_id`, `type`, `scope` (`global` or `department`), optional `department_id`, `hard`, `weight`, JSON `params`, `enabled`, timestamps. One rule per type per scope.
- `public_holidays`: future cache.
- Each transaction sets `app.org_id` from the JWT; tables use `ENABLE` and `FORCE ROW LEVEL SECURITY`.

## API
- REST: [`contracts/openapi.yaml`](contracts/openapi.yaml). `GET /v1/rules/defaults` lists the built-in defaults.
- gRPC: [`contracts/rules.proto`](contracts/rules.proto); callers copy it. `Validate` is read-only and returns every violation; a violation's `rule_id` is the rule's id or `default:<type>`. The caller decides what blocks publishing (any hard violation).
- Days and weeks (Monday–Sunday) are local to `time_zone`; a shift counts on the day it starts.

## Events
| Direction | Event | Schema (Apicurio ID) | Notes |
|---|---|---|---|
| produces | `rule.changed` | `rules.rule.changed.v1` (future) | Outbox and draft revalidation are follow-up |

## Dependencies
| Needs | From | Mechanism | Protocol |
|---|---|---|---|
| Rule storage | `services-db`, database `rules` | Transaction | JDBC |
| Weekly availability | `availability` | Batch read with the caller's JWT | REST |
| Validation callers | `schedule`, later `swap` and `autoscheduler` | Synchronous validation | gRPC |

## Failure behaviour
- Database down: CRUD answers 503; readiness is false.
- Availability unreadable (down, timeout, open circuit, token rejected): `Validate` answers `UNAVAILABLE`, never a clean result.
- Availability timeouts: 2 s connect, 2 s read, one retry, so a call stays under schedule's 5 s deadline.

## Config & secrets
- `RULES_DB_URL`, `RULES_DB_USER`, `RULES_DB_PASSWORD`; `RULES_JWT_ISSUER_URI`, `RULES_JWT_JWK_SET_URI`.
- `RULES_AVAILABILITY_BASE_URL` (default `http://availability`).
- `rules.defaults` in `application.yaml`; checked at startup like an admin's rules.
- Future: `RULES_HOLIDAYS_API_KEY` (Sealed Secret; never commit values).

## Known limits
- `Validate` needs the admin or manager role, so employee-initiated swaps can't call it with their own token yet.
- Only the supplied snapshot is checked: shifts in neighbouring schedules and work outside Shiftify are not seen.
