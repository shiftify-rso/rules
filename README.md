# rules

Configurable scheduling rules and the shared schedule validator.

Part of [Shiftify](https://github.com/shiftify-rso/shiftify). See the [general spec](https://github.com/shiftify-rso/shiftify/blob/main/docs/SPEC.md).

| | |
|---|---|
| Tier | scheduling-generic |
| Owns | Rule, PublicHoliday |
| Spec | [SPEC.md](SPEC.md) |

## Status

Tenant-scoped REST rule storage and gRPC `Validate` are implemented. The current validator checks a limited ordinary-employee baseline plus saved weekly availability:

- Hard: over 40 scheduled hours in a Monday–Sunday week, less than 12 hours between consecutive shifts, less than 24 continuous hours of weekly rest in a rolling seven-day window, or overlap with `unavailable` time.
- Soft: overlap with `prefer_not` time. `prefer` time is not a violation.

Organization rule CRUD still works, but custom rules and the senior warning are not evaluated yet. No age or student rules are applied. Weekly-rest windows currently use UTC boundaries and the supplied schedule snapshot only. This is not a complete legal compliance check: overtime, statutory breaks, 14-day averaging, sector-specific agreements and work outside Shiftify are not yet modeled, so schedule publishing remains disabled. See [SPEC.md](SPEC.md) for assumptions and official sources.

A failed availability lookup returns gRPC `UNAVAILABLE`; it never becomes a clean validation. The manager/admin JWT is forwarded to the existing protected availability endpoint.

## Run

Needs Java 25 and a PostgreSQL `rules` database.

```sh
./gradlew bootRun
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
