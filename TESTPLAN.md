# Kakum Lodge API: Test Plan

Written before any test code. It says what the suite must prove, how, and with which tools.

## 1. What the suite must prove

The front desk depends on two guarantees above all:

| ID | Guarantee | Proved by |
| --- | --- | --- |
| **G1** | A repeated create request never creates a second booking | `RetrySafetyTest.aRepeatedCreateReturnsTheOriginalBookingAndCreatesNoDuplicate` |
| **G2** | A booking that overlaps an existing one is refused, and nothing is created | `BookingConflictTest.anOverlappingStayIsRefusedWith409AndNothingIsCreated` |
| G3 | Every endpoint keeps the status codes, headers and body shapes its contract promises | the endpoint test classes in section 5 |
| G4 | The front desk's v1 endpoints keep behaving exactly as they do today | `CabinApiTest`, `BookingApiTest` |

If G1 or G2 breaks, at least one named test above goes red and the pipeline stops the release.

## 2. System under test

- The Kakum Lodge API (repo `spring-web-c-kakum-lodge`), run unchanged on PostgreSQL. **Its code is never modified to make a test pass.**
- The contract is `openapi.json`, a snapshot of `/v3/api-docs` taken on 2026-12-23 and committed with this plan.
- The suite reaches the API at a base URL set by the system property `api.base-url`
  (default `http://localhost:8080`), so the same tests run on a laptop, in Docker and in CI.

## 3. Scope

### In scope

| Area | Method and path | Notes |
| --- | --- | --- |
| Cabins (v1) | `GET /api/cabins`, `GET /api/cabins/{id}`, `POST /api/cabins`, `PUT /api/cabins/{id}`, `DELETE /api/cabins/{id}` | Also used by the tests to create their own cabin (section 6) |
| Bookings (v1) | `GET /api/bookings` (with and without `?cabinId=`), `GET /api/bookings/{id}`, `POST /api/bookings`, `PUT /api/bookings/{id}`, `DELETE /api/bookings/{id}` | The only booking endpoints with `PUT` and `DELETE` |
| Bookings (v2) | `POST /api/v2/bookings`, `GET /api/v2/bookings/{id}`, `GET /api/v2/bookings/{id}/history` | The retry-safe, overlap-refusing feature |
| Availability (v2) | `GET /api/v2/cabins/{cabinId}/availability` | Must agree with the overlap rule |

### Out of scope, and why

| Item | Reason |
| --- | --- |
| Many simultaneous requests (load or race testing) | Over HTTP the result depends on timing, so it would be flaky. The API's own repo already proves this with 8 threads (`CabinBookingConcurrencyTest`). G1 and G2 are proved here with sequential requests |
| v1 refusing overlaps | v1 does not refuse overlaps, by design (see the API's `DESIGN-RATIONALE.md`). The suite instead proves that **v2 refuses to overlap a v1 booking** |
| Waiting 24 hours to see a key expire | Not practical in a pipeline. See contract gap C4 |
| The v1 error body for a path id that is not a number | It is Spring Boot's default body, not `ApiError`, and no contract defines it. See contract gap C6 |
| Authentication, performance, XML | The API has no authentication, no performance target, and answers only in JSON |

## 4. Tools

| Tool | Used for | Why this one |
| --- | --- | --- |
| Java 21, Maven | Build and run the suite | The team's existing stack. Every dependency version is pinned in `pom.xml` |
| JUnit 5 | Test runner, `@ParameterizedTest`, `@DisplayName` | Standard for Java, and reads well in the report |
| REST Assured 6 | Sending requests and asserting status, headers and body | Tests read as given / when / then, live in git beside the build, and are maintainable by a Java team |
| REST Assured JSON Schema Validator | Checking bodies against the OpenAPI schemas | Checks the contract's shape without matching the whole payload |
| Postman | Exploring and sanity-checking by hand (`postman/kakum-lodge.postman_collection.json`) | Fast to explore with. **Not** used in the pipeline: Postman's Newman runner is no longer maintained |
| Docker | Running the suite in a container | Same result on every machine |
| GitHub Actions | Running everything on every push | The pipeline fails when any test fails and keeps the results |
| Allure | A readable report on every run | The manager reads pass/fail and failure detail without a console log |

## 5. Test cases

Every test is written as **given / when / then** and checks, where they apply: the **status**,
the **headers** that matter (`Location` on create, `Content-Type: application/json`), and the
**body**: its shape against the schema, plus the values that matter.

### 5.1 Retry safety (G1): `RetrySafetyTest`

| Test | Expectation |
| --- | --- |
| **`aRepeatedCreateReturnsTheOriginalBookingAndCreatesNoDuplicate`** | Same key, same body, twice: first `201`, second `200`; same `id`, same `Location`, same body values; the cabin then has exactly **1** booking |
| `reusingAKeyWithDifferentDetailsIsRefusedWith422` | Same key, changed dates: `422`, `ApiError` names the key; still 1 booking |
| `aFailedAttemptCanBeRetriedWithTheSameKey` | Same key: first an unknown cabin (`404`), then a valid body (`201`) |
| `aRetryThatLostItsKeyStillCannotDoubleBook` | Same body, new key: `409`; still 1 booking |

### 5.2 Conflicts (G2): `BookingConflictTest`

Existing stay on a fresh cabin: 10 to 15 of a month.

| Test | New stay | Expectation |
| --- | --- | --- |
| **`anOverlappingStayIsRefusedWith409AndNothingIsCreated`** | 12 to 14 (inside) | `409`, `ApiError`, message names the clashing dates; still 1 booking |
| `everyKindOfOverlapIsRefused` (parameterised) | 8 to 11 (start), 14 to 17 (end), 10 to 15 (same), 5 to 20 (around) | `409` each time |
| `staysThatOnlyTouchAreAllowed` (parameterised) | 15 to 18 (arrive on departure day), 5 to 10 (leave on arrival day) | `201` each time |
| `aV2BookingCannotOverlapAV1Booking` | v1 booking first, then the same dates through v2 | `409` |
| `availabilityAgreesWithTheConflictRule` | Availability for 12 to 14 | `available: false`, `bookedRanges` holds 10 to 15, no guest details |

### 5.3 v2 bookings: `BookingCreateTest`, `BookingLookupTest`

| Test | Expectation |
| --- | --- |
| `createsABookingWithLocationAndPrice` | `201`, `Location` ends in `/api/v2/bookings/{id}`, body matches the schema, `nights` and `totalPrice` = nights × rate, `currency` = `GHS` |
| `rejectsInvalidFieldsWithFieldLevelDetail` | `400`, `fields` names each bad field (`guests`, `guestName`, `phone`, dates) |
| `rejectsACheckOutThatIsNotAfterCheckIn` | `400`, `fields.checkOut` |
| `rejectsControlCharactersInTheGuestName` | `400`, `fields.guestName` |
| `rejectsAMissingIdempotencyKey`, `rejectsABlankIdempotencyKey`, `rejectsAnOverLongIdempotencyKey` | `400`, `fields["Idempotency-Key"]` is `is required`, `must not be blank`, `must be at most 64 characters` |
| `rejectsUnreadableJson` | `400`, `fields.checkIn` = `has the wrong format` |
| `refusesAnUnknownCabinWith404` | `404`, `ApiError` |
| `fetchesABookingWithItsPrice` | `GET` returns `200` with the same values as the create |
| `anUnknownBookingIdIs404`, `aNonNumericBookingIdIs400` | `404` for an unknown id; `400` with `fields.id` for `abc` |
| `historyKeepsEveryChangeEvenAfterCancel` | v2 create, v1 update, v1 delete: history has `CREATED`, `UPDATED`, `CANCELLED` in order; v2 `GET` is then `404`, history still `200` |
| `historyOfABookingThatNeverExistedIs404` | `404` |

### 5.4 Availability: `AvailabilityTest`

| Test | Expectation |
| --- | --- |
| `aFreeCabinIsAvailableWithAQuote` | `200`, `available: true`, `quotedPrice` = nights × rate, empty `bookedRanges`; the cabin still has 0 bookings, so checking creates nothing |
| `theQuoteIsWhatTheGuestPays` | Booking the quoted stay gives a `totalPrice` equal to `quotedPrice` |
| `aMissingCheckOutIs400`, `aBadlyFormattedDateIs400`, `aCheckOutNotAfterCheckInIs400` | `400` with the field named: `is required`, `has the wrong format`, `must be after checkIn` |
| `anUnknownCabinIs404` | `404` |

### 5.5 v1 cabins and bookings (G4): `CabinApiTest`, `BookingApiTest`

Each endpoint in 3.1: the happy path (`200`, `201` + `Location`, `204` with an empty body, then
`404` on a follow-up `GET`), an unknown id (`404`), and invalid input on `POST` and `PUT` (`400`
with `fields`). Every write is read back with a `GET`, and a refused update leaves the record
unchanged. v1 bookings also: the `?cabinId=` filter returns only that cabin's bookings.

v1 reports a check-out that is not after check-in with a `message` and empty `fields`, while v2
names `fields.checkOut`. Each version is asserted as it really behaves.

### 5.6 Test data

So anyone can run the cases by hand (for example in Postman) and get the same results:

| Item | Value |
| --- | --- |
| Test cabin (created fresh by each test) | `{"name": "Test cabin <random>", "sleeps": 6, "nightlyRate": 1000.00}` |
| Standard existing stay on that cabin | check-in `2030-01-10`, check-out `2030-01-15` (5 nights, so `totalPrice` 5000.00) |
| Guest | `"guestName": "Ama Mensah"`, `"phone": "0244123456"`, `"guests": 2` |
| Idempotency key | a new random UUID per create, unless the case reuses one on purpose |
| Unknown cabin or booking id | `999999999` |
| Invalid booking body | `"guests": 0`, `"guestName": ""`, `"phone": "abc"`, no dates |

## 6. Keeping tests independent

The API runs on a real database whose data **survives between runs**. So:

1. **Every test creates its own cabin** through `POST /api/cabins`, so no other booking ever
   shares its dates. Tests never depend on the sample data or on each other.
2. **Ids are never hard-coded.** They are read from the `Location` header or the body.
3. **Every create uses a fresh `Idempotency-Key`** (a random UUID), except where a test reuses one on purpose.
4. **No test depends on run order.** Each one can run alone or in any order, as often as needed.
5. **Bodies are checked by schema and by key fields**, never as a whole string, so new fields
   (seasonal pricing) do not break unrelated tests. The schemas allow extra fields.

## 7. Contract gaps found

Found by reading `openapi.json` against the API's real behaviour. **The API is not changed.**
Each gap is reported, and the suite asserts the behaviour the front desk actually relies on.

| ID | The spec says | The API really does | How the suite handles it |
| --- | --- | --- | --- |
| C1 | v1 `POST /api/cabins` and `POST /api/bookings` return `200` | `201` with a `Location` header (README, original tests) | Tests assert `201` + `Location`, as the front desk relies on |
| C2 | v1 `DELETE` returns `200` | `204` with no body | Tests assert `204` |
| C3 | v1 endpoints list no error responses | `400` and `404` with `ApiError` | Tests assert the real errors |
| C4 | The `Idempotency-Key` is "remembered for 24 hours" | Keys never expire | Reported; not testable in a pipeline (section 3) |
| C5 | Every response's media type is `*/*` | `application/json` | Tests assert `application/json` |
| C6 | Nothing (see C3) | A v1 path id that is not a number (`GET /api/cabins/abc`) gets `400` with Spring Boot's default body: `timestamp`, `status`, `error`, `path`. It has no `message` and no `fields`, unlike every other error | Reported; not asserted (section 3). Every other v1 `400` is asserted with the `ApiError` schema |

C1 to C3 and C5 come from v1 having no OpenAPI annotations, so the spec shows springdoc's
defaults. C4 is wrong wording. Those five are documentation defects. C6 is a code gap: the
handler that turns a wrongly typed id into `ApiError` covers only v2 controllers, so for v1 Spring
Boot answers instead. All six are for the API's owners to fix.

## 8. How the suite runs

**Before running:** the API must be running and answering at `/v3/api-docs` (see the API repo's
README for setup). The suite needs nothing else: it creates all its own data.

| Where | How |
| --- | --- |
| Laptop | Start the API, then `mvn test` (or `mvn test -Dapi.base-url=...`) |
| Docker | `docker build -t kakum-api-tests .` then `docker run` with `API_BASE_URL` |
| GitHub Actions, on every push | Start PostgreSQL, check out and start the API, wait until `/v3/api-docs` answers, run the suite in Docker, generate the Allure report, upload the results and the report as artifacts. **Any failed test fails the build** |

## 9. Reporting

Allure turns every run into a report: one line per test with its readable name, and for
each failure the request sent and the response received. It is generated on every run and
kept with the pipeline results.