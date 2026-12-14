# rules

Configurable scheduling rules and the shared schedule validator.

Part of [Shiftify](https://github.com/shiftify-rso/shiftify). See the [general spec](https://github.com/shiftify-rso/shiftify/blob/main/docs/SPEC.md).

| | |
|---|---|
| Tier | scheduling-generic |
| Owns | Rule, PublicHoliday |
| Spec | [SPEC.md](SPEC.md) |

## Status

- Rule CRUD (`/v1/rules`) for all rule types of general SPEC §3, tenant-isolated with row-level security.
- gRPC `Validate` evaluates each organization's effective rules: department rule → global rule → built-in default. Evaluated types: hours per day and week, rest between shifts (overlaps included), consecutive days, unavailability (hard) and preferences (soft). Seniority, skills, contract hours and fair distribution are stored but not evaluated yet.
- Availability is read in one batch call with the caller's token. If it can't be read, `Validate` answers `UNAVAILABLE`, never a clean result.

## Default rules

Every organization starts with these (config `rules.defaults`); its own global rule of a type replaces the default, and a disabled one turns it off.

| Rule | Default | Basis |
|---|---|---|
| `max_hours_per_week` | 40 h, hard | ZDR-1 Art. 143, regular full time |
| `min_rest_between_shifts` | 12 h, hard | ZDR-1 Art. 155 (11 h only with uneven working time, not modelled) |
| `max_consecutive_days` | 6, hard | Approximates Art. 156: 24 h of weekly rest in every 7 days |
| `respect_unavailability` | hard | |
| `respect_preferences` | soft, weight 1 | |

This is a first check set, not a legal compliance certificate: overtime (Art. 144), breaks (Art. 154), 14-day averaging, collective agreements and work outside Shiftify aren't modelled. Sources: [ZDR-1 on PISRS](https://pisrs.si/pregledNpb?idPredpisa=ZAKO5944&idPredpisaChng=ZAKO8096), [SPOT](https://spot.gov.si/sl/poslovanje/zaposlovanje-in-delovno-razmerje/delovno-razmerje/delovni-pogoji-pri-delovnem-razmerju).

## Run

Needs Java 25 and a PostgreSQL `rules` database.

```sh
./gradlew bootRun
./gradlew test    # unit tests + Testcontainers (needs Docker)
```

For kind, from `../infra`: `make up PROFILE=all SERVICES=rules`.

REST rule management is at `http://localhost/api/rules/v1/rules`. Internal gRPC validation listens on port 9090.

## Configuration

| Parameter | Purpose | Default |
|---|---|---|
| `RULES_DB_URL` | Rules PostgreSQL URL | `jdbc:postgresql://localhost:5432/rules` |
| `RULES_DB_USER` | Rules database owner | `rules` |
| `RULES_DB_PASSWORD` | Database password | empty |
| `RULES_JWT_ISSUER_URI` | Expected Keycloak issuer | `http://localhost/auth/realms/shiftify-dev` |
| `RULES_JWT_JWK_SET_URI` | Keycloak signing keys | local dev realm JWKS URL |
| `RULES_AVAILABILITY_BASE_URL` | Availability service REST base URL | `http://availability` |
| `RULES_HOLIDAYS_API_KEY` | Future holidays provider key | unset |

## License

[Apache-2.0](LICENSE)
