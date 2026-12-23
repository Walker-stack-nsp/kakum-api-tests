package com.kakum.lodge.apitests;

import io.restassured.response.Response;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static io.restassured.RestAssured.given;
import static io.restassured.module.jsv.JsonSchemaValidator.matchesJsonSchemaInClasspath;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.equalTo;
import static org.junit.jupiter.api.Assertions.assertEquals;

/** Section 5.3 of TESTPLAN.md: reading a v2 booking back, and its history. */
@DisplayName("v2 booking: fetch by id, and the history behind it")
class BookingLookupTest extends ApiTestBase {

    private static final String NOT_A_NUMBER = "abc";
    private static final int UPDATED_GUESTS = 4;

    @Test
    @DisplayName("A booking is fetched exactly as it was created, price included")
    void fetchesABookingWithItsPrice() {
        // given a booking that was just created
        long cabinId = createFreshCabin();
        Response created = given()
                .header(IDEMPOTENCY_KEY, newIdempotencyKey())
                .body(standardStayJson(cabinId))
                .when()
                .post(V2_BOOKINGS)
                .then()
                .statusCode(CREATED)
                .extract().response();
        long bookingId = created.jsonPath().getLong("id");

        // when it is fetched by its id
        Response fetched = given()
                .when()
                .get(V2_BOOKING_BY_ID, bookingId)
                // then it matches the contract and is the same booking, field for field
                .then()
                .statusCode(OK)
                .body(matchesJsonSchemaInClasspath(BOOKING_DETAILS_SCHEMA))
                .extract().response();
        assertEquals(created.jsonPath().getMap("$"), fetched.jsonPath().getMap("$"));
    }

    @Test
    @DisplayName("An unknown booking id is refused with 404")
    void anUnknownBookingIdIs404() {
        // given a booking id that does not exist
        // when it is fetched
        given()
                .when()
                .get(V2_BOOKING_BY_ID, UNKNOWN_ID)
                // then it is refused with the contract's error shape
                .then()
                .statusCode(NOT_FOUND)
                .body(matchesJsonSchemaInClasspath(API_ERROR_SCHEMA))
                .body("message", equalTo("Booking " + UNKNOWN_ID + " not found"));
    }

    @Test
    @DisplayName("A booking id that is not a number is refused with 400 on id")
    void aNonNumericBookingIdIs400() {
        // given an id that is not a number
        // when it is fetched
        given()
                .when()
                .get(V2_BOOKING_BY_ID, NOT_A_NUMBER)
                // then the error names the id
                .then()
                .statusCode(BAD_REQUEST)
                .body(matchesJsonSchemaInClasspath(API_ERROR_SCHEMA))
                .body("fields.id", equalTo("has the wrong format"));
    }

    @Test
    @DisplayName("History keeps create, update and cancel in order, even after the booking is gone")
    void historyKeepsEveryChangeEvenAfterCancel() {
        // given a v2 booking that the front desk then changes and cancels through v1
        long cabinId = createFreshCabin();
        long bookingId = createV2Booking(newIdempotencyKey(), standardStayJson(cabinId));
        given()
                .body(withGuests(standardStayJson(cabinId), UPDATED_GUESTS))
                .when()
                .put(V1_BOOKING_BY_ID, bookingId)
                .then()
                .statusCode(OK);
        given()
                .when()
                .delete(V1_BOOKING_BY_ID, bookingId)
                .then()
                .statusCode(NO_CONTENT);

        // when its history is fetched
        given()
                .when()
                .get(V2_BOOKING_HISTORY, bookingId)
                // then every change is there, oldest first, with the booking as it was at each step
                .then()
                .statusCode(OK)
                .body(matchesJsonSchemaInClasspath(BOOKING_HISTORY_SCHEMA))
                .body("action", contains("CREATED", "UPDATED", "CANCELLED"))
                .body("sequence", contains(1, 2, 3))
                .body("[0].booking.guests", equalTo(GUESTS))
                .body("[1].booking.guests", equalTo(UPDATED_GUESTS));

        // and the booking itself is gone
        given()
                .when()
                .get(V2_BOOKING_BY_ID, bookingId)
                .then()
                .statusCode(NOT_FOUND);
    }

    @Test
    @DisplayName("The history of a booking that never existed is refused with 404")
    void historyOfABookingThatNeverExistedIs404() {
        // given a booking id that never existed
        // when its history is fetched
        given()
                .when()
                .get(V2_BOOKING_HISTORY, UNKNOWN_ID)
                // then it is refused with the contract's error shape
                .then()
                .statusCode(NOT_FOUND)
                .body(matchesJsonSchemaInClasspath(API_ERROR_SCHEMA));
    }

    private static String withGuests(String stayJson, int guests) {
        return stayJson.replace("\"guests\": " + GUESTS, "\"guests\": " + guests);
    }
}