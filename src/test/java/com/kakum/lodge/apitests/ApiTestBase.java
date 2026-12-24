package com.kakum.lodge.apitests;

import io.qameta.allure.restassured.AllureRestAssured;
import io.restassured.RestAssured;
import io.restassured.builder.RequestSpecBuilder;
import io.restassured.config.JsonConfig;
import io.restassured.config.RestAssuredConfig;
import io.restassured.http.ContentType;
import io.restassured.path.json.config.JsonPathConfig;
import org.junit.jupiter.api.BeforeAll;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.UUID;

import static io.restassured.RestAssured.given;

/**
 * What every API test shares: where the API is, the contract's paths, headers and status codes,
 * the test data from TESTPLAN.md section 5.6, and the setup steps many tests repeat.
 */
public abstract class ApiTestBase {

    protected static final int OK = 200;
    protected static final int CREATED = 201;
    protected static final int NO_CONTENT = 204;
    protected static final int BAD_REQUEST = 400;
    protected static final int NOT_FOUND = 404;
    protected static final int CONFLICT = 409;
    protected static final int UNPROCESSABLE_CONTENT = 422;

    protected static final String API_DOCS = "/v3/api-docs";
    protected static final String CABINS = "/api/cabins";
    protected static final String CABIN_BY_ID = "/api/cabins/{id}";
    protected static final String V1_BOOKINGS = "/api/bookings";
    protected static final String V1_BOOKING_BY_ID = "/api/bookings/{id}";
    protected static final String V2_BOOKINGS = "/api/v2/bookings";
    protected static final String V2_BOOKING_BY_ID = "/api/v2/bookings/{id}";
    protected static final String V2_BOOKING_HISTORY = "/api/v2/bookings/{id}/history";
    protected static final String V2_CABIN_AVAILABILITY = "/api/v2/cabins/{cabinId}/availability";

    // ADDED constants, just above IDEMPOTENCY_KEY
    protected static final String BOOKING_DETAILS_SCHEMA = "schemas/booking-details.json";
    protected static final String API_ERROR_SCHEMA = "schemas/api-error.json";
    protected static final String BOOKING_HISTORY_SCHEMA = "schemas/booking-history.json";
    protected static final String AVAILABILITY_SCHEMA = "schemas/availability.json";
    protected static final String CABIN_SCHEMA = "schemas/cabin.json";
    protected static final String BOOKING_SCHEMA = "schemas/booking.json";

    protected static final String IDEMPOTENCY_KEY = "Idempotency-Key";
    protected static final String LOCATION = "Location";

    protected static final String GUEST_NAME = "Ama Mensah";
    protected static final String PHONE = "0244123456";
    protected static final int GUESTS = 2;
    protected static final BigDecimal NIGHTLY_RATE = new BigDecimal("1000.00");
    protected static final String CURRENCY = "GHS";
    // Far in the future, on a cabin each test creates itself, so no other booking can clash.
    protected static final LocalDate STAY_CHECK_IN = LocalDate.of(2030, 1, 10);
    protected static final LocalDate STAY_CHECK_OUT = LocalDate.of(2030, 1, 15);
    protected static final int STAY_NIGHTS = 5;
    protected static final long UNKNOWN_ID = 999_999_999L;

    protected static final String INVALID_REQUEST = "Invalid request";
    protected static final String REQUIRED = "is required";
    protected static final String WRONG_FORMAT = "has the wrong format";
    protected static final String MUST_BE_AFTER_CHECK_IN = "must be after checkIn";
    protected static final String UNKNOWN_CABIN = "Cabin " + UNKNOWN_ID + " not found";
    protected static final String UNKNOWN_BOOKING = "Booking " + UNKNOWN_ID + " not found";

    private static final String BASE_URL_PROPERTY = "api.base-url";
    private static final String DEFAULT_BASE_URL = "http://localhost:8080";
    private static final int CABIN_SLEEPS = 6;
    private static final String CABIN_JSON = """
            {"name": "%s", "sleeps": %d, "nightlyRate": %s}""";
    private static final String STAY_JSON = """
            {"cabinId": %d, "checkIn": "%s", "checkOut": "%s", "guests": %d, \
            "guestName": "%s", "phone": "%s"}""";

    @BeforeAll
    static void pointRestAssuredAtTheApi() {
        RestAssured.baseURI = System.getProperty(BASE_URL_PROPERTY, DEFAULT_BASE_URL);
        // Reads prices as BigDecimal, not float, so 5000.00 is compared exactly.
        RestAssured.config = RestAssuredConfig.config().jsonConfig(JsonConfig.jsonConfig()
                .numberReturnType(JsonPathConfig.NumberReturnType.BIG_DECIMAL));

        RestAssured.requestSpecification = new RequestSpecBuilder()
                .setContentType(ContentType.JSON)
                .setAccept(ContentType.JSON)
                // Records every request and response in the Allure report.
                .addFilter(new AllureRestAssured())
                .build();
        // Prints the full request and response to the console, but only when a check fails.
        RestAssured.enableLoggingOfRequestAndResponseIfValidationFails();
    }

    /** A new key for every create, so no test ever replays another test's booking by accident. */
    protected static String newIdempotencyKey() {
        return UUID.randomUUID().toString();
    }

    /** A cabin that belongs to one test only, so its bookings never meet another test's. */
    protected static long createFreshCabin() {
        return given()
                .body(cabinJson(newCabinName(), CABIN_SLEEPS, NIGHTLY_RATE))
                .when()
                .post(CABINS)
                .then()
                .statusCode(CREATED)
                .extract().jsonPath().getLong("id");
    }

    /** A cabin name no other test uses, so a test can tell its own cabin apart. */
    protected static String newCabinName() {
        return "Test cabin " + UUID.randomUUID();
    }

    /** A cabin body with the given details. */
    protected static String cabinJson(String name, int sleeps, BigDecimal nightlyRate) {
        return CABIN_JSON.formatted(name, sleeps, nightlyRate);
    }

    /** How many current bookings the cabin has, read through the v1 list endpoint. */
    protected static int countBookingsForCabin(long cabinId) {
        return given()
                .queryParam("cabinId", cabinId)
                .when()
                .get(V1_BOOKINGS)
                .then()
                .statusCode(OK)
                .extract().jsonPath().getList("$").size();
    }

    /** Books a stay through v2 and returns its id. Sets up a booking that already exists. */
    protected static long createV2Booking(String key, String body) {
        return given()
                .header(IDEMPOTENCY_KEY, key)
                .body(body)
                .when()
                .post(V2_BOOKINGS)
                .then()
                .statusCode(CREATED)
                .extract().jsonPath().getLong("id");
    }

    /** A booking body; v1 and v2 accept the same fields. */
    protected static String stayJson(long cabinId, LocalDate checkIn, LocalDate checkOut) {
        return stayJson(cabinId, checkIn, checkOut, GUESTS);
    }

    /** A booking body for a chosen number of guests. */
    protected static String stayJson(long cabinId, LocalDate checkIn, LocalDate checkOut,
                                     int guests) {
        return STAY_JSON.formatted(cabinId, checkIn, checkOut, guests, GUEST_NAME, PHONE);
    }

    /** The standard stay from the test plan: 10 to 15 January 2030. */
    protected static String standardStayJson(long cabinId) {
        return stayJson(cabinId, STAY_CHECK_IN, STAY_CHECK_OUT);
    }
}