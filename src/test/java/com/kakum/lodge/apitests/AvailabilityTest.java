package com.kakum.lodge.apitests;

import io.restassured.specification.RequestSpecification;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;

import static io.restassured.RestAssured.given;
import static io.restassured.module.jsv.JsonSchemaValidator.matchesJsonSchemaInClasspath;
import static org.hamcrest.Matchers.comparesEqualTo;
import static org.hamcrest.Matchers.empty;
import static org.hamcrest.Matchers.equalTo;
import static org.junit.jupiter.api.Assertions.assertEquals;

/** Section 5.4 of TESTPLAN.md: checking a stay before booking it. */
@DisplayName("v2 availability: is a cabin free, and what would it cost")
class AvailabilityTest extends ApiTestBase {

    private static final String CHECK_IN = "checkIn";
    private static final String CHECK_OUT = "checkOut";
    private static final String NOT_A_DATE = "not-a-date";

    @Test
    @DisplayName("A free cabin is available, with a quote and no booked ranges")
    void aFreeCabinIsAvailableWithAQuote() {
        // given a fresh cabin at 1000.00 a night with no bookings
        long cabinId = createFreshCabin();
        BigDecimal expectedQuote = NIGHTLY_RATE.multiply(BigDecimal.valueOf(STAY_NIGHTS));

        // when a guest checks 10 to 15 January
        stayQuery(STAY_CHECK_IN.toString(), STAY_CHECK_OUT.toString())
                .when()
                .get(V2_CABIN_AVAILABILITY, cabinId)
                // then it is free, priced for five nights, and matches the contract
                .then()
                .statusCode(OK)
                .body(matchesJsonSchemaInClasspath(AVAILABILITY_SCHEMA))
                .body("cabinId", equalTo(Math.toIntExact(cabinId)))
                .body(CHECK_IN, equalTo(STAY_CHECK_IN.toString()))
                .body(CHECK_OUT, equalTo(STAY_CHECK_OUT.toString()))
                .body("available", equalTo(true))
                .body("nights", equalTo(STAY_NIGHTS))
                .body("quotedPrice", comparesEqualTo(expectedQuote))
                .body("currency", equalTo(CURRENCY))
                .body("bookedRanges", empty());

        // and checking is read-only: nothing was booked
        assertEquals(0, countBookingsForCabin(cabinId));
    }

    @Test
    @DisplayName("The quote is exactly what the guest then pays")
    void theQuoteIsWhatTheGuestPays() {
        // given the quote for a stay
        long cabinId = createFreshCabin();
        BigDecimal quote = stayQuery(STAY_CHECK_IN.toString(), STAY_CHECK_OUT.toString())
                .when()
                .get(V2_CABIN_AVAILABILITY, cabinId)
                .then()
                .statusCode(OK)
                .extract().jsonPath().get("quotedPrice");

        // when the guest books that same stay
        given()
                .header(IDEMPOTENCY_KEY, newIdempotencyKey())
                .body(standardStayJson(cabinId))
                .when()
                .post(V2_BOOKINGS)
                // then the total price equals the quote
                .then()
                .statusCode(CREATED)
                .body("totalPrice", comparesEqualTo(quote));
    }

    @Test
    @DisplayName("A missing check-out is refused with 400 on checkOut")
    void aMissingCheckOutIs400() {
        // given a fresh cabin
        long cabinId = createFreshCabin();

        // when availability is asked with only a check-in
        given()
                .queryParam(CHECK_IN, STAY_CHECK_IN.toString())
                .when()
                .get(V2_CABIN_AVAILABILITY, cabinId)
                // then the error names checkOut
                .then()
                .statusCode(BAD_REQUEST)
                .body(matchesJsonSchemaInClasspath(API_ERROR_SCHEMA))
                .body("fields.checkOut", equalTo("is required"));
    }

    @Test
    @DisplayName("A badly formatted date is refused with 400 on that date")
    void aBadlyFormattedDateIs400() {
        // given a fresh cabin
        long cabinId = createFreshCabin();

        // when the check-in is not a date
        stayQuery(NOT_A_DATE, STAY_CHECK_OUT.toString())
                .when()
                .get(V2_CABIN_AVAILABILITY, cabinId)
                // then the error names checkIn
                .then()
                .statusCode(BAD_REQUEST)
                .body(matchesJsonSchemaInClasspath(API_ERROR_SCHEMA))
                .body("fields.checkIn", equalTo("has the wrong format"));
    }

    @Test
    @DisplayName("A check-out that is not after check-in is refused with 400 on checkOut")
    void aCheckOutNotAfterCheckInIs400() {
        // given a fresh cabin
        long cabinId = createFreshCabin();
        LocalDate sameDay = STAY_CHECK_IN;

        // when check-out is the same day as check-in
        stayQuery(STAY_CHECK_IN.toString(), sameDay.toString())
                .when()
                .get(V2_CABIN_AVAILABILITY, cabinId)
                // then the error names checkOut
                .then()
                .statusCode(BAD_REQUEST)
                .body(matchesJsonSchemaInClasspath(API_ERROR_SCHEMA))
                .body("fields.checkOut", equalTo("must be after checkIn"));
    }

    @Test
    @DisplayName("An unknown cabin is refused with 404")
    void anUnknownCabinIs404() {
        // given a cabin id that does not exist
        // when availability is asked for it
        stayQuery(STAY_CHECK_IN.toString(), STAY_CHECK_OUT.toString())
                .when()
                .get(V2_CABIN_AVAILABILITY, UNKNOWN_ID)
                // then it is refused with the contract's error shape
                .then()
                .statusCode(NOT_FOUND)
                .body(matchesJsonSchemaInClasspath(API_ERROR_SCHEMA))
                .body("message", equalTo("Cabin " + UNKNOWN_ID + " not found"));
    }

    private static RequestSpecification stayQuery(String checkIn, String checkOut) {
        return given()
                .queryParam(CHECK_IN, checkIn)
                .queryParam(CHECK_OUT, checkOut);
    }
}