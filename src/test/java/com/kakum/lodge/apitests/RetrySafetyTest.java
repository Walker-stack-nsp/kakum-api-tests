package com.kakum.lodge.apitests;

import io.restassured.response.Response;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.anEmptyMap;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.endsWith;
import static org.hamcrest.Matchers.equalTo;
import static org.hamcrest.Matchers.matchesPattern;
import static org.junit.jupiter.api.Assertions.assertEquals;

/** G1 in TESTPLAN.md: a repeated create request never creates a second booking. */
@DisplayName("Retry safety: a repeated booking request never creates a duplicate")
class RetrySafetyTest extends ApiTestBase {

    private static final String V2_BOOKING_LOCATION = ".*/api/v2/bookings/\\d+$";

    @Test
    @DisplayName("Same key and same details sent twice: 201 then 200, one booking, same answer")
    void aRepeatedCreateReturnsTheOriginalBookingAndCreatesNoDuplicate() {
        // given a fresh cabin, one key and one booking body
        long cabinId = createFreshCabin();
        String key = newIdempotencyKey();
        String body = standardStayJson(cabinId);

        // when the guest's app sends the booking
        Response first = given()
                .header(IDEMPOTENCY_KEY, key)
                .body(body)
                .when()
                .post(V2_BOOKINGS)
                .then()
                .statusCode(CREATED)
                .header(LOCATION, matchesPattern(V2_BOOKING_LOCATION))
                .extract().response();
        long bookingId = first.jsonPath().getLong("id");

        // and then retries it with the same key, as a slow network makes it do
        Response retry = given()
                .header(IDEMPOTENCY_KEY, key)
                .body(body)
                .when()
                .post(V2_BOOKINGS)
                .then()
                .statusCode(OK)
                .header(LOCATION, endsWith(V2_BOOKINGS + "/" + bookingId))
                .extract().response();

        // then the retry is the same booking, field for field, and nothing new was created
        assertEquals(first.jsonPath().getMap("$"), retry.jsonPath().getMap("$"));
        assertEquals(1, countBookingsForCabin(cabinId));
    }

    @Test
    @DisplayName("Same key with different details: 422, and nothing new is created")
    void reusingAKeyWithDifferentDetailsIsRefusedWith422() {
        // given a booking made with a key
        long cabinId = createFreshCabin();
        String key = newIdempotencyKey();
        bookWithKey(key, standardStayJson(cabinId));

        // when the same key is sent with other dates
        given()
                .header(IDEMPOTENCY_KEY, key)
                .body(stayJson(cabinId, STAY_CHECK_IN, STAY_CHECK_OUT.plusDays(1)))
                .when()
                .post(V2_BOOKINGS)
                // then it is refused, and the error says which key was misused
                .then()
                .statusCode(UNPROCESSABLE_CONTENT)
                .body("status", equalTo(UNPROCESSABLE_CONTENT))
                .body("message", containsString(key))
                .body("fields", anEmptyMap());
        assertEquals(1, countBookingsForCabin(cabinId));
    }

    @Test
    @DisplayName("A failed attempt stores nothing, so the same key can be retried with fixed data")
    void aFailedAttemptCanBeRetriedWithTheSameKey() {
        // given a first attempt that fails because the cabin does not exist
        long cabinId = createFreshCabin();
        String key = newIdempotencyKey();
        given()
                .header(IDEMPOTENCY_KEY, key)
                .body(standardStayJson(UNKNOWN_ID))
                .when()
                .post(V2_BOOKINGS)
                .then()
                .statusCode(NOT_FOUND);

        // when the guest retries with the same key and a real cabin
        given()
                .header(IDEMPOTENCY_KEY, key)
                .body(standardStayJson(cabinId))
                .when()
                .post(V2_BOOKINGS)
                // then the booking is made
                .then()
                .statusCode(CREATED);
        assertEquals(1, countBookingsForCabin(cabinId));
    }

    @Test
    @DisplayName("A retry that lost its key still cannot double-book: 409, one booking")
    void aRetryThatLostItsKeyStillCannotDoubleBook() {
        // given a booking already made
        long cabinId = createFreshCabin();
        bookWithKey(newIdempotencyKey(), standardStayJson(cabinId));

        // when the same details arrive with a new key
        given()
                .header(IDEMPOTENCY_KEY, newIdempotencyKey())
                .body(standardStayJson(cabinId))
                .when()
                .post(V2_BOOKINGS)
                // then the overlap rule refuses it
                .then()
                .statusCode(CONFLICT);
        assertEquals(1, countBookingsForCabin(cabinId));
    }

    private static void bookWithKey(String key, String body) {
        given()
                .header(IDEMPOTENCY_KEY, key)
                .body(body)
                .when()
                .post(V2_BOOKINGS)
                .then()
                .statusCode(CREATED);
    }
}