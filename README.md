# Kakum Lodge API tests

![API tests](https://github.com/Walker-stack-nsp/kakum-api-tests/actions/workflows/api-tests.yml/badge.svg)

An automated black-box test suite for the
[Kakum Lodge booking API](https://github.com/Benney-Walker/spring-web-c-kakum-lodge).
It only talks to the API over HTTP and does not change the API.

It proves the two promises the front desk relies on:

- **A retried booking never books twice.** The same `Idempotency-Key` returns the original booking.
- **Two stays in one cabin never overlap.** An overlapping stay is refused with `409`.

It also checks every v1 and v2 endpoint, for `GET`, `POST`, `PUT` and `DELETE`, on both the happy
path and the error paths. Every response is checked against the OpenAPI contract: its status,
its headers and its body.

The strategy, scope, test cases and the contract gaps found are in [TESTPLAN.md](TESTPLAN.md).

## What you need

| To run | You need |
| --- | --- |
| On your laptop | Java 21, Maven 3.9, and the API running (see the API's README) |
| In Docker | Docker, and the API running |
| In GitHub Actions | Nothing: the pipeline starts its own database and API |

The suite needs no data set up beforehand and no secrets. Every test creates its own cabin and
bookings, so the tests can run in any order and as often as you like.

## Run it

### On your laptop

Start the API, then:

```bash
mvn clean test
```

To point at an API that is not on `http://localhost:8080`:

```bash
mvn clean test -Dapi.base-url=http://other-host:8080
```

### In Docker

Start the API, then:

```bash
docker build -t kakum-api-tests .
docker run --rm -e API_BASE_URL=http://host.docker.internal:8080 kakum-api-tests
```

On Windows and macOS, `host.docker.internal` is how the container reaches your laptop. On Linux,
use `--network host` with `API_BASE_URL=http://localhost:8080`.

### In GitHub Actions

`.github/workflows/api-tests.yml` runs on every push and pull request. You can also start it from
the **Actions** tab. It:

1. Starts PostgreSQL for this run only.
2. Checks out, builds and starts the API, then waits until `/v3/api-docs` answers.
3. Builds the test image and runs the suite in Docker.
4. Generates the Allure report.
5. Uploads two artifacts: **test-results** (raw results and the API's log) and **allure-report**.

**Any failed test fails the build.** The results and the report are still uploaded when tests fail.

## Settings

| Setting | Where | Default | What it is |
| --- | --- | --- | --- |
| `api.base-url` | Maven, as `-Dapi.base-url=...` | `http://localhost:8080` | Where the API is |
| `API_BASE_URL` | Docker, as `-e API_BASE_URL=...` | `http://localhost:8080` | The same, for the container |
| `DB_URL`, `DB_USERNAME`, `DB_PASSWORD` | The workflow only | A throwaway database | How the pipeline's API reaches its own PostgreSQL |

## Reports

After `mvn clean test`, open the Allure report in your browser:

```bash
mvn allure:serve
```

It shows pass or fail for every test, by its readable name. For each test, it shows the request
sent and the response received. Press `Ctrl + C` to stop it.

In GitHub Actions, download the **allure-report** artifact from the run page and open
`index.html`. It is a single file, so no server is needed.

## Postman

`postman/kakum-lodge.postman_collection.json` is for exploring the API by hand. Import it into
Postman, start the API and run the whole collection: 24 requests, top to bottom. The pipeline does
not run it, because Postman's command-line runner, Newman, is no longer maintained.

## Project layout

```
.github/workflows/api-tests.yml          The pipeline
postman/                                 The Postman collection
src/test/java/com/kakum/lodge/apitests/
    ApiTestBase.java                     Shared setup: where the API is, paths, test data, helpers
    ApiAvailabilityTest.java             The API is up and serves its contract
    RetrySafetyTest.java                 Promise 1: a retry never books twice
    BookingConflictTest.java             Promise 2: no overlapping stays
    BookingCreateTest.java               v2 create, and every way it is refused
    BookingLookupTest.java               v2 read by id, and booking history
    AvailabilityTest.java                v2 availability and its price quote
    CabinApiTest.java                    v1 cabins: create, read, update, delete
    BookingApiTest.java                  v1 bookings: create, read, filter, update, delete
src/test/resources/schemas/              JSON Schemas taken from the OpenAPI contract
Dockerfile                               Runs the suite in a container
TESTPLAN.md                              What is tested, why, and the contract gaps found
openapi.json                             The API's contract, as tested
```
