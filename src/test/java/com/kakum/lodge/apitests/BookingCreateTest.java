package com.kakum.lodge.apitests;

import io.restassured.http.ContentType;
import io.restassured.response.Response;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static io.restassured.RestAssured.given;
import static io.restassured.module.jsv.JsonSchemaValidator.matchesJsonSchemaInClasspath;
import static org.hamcrest.Matchers.comparesEqualTo;
import static org.hamcrest.Matchers.equalTo;
import static org.hamcrest.Matchers.hasKey;
import static org.hamcrest.Matchers.matchesPattern;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Section 5.3 of TESTPLAN.md: creating a v2 booking, and every way a create can be refused. */
@DisplayName("v2 booking: create, and every way a create is refused")
class BookingCreateTest extends ApiTestBase {

    private static final String V2_BOOKING_LOCATION = ".*/api/v2/bookings/\\d+$";
    private static final String BAD_REQUEST_REASON = "Bad Request";
    private static final String INVALID_REQUEST = "Invalid request";
    private static final String KEY_FIELD = "fields.'Idempotency-Key'";
    private static final int MAX_KEY_LENGTH = 64;
    private static final String BLANK_KEY = "   ";
    private static final String INVALID_FIELDS_JSON = """
            {"cabinId": %d, "guests": 0, "guestName": "", "phone": "abc"}""";

    @Test
    @DisplayName("A valid booking is created: 201, Location, and a body that matches the contract")
    void createsABookingWithLocationAndPrice() {
        // given a fresh cabin at 1000.00 a night
        long cabinId = createFreshCabin();
        BigDecimal expectedPrice = NIGHTLY_RATE.multiply(BigDecimal.valueOf(STAY_NIGHTS));

        // when a guest books 10 to 15 January
        Response created = given()
                .header(IDEMPOTENCY_KEY, newIdempotencyKey())
                .body(standardStayJson(cabinId))
                .when()
                .post(V2_BOOKINGS)
                // then the booking is created, and every field the contract promises is right
                .then()
                .statusCode(CREATED)
                .contentType(ContentType.JSON)
                .header(LOCATION, matchesPattern(V2_BOOKING_LOCATION))
                .body(matchesJsonSchemaInClasspath(BOOKING_DETAILS_SCHEMA))
                .body("cabinId", equalTo(Math.toIntExact(cabinId)))
                .body("checkIn", equalTo(STAY_CHECK_IN.toString()))
                .body("checkOut", equalTo(STAY_CHECK_OUT.toString()))
                .body("nights", equalTo(STAY_NIGHTS))
                .body("guests", equalTo(GUESTS))
                .body("guestName", equalTo(GUEST_NAME))
                .body("phone", equalTo(PHONE))
                .body("totalPrice", comparesEqualTo(expectedPrice))
                .body("currency", equalTo(CURRENCY))
                .extract().response();

        // and the Location header points at this very booking
        long bookingId = created.jsonPath().getLong("id");
        assertTrue(created.header(LOCATION).endsWith(V2_BOOKINGS + "/" + bookingId));
    }

    @Test
    @DisplayName("Invalid fields are refused with 400, naming each bad field")
    void rejectsInvalidFieldsWithFieldLevelDetail() {
        // given a body with no dates, no guests, an empty name and a bad phone
        long cabinId = createFreshCabin();

        // when it is sent
        given()
                .header(IDEMPOTENCY_KEY, newIdempotencyKey())
                .body(INVALID_FIELDS_JSON.formatted(cabinId))
                .when()
                .post(V2_BOOKINGS)
                // then every bad field is named, in the contract's error shape
                .then()
                .statusCode(BAD_REQUEST)
                .body(matchesJsonSchemaInClasspath(API_ERROR_SCHEMA))
                .body("status", equalTo(BAD_REQUEST))
                .body("error", equalTo(BAD_REQUEST_REASON))
                .body("message", equalTo(INVALID_REQUEST))
                .body("fields", hasKey("checkIn"))
                .body("fields", hasKey("checkOut"))
                .body("fields", hasKey("guests"))
                .body("fields", hasKey("guestName"))
                .body("fields", hasKey("phone"));
        assertEquals(0, countBookingsForCabin(cabinId));
    }

    @Test
    @DisplayName("A check-out that is not after check-in is refused with 400 on checkOut")
    void rejectsACheckOutThatIsNotAfterCheckIn() {
        // given a fresh cabin
        long cabinId = createFreshCabin();

        // when check-out is the same day as check-in
        given()
                .header(IDEMPOTENCY_KEY, newIdempotencyKey())
                .body(stayJson(cabinId, STAY_CHECK_IN, STAY_CHECK_IN))
                .when()
                .post(V2_BOOKINGS)
                // then the error names checkOut
                .then()
                .statusCode(BAD_REQUEST)
                .body(matchesJsonSchemaInClasspath(API_ERROR_SCHEMA))
                .body("fields.checkOut", equalTo("must be after checkIn"));
    }

    @Test
    @DisplayName("A missing Idempotency-Key is refused with 400 on the header")
    void rejectsAMissingIdempotencyKey() {
        // given a valid booking body but no key
        long cabinId = createFreshCabin();

        // when it is sent without the header
        given()
                .body(standardStayJson(cabinId))
                .when()
                .post(V2_BOOKINGS)
                // then the error names the header
                .then()
                .statusCode(BAD_REQUEST)
                .body(matchesJsonSchemaInClasspath(API_ERROR_SCHEMA))
                .body(KEY_FIELD, equalTo("is required"));
        assertEquals(0, countBookingsForCabin(cabinId));
    }

    @Test
    @DisplayName("A blank Idempotency-Key is refused with 400 on the header")
    void rejectsABlankIdempotencyKey() {
        // given a valid booking body
        long cabinId = createFreshCabin();

        // when it is sent with a key of only spaces
        given()
                .header(IDEMPOTENCY_KEY, BLANK_KEY)
                .body(standardStayJson(cabinId))
                .when()
                .post(V2_BOOKINGS)
                // then the error names the header
                .then()
                .statusCode(BAD_REQUEST)
                .body(matchesJsonSchemaInClasspath(API_ERROR_SCHEMA))
                .body(KEY_FIELD, equalTo("must not be blank"));
    }

    @Test
    @DisplayName("An Idempotency-Key longer than 64 characters is refused with 400 on the header")
    void rejectsAnOverLongIdempotencyKey() {
        // given a valid booking body
        long cabinId = createFreshCabin();

        // when it is sent with a key one character too long
        given()
                .header(IDEMPOTENCY_KEY, "k".repeat(MAX_KEY_LENGTH + 1))
                .body(standardStayJson(cabinId))
                .when()
                .post(V2_BOOKINGS)
                // then the error names the header and the limit
                .then()
                .statusCode(BAD_REQUEST)
                .body(matchesJsonSchemaInClasspath(API_ERROR_SCHEMA))
                .body(KEY_FIELD, equalTo("must be at most " + MAX_KEY_LENGTH + " characters"));
    }

    @Test
    @DisplayName("Unreadable JSON is refused with 400, naming the field that could not be read")
    void rejectsUnreadableJson() {
        // given a body whose check-in is not a date
        long cabinId = createFreshCabin();
        String body = standardStayJson(cabinId).replace(STAY_CHECK_IN.toString(), "not-a-date");

        // when it is sent
        given()
                .header(IDEMPOTENCY_KEY, newIdempotencyKey())
                .body(body)
                .when()
                .post(V2_BOOKINGS)
                // then the error names checkIn
                .then()
                .statusCode(BAD_REQUEST)
                .body(matchesJsonSchemaInClasspath(API_ERROR_SCHEMA))
                .body("fields.checkIn", equalTo("has the wrong format"));
    }

    @Test
    @DisplayName("Control characters in the guest name are refused with 400 on guestName")
    void rejectsControlCharactersInTheGuestName() {
        // given a guest name with a line break in it
        long cabinId = createFreshCabin();
        String body = standardStayJson(cabinId).replace(GUEST_NAME, "Ama\\nMensah");

        // when it is sent
        given()
                .header(IDEMPOTENCY_KEY, newIdempotencyKey())
                .body(body)
                .when()
                .post(V2_BOOKINGS)
                // then the error names guestName
                .then()
                .statusCode(BAD_REQUEST)
                .body(matchesJsonSchemaInClasspath(API_ERROR_SCHEMA))
                .body("fields", hasKey("guestName"));
    }

    @Test
    @DisplayName("A booking for an unknown cabin is refused with 404")
    void refusesAnUnknownCabinWith404() {
        // given a cabin id that does not exist
        // when a booking is sent for it
        given()
                .header(IDEMPOTENCY_KEY, newIdempotencyKey())
                .body(standardStayJson(UNKNOWN_ID))
                .when()
                .post(V2_BOOKINGS)
                // then it is refused with the contract's error shape
                .then()
                .statusCode(NOT_FOUND)
                .body(matchesJsonSchemaInClasspath(API_ERROR_SCHEMA))
                .body("status", equalTo(NOT_FOUND))
                .body("message", equalTo("Cabin " + UNKNOWN_ID + " not found"));
    }
}