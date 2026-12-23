package com.kakum.lodge.apitests;

import io.restassured.http.ContentType;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.time.LocalDate;

import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.allOf;
import static org.hamcrest.Matchers.anEmptyMap;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.equalTo;
import static org.hamcrest.Matchers.hasKey;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.not;
import static org.hamcrest.Matchers.notNullValue;
import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * G2 in TESTPLAN.md: a booking that overlaps an existing one is refused, and nothing is created.
 * Every test starts from the standard existing stay: 10 to 15 January 2030 on a fresh cabin.
 */
@DisplayName("Conflicts: an overlapping booking is refused with 409")
class BookingConflictTest extends ApiTestBase {

    private static final String CONFLICT_REASON = "Conflict";

    @Test
    @DisplayName("A stay inside an existing booking is refused with 409, and nothing is created")
    void anOverlappingStayIsRefusedWith409AndNothingIsCreated() {
        // given a cabin already booked from 10 to 15 January
        long cabinId = createFreshCabin();
        createV2Booking(newIdempotencyKey(), standardStayJson(cabinId));

        // when another guest asks for 12 to 14 January
        given()
                .header(IDEMPOTENCY_KEY, newIdempotencyKey())
                .body(stayJson(cabinId, LocalDate.of(2030, 1, 12), LocalDate.of(2030, 1, 14)))
                .when()
                .post(V2_BOOKINGS)
                // then it is refused with the contract's error shape, naming the dates that clash
                .then()
                .statusCode(CONFLICT)
                .contentType(ContentType.JSON)
                .body("status", equalTo(CONFLICT))
                .body("error", equalTo(CONFLICT_REASON))
                .body("message", allOf(containsString(STAY_CHECK_IN.toString()),
                        containsString(STAY_CHECK_OUT.toString())))
                .body("fields", anEmptyMap())
                .body("timestamp", notNullValue());
        assertEquals(1, countBookingsForCabin(cabinId));
    }

    @ParameterizedTest(name = "{0}: {1} to {2} is refused")
    @CsvSource({
            "starts before and ends inside, 2030-01-08, 2030-01-11",
            "starts inside and ends after,  2030-01-14, 2030-01-17",
            "exactly the same dates,        2030-01-10, 2030-01-15",
            "starts before and ends after,  2030-01-05, 2030-01-20"
    })
    @DisplayName("Every kind of overlap is refused with 409")
    void everyKindOfOverlapIsRefused(String overlap, LocalDate checkIn, LocalDate checkOut) {
        // given a cabin already booked from 10 to 15 January
        long cabinId = createFreshCabin();
        createV2Booking(newIdempotencyKey(), standardStayJson(cabinId));

        // when a new stay overlaps it in this way
        given()
                .header(IDEMPOTENCY_KEY, newIdempotencyKey())
                .body(stayJson(cabinId, checkIn, checkOut))
                .when()
                .post(V2_BOOKINGS)
                // then it is refused, and still only the first booking exists
                .then()
                .statusCode(CONFLICT);
        assertEquals(1, countBookingsForCabin(cabinId), overlap);
    }

    @ParameterizedTest(name = "{0}: {1} to {2} is allowed")
    @CsvSource({
            "arrives on the day the last guest leaves, 2030-01-15, 2030-01-18",
            "leaves on the day the next guest arrives, 2030-01-05, 2030-01-10"
    })
    @DisplayName("Stays that only touch an existing booking are allowed")
    void staysThatOnlyTouchAreAllowed(String touch, LocalDate checkIn, LocalDate checkOut) {
        // given a cabin already booked from 10 to 15 January
        long cabinId = createFreshCabin();
        createV2Booking(newIdempotencyKey(), standardStayJson(cabinId));

        // when a new stay only touches it
        given()
                .header(IDEMPOTENCY_KEY, newIdempotencyKey())
                .body(stayJson(cabinId, checkIn, checkOut))
                .when()
                .post(V2_BOOKINGS)
                // then it is booked, because check-out day is not a night stayed
                .then()
                .statusCode(CREATED);
        assertEquals(2, countBookingsForCabin(cabinId), touch);
    }

    @Test
    @DisplayName("A v2 booking cannot overlap a booking the front desk made through v1")
    void aV2BookingCannotOverlapAV1Booking() {
        // given the front desk booked 10 to 15 January through v1
        long cabinId = createFreshCabin();
        given()
                .body(standardStayJson(cabinId))
                .when()
                .post(V1_BOOKINGS)
                .then()
                .statusCode(CREATED);

        // when a guest asks for the same dates through v2
        given()
                .header(IDEMPOTENCY_KEY, newIdempotencyKey())
                .body(standardStayJson(cabinId))
                .when()
                .post(V2_BOOKINGS)
                // then v2 refuses it
                .then()
                .statusCode(CONFLICT);
        assertEquals(1, countBookingsForCabin(cabinId));
    }

    @Test
    @DisplayName("Availability reports the same clash the booking endpoint refuses")
    void availabilityAgreesWithTheConflictRule() {
        // given a cabin already booked from 10 to 15 January
        long cabinId = createFreshCabin();
        createV2Booking(newIdempotencyKey(), standardStayJson(cabinId));

        // when a guest checks 12 to 14 January
        given()
                .pathParam("cabinId", cabinId)
                .queryParam("checkIn", "2030-01-12")
                .queryParam("checkOut", "2030-01-14")
                .when()
                .get(V2_CABIN_AVAILABILITY)
                // then it is not available, and shows the clashing dates but no guest details
                .then()
                .statusCode(OK)
                .body("available", equalTo(false))
                .body("bookedRanges", hasSize(1))
                .body("bookedRanges[0].checkIn", equalTo(STAY_CHECK_IN.toString()))
                .body("bookedRanges[0].checkOut", equalTo(STAY_CHECK_OUT.toString()))
                .body("bookedRanges[0]", not(hasKey("guestName")));
    }
}
