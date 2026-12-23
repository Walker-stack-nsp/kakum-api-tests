package com.kakum.lodge.apitests;

import io.restassured.http.ContentType;
import io.restassured.response.Response;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static io.restassured.RestAssured.given;
import static io.restassured.module.jsv.JsonSchemaValidator.matchesJsonSchemaInClasspath;
import static org.hamcrest.Matchers.anEmptyMap;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.emptyString;
import static org.hamcrest.Matchers.equalTo;
import static org.hamcrest.Matchers.everyItem;
import static org.hamcrest.Matchers.hasKey;
import static org.hamcrest.Matchers.matchesPattern;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Section 5.5 of TESTPLAN.md: the v1 booking endpoints, the cabin filter, and their errors. */
@DisplayName("v1 bookings: create, read, list by cabin, update, delete, and their errors")
class BookingApiTest extends ApiTestBase {

    private static final String BOOKING_LOCATION = ".*/api/bookings/\\d+$";
    private static final String CABIN_ID_FILTER = "cabinId";
    private static final int UPDATED_GUESTS = 4;
    private static final String INVALID_REQUEST = "Invalid request";
    private static final String CHECK_OUT_NOT_AFTER_CHECK_IN = "Check-out must be after check-in";
    private static final String UNKNOWN_CABIN = "Cabin " + UNKNOWN_ID + " not found";
    private static final String UNKNOWN_BOOKING = "Booking " + UNKNOWN_ID + " not found";
    private static final String INVALID_FIELDS_JSON = """
            {"cabinId": %d, "guests": 0, "guestName": "", "phone": ""}""";

    @Test
    @DisplayName("A valid booking is created: 201, Location, and a body that matches the contract")
    void createsABookingWithLocation() {
        // given a fresh cabin
        long cabinId = createFreshCabin();

        // when a guest books 10 to 15 January through v1
        Response created = given()
                .body(standardStayJson(cabinId))
                .when()
                .post(V1_BOOKINGS)
                // then it is 201 with a Location (gap C1: the contract says 200), and the body is right
                .then()
                .statusCode(CREATED)
                .contentType(ContentType.JSON)
                .header(LOCATION, matchesPattern(BOOKING_LOCATION))
                .body(matchesJsonSchemaInClasspath(BOOKING_SCHEMA))
                .body("cabinId", equalTo(Math.toIntExact(cabinId)))
                .body("checkIn", equalTo(STAY_CHECK_IN.toString()))
                .body("checkOut", equalTo(STAY_CHECK_OUT.toString()))
                .body("guests", equalTo(GUESTS))
                .body("guestName", equalTo(GUEST_NAME))
                .body("phone", equalTo(PHONE))
                .extract().response();

        // and the Location header points at this very booking
        long bookingId = created.jsonPath().getLong("id");
        assertTrue(created.header(LOCATION).endsWith(V1_BOOKINGS + "/" + bookingId));
    }

    @Test
    @DisplayName("A booking is read back exactly as it was created")
    void readsABookingById() {
        // given a booking that was just created
        long cabinId = createFreshCabin();
        Response created = given()
                .body(standardStayJson(cabinId))
                .when()
                .post(V1_BOOKINGS)
                .then()
                .statusCode(CREATED)
                .extract().response();
        long bookingId = created.jsonPath().getLong("id");

        // when it is read by its id
        Response fetched = given()
                .when()
                .get(V1_BOOKING_BY_ID, bookingId)
                // then it matches the contract and is the same booking, field for field
                .then()
                .statusCode(OK)
                .contentType(ContentType.JSON)
                .body(matchesJsonSchemaInClasspath(BOOKING_SCHEMA))
                .extract().response();
        assertEquals(created.jsonPath().getMap("$"), fetched.jsonPath().getMap("$"));
    }

    @Test
    @DisplayName("Filtering by cabin returns that cabin's bookings and no others")
    void listsOnlyTheBookingsOfTheGivenCabin() {
        // given two cabins with one booking each
        long cabinId = createFreshCabin();
        long otherCabinId = createFreshCabin();
        long bookingId = createV1Booking(standardStayJson(cabinId));
        createV1Booking(standardStayJson(otherCabinId));

        // when the bookings are listed for the first cabin
        given()
                .queryParam(CABIN_ID_FILTER, cabinId)
                .when()
                .get(V1_BOOKINGS)
                // then only its own booking comes back
                .then()
                .statusCode(OK)
                .contentType(ContentType.JSON)
                .body("id", contains(Math.toIntExact(bookingId)))
                .body("cabinId", everyItem(equalTo(Math.toIntExact(cabinId))));
    }

    @Test
    @DisplayName("A booking is updated, and the change is saved")
    void updatesABooking() {
        // given a booking for two guests
        long cabinId = createFreshCabin();
        long bookingId = createV1Booking(standardStayJson(cabinId));

        // when it is changed to four guests
        given()
                .body(stayJson(cabinId, STAY_CHECK_IN, STAY_CHECK_OUT, UPDATED_GUESTS))
                .when()
                .put(V1_BOOKING_BY_ID, bookingId)
                // then the response shows the change
                .then()
                .statusCode(OK)
                .body(matchesJsonSchemaInClasspath(BOOKING_SCHEMA))
                .body("id", equalTo(Math.toIntExact(bookingId)))
                .body("guests", equalTo(UPDATED_GUESTS));

        // and reading it again shows the change was saved
        given()
                .when()
                .get(V1_BOOKING_BY_ID, bookingId)
                .then()
                .statusCode(OK)
                .body("guests", equalTo(UPDATED_GUESTS));
    }

    @Test
    @DisplayName("A booking is deleted: 204 with no body, then it is gone")
    void deletesABooking() {
        // given a booking that was just created
        long cabinId = createFreshCabin();
        long bookingId = createV1Booking(standardStayJson(cabinId));

        // when it is deleted
        given()
                .when()
                .delete(V1_BOOKING_BY_ID, bookingId)
                // then it is 204 with an empty body (gap C2: the contract says 200)
                .then()
                .statusCode(NO_CONTENT)
                .body(emptyString());

        // and it can no longer be read, and the cabin has no bookings left
        given()
                .when()
                .get(V1_BOOKING_BY_ID, bookingId)
                .then()
                .statusCode(NOT_FOUND);
        assertEquals(0, countBookingsForCabin(cabinId));
    }

    @Test
    @DisplayName("A new booking with invalid fields is refused with 400, naming each bad field")
    void rejectsInvalidFieldsOnCreate() {
        // given a body with no dates, no guests, and an empty name and phone
        long cabinId = createFreshCabin();

        // when it is sent
        given()
                .body(INVALID_FIELDS_JSON.formatted(cabinId))
                .when()
                .post(V1_BOOKINGS)
                // then every bad field is named, in the contract's error shape
                .then()
                .statusCode(BAD_REQUEST)
                .body(matchesJsonSchemaInClasspath(API_ERROR_SCHEMA))
                .body("message", equalTo(INVALID_REQUEST))
                .body("fields", hasKey("checkIn"))
                .body("fields", hasKey("checkOut"))
                .body("fields", hasKey("guests"))
                .body("fields", hasKey("guestName"))
                .body("fields", hasKey("phone"));
        assertEquals(0, countBookingsForCabin(cabinId));
    }

    @Test
    @DisplayName("A check-out that is not after check-in is refused with 400")
    void rejectsACheckOutThatIsNotAfterCheckIn() {
        // given a fresh cabin
        long cabinId = createFreshCabin();

        // when check-out is the same day as check-in
        given()
                .body(stayJson(cabinId, STAY_CHECK_IN, STAY_CHECK_IN))
                .when()
                .post(V1_BOOKINGS)
                // then it is refused; unlike v2, v1 names no field
                .then()
                .statusCode(BAD_REQUEST)
                .body(matchesJsonSchemaInClasspath(API_ERROR_SCHEMA))
                .body("message", equalTo(CHECK_OUT_NOT_AFTER_CHECK_IN))
                .body("fields", anEmptyMap());
        assertEquals(0, countBookingsForCabin(cabinId));
    }

    @Test
    @DisplayName("An invalid update is refused with 400, and the booking is unchanged")
    void rejectsInvalidFieldsOnUpdate() {
        // given a booking for two guests
        long cabinId = createFreshCabin();
        long bookingId = createV1Booking(standardStayJson(cabinId));

        // when it is updated with invalid fields
        given()
                .body(INVALID_FIELDS_JSON.formatted(cabinId))
                .when()
                .put(V1_BOOKING_BY_ID, bookingId)
                // then the update is refused and names the bad fields
                .then()
                .statusCode(BAD_REQUEST)
                .body(matchesJsonSchemaInClasspath(API_ERROR_SCHEMA))
                .body("fields", hasKey("guests"));

        // and the booking still has its old details
        given()
                .when()
                .get(V1_BOOKING_BY_ID, bookingId)
                .then()
                .statusCode(OK)
                .body("guests", equalTo(GUESTS))
                .body("checkIn", equalTo(STAY_CHECK_IN.toString()));
    }

    @Test
    @DisplayName("A booking for an unknown cabin is refused with 404")
    void refusesAnUnknownCabinWith404() {
        // given a cabin id that does not exist
        // when a booking is sent for it
        given()
                .body(standardStayJson(UNKNOWN_ID))
                .when()
                .post(V1_BOOKINGS)
                // then it is refused with the contract's error shape
                .then()
                .statusCode(NOT_FOUND)
                .body(matchesJsonSchemaInClasspath(API_ERROR_SCHEMA))
                .body("message", equalTo(UNKNOWN_CABIN));
    }

    @Test
    @DisplayName("Reading an unknown booking is refused with 404")
    void readingAnUnknownBookingIs404() {
        // given a booking id that does not exist
        // when it is read
        given()
                .when()
                .get(V1_BOOKING_BY_ID, UNKNOWN_ID)
                // then it is refused with the contract's error shape
                .then()
                .statusCode(NOT_FOUND)
                .body(matchesJsonSchemaInClasspath(API_ERROR_SCHEMA))
                .body("message", equalTo(UNKNOWN_BOOKING));
    }

    @Test
    @DisplayName("Updating an unknown booking is refused with 404, and nothing is booked")
    void updatingAnUnknownBookingIs404() {
        // given a booking id that does not exist, and valid details for a real cabin
        long cabinId = createFreshCabin();

        // when it is updated
        given()
                .body(standardStayJson(cabinId))
                .when()
                .put(V1_BOOKING_BY_ID, UNKNOWN_ID)
                // then it is refused with the contract's error shape
                .then()
                .statusCode(NOT_FOUND)
                .body(matchesJsonSchemaInClasspath(API_ERROR_SCHEMA))
                .body("message", equalTo(UNKNOWN_BOOKING));

        // and no booking was created in its place
        assertEquals(0, countBookingsForCabin(cabinId));
    }

    @Test
    @DisplayName("Deleting an unknown booking is refused with 404")
    void deletingAnUnknownBookingIs404() {
        // given a booking id that does not exist
        // when it is deleted
        given()
                .when()
                .delete(V1_BOOKING_BY_ID, UNKNOWN_ID)
                // then it is refused with the contract's error shape
                .then()
                .statusCode(NOT_FOUND)
                .body(matchesJsonSchemaInClasspath(API_ERROR_SCHEMA))
                .body("message", equalTo(UNKNOWN_BOOKING));
    }

    /** Books a stay through v1 and returns its id. */
    private static long createV1Booking(String body) {
        return given()
                .body(body)
                .when()
                .post(V1_BOOKINGS)
                .then()
                .statusCode(CREATED)
                .extract().jsonPath().getLong("id");
    }
}