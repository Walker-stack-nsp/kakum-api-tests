package com.kakum.lodge.apitests;

import io.restassured.http.ContentType;
import io.restassured.response.Response;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static io.restassured.RestAssured.given;
import static io.restassured.module.jsv.JsonSchemaValidator.matchesJsonSchemaInClasspath;
import static org.hamcrest.Matchers.comparesEqualTo;
import static org.hamcrest.Matchers.emptyString;
import static org.hamcrest.Matchers.equalTo;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.hasKey;
import static org.hamcrest.Matchers.matchesPattern;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Section 5.5 of TESTPLAN.md: the v1 cabin endpoints, and their errors. */
@DisplayName("v1 cabins: create, read, update, delete, and their errors")
class CabinApiTest extends ApiTestBase {

    private static final String CABIN_LOCATION = ".*/api/cabins/\\d+$";
    private static final int SLEEPS = 4;
    private static final int UPDATED_SLEEPS = 8;
    private static final BigDecimal UPDATED_RATE = new BigDecimal("1250.50");
    private static final String INVALID_REQUEST = "Invalid request";
    private static final String UNKNOWN_CABIN = "Cabin " + UNKNOWN_ID + " not found";
    private static final String INVALID_CABIN_JSON = """
            {"name": "", "sleeps": 0, "nightlyRate": -1}""";

    @Test
    @DisplayName("A valid cabin is created: 201, Location, and a body that matches the contract")
    void createsACabinWithLocation() {
        // given a new cabin's details
        String name = newCabinName();

        // when it is created
        Response created = given()
                .body(cabinJson(name, SLEEPS, NIGHTLY_RATE))
                .when()
                .post(CABINS)
                // then it is 201 with a Location (gap C1: the contract says 200), and the body is right
                .then()
                .statusCode(CREATED)
                .contentType(ContentType.JSON)
                .header(LOCATION, matchesPattern(CABIN_LOCATION))
                .body(matchesJsonSchemaInClasspath(CABIN_SCHEMA))
                .body("name", equalTo(name))
                .body("sleeps", equalTo(SLEEPS))
                .body("nightlyRate", comparesEqualTo(NIGHTLY_RATE))
                .extract().response();

        // and the Location header points at this very cabin
        long cabinId = created.jsonPath().getLong("id");
        assertTrue(created.header(LOCATION).endsWith(CABINS + "/" + cabinId));
    }

    @Test
    @DisplayName("A cabin is read back with the details it was created with")
    void readsACabinById() {
        // given a cabin that was just created
        String name = newCabinName();
        long cabinId = given()
                .body(cabinJson(name, SLEEPS, NIGHTLY_RATE))
                .when()
                .post(CABINS)
                .then()
                .statusCode(CREATED)
                .extract().jsonPath().getLong("id");

        // when it is read by its id
        given()
                .when()
                .get(CABIN_BY_ID, cabinId)
                // then it matches the contract and holds the same details
                .then()
                .statusCode(OK)
                .contentType(ContentType.JSON)
                .body(matchesJsonSchemaInClasspath(CABIN_SCHEMA))
                .body("id", equalTo(Math.toIntExact(cabinId)))
                .body("name", equalTo(name))
                .body("sleeps", equalTo(SLEEPS))
                .body("nightlyRate", comparesEqualTo(NIGHTLY_RATE));
    }

    @Test
    @DisplayName("The cabin list includes a cabin that was just created")
    void listsCabinsIncludingANewOne() {
        // given a cabin that was just created
        long cabinId = createFreshCabin();

        // when all cabins are listed
        given()
                .when()
                .get(CABINS)
                // then the new cabin is in the list
                .then()
                .statusCode(OK)
                .contentType(ContentType.JSON)
                .body("id", hasItem(Math.toIntExact(cabinId)));
    }

    @Test
    @DisplayName("A cabin is updated, and the change is saved")
    void updatesACabin() {
        // given a cabin that was just created
        long cabinId = createFreshCabin();
        String newName = newCabinName();

        // when its name, size and rate are changed
        given()
                .body(cabinJson(newName, UPDATED_SLEEPS, UPDATED_RATE))
                .when()
                .put(CABIN_BY_ID, cabinId)
                // then the response shows the new details
                .then()
                .statusCode(OK)
                .body(matchesJsonSchemaInClasspath(CABIN_SCHEMA))
                .body("id", equalTo(Math.toIntExact(cabinId)))
                .body("name", equalTo(newName))
                .body("sleeps", equalTo(UPDATED_SLEEPS))
                .body("nightlyRate", comparesEqualTo(UPDATED_RATE));

        // and reading it again shows the change was saved
        given()
                .when()
                .get(CABIN_BY_ID, cabinId)
                .then()
                .statusCode(OK)
                .body("name", equalTo(newName))
                .body("sleeps", equalTo(UPDATED_SLEEPS))
                .body("nightlyRate", comparesEqualTo(UPDATED_RATE));
    }

    @Test
    @DisplayName("A cabin is deleted: 204 with no body, then it is gone")
    void deletesACabin() {
        // given a cabin with no bookings
        long cabinId = createFreshCabin();

        // when it is deleted
        given()
                .when()
                .delete(CABIN_BY_ID, cabinId)
                // then it is 204 with an empty body (gap C2: the contract says 200)
                .then()
                .statusCode(NO_CONTENT)
                .body(emptyString());

        // and it can no longer be read
        given()
                .when()
                .get(CABIN_BY_ID, cabinId)
                .then()
                .statusCode(NOT_FOUND);
    }

    @Test
    @DisplayName("A new cabin with invalid fields is refused with 400, naming each bad field")
    void rejectsInvalidFieldsOnCreate() {
        // given a cabin with a blank name, no beds and a negative rate
        // when it is created
        given()
                .body(INVALID_CABIN_JSON)
                .when()
                .post(CABINS)
                // then every bad field is named, in the contract's error shape
                .then()
                .statusCode(BAD_REQUEST)
                .body(matchesJsonSchemaInClasspath(API_ERROR_SCHEMA))
                .body("message", equalTo(INVALID_REQUEST))
                .body("fields", hasKey("name"))
                .body("fields", hasKey("sleeps"))
                .body("fields", hasKey("nightlyRate"));
    }

    @Test
    @DisplayName("An update with invalid fields is refused with 400, and the cabin is unchanged")
    void rejectsInvalidFieldsOnUpdate() {
        // given a cabin that was just created
        String name = newCabinName();
        long cabinId = given()
                .body(cabinJson(name, SLEEPS, NIGHTLY_RATE))
                .when()
                .post(CABINS)
                .then()
                .statusCode(CREATED)
                .extract().jsonPath().getLong("id");

        // when it is updated with invalid fields
        given()
                .body(INVALID_CABIN_JSON)
                .when()
                .put(CABIN_BY_ID, cabinId)
                // then the update is refused and names the bad fields
                .then()
                .statusCode(BAD_REQUEST)
                .body(matchesJsonSchemaInClasspath(API_ERROR_SCHEMA))
                .body("fields", hasKey("name"));

        // and the cabin still has its old details
        given()
                .when()
                .get(CABIN_BY_ID, cabinId)
                .then()
                .statusCode(OK)
                .body("name", equalTo(name))
                .body("sleeps", equalTo(SLEEPS));
    }

    @Test
    @DisplayName("Reading an unknown cabin is refused with 404")
    void readingAnUnknownCabinIs404() {
        // given a cabin id that does not exist
        // when it is read
        given()
                .when()
                .get(CABIN_BY_ID, UNKNOWN_ID)
                // then it is refused with the contract's error shape
                .then()
                .statusCode(NOT_FOUND)
                .body(matchesJsonSchemaInClasspath(API_ERROR_SCHEMA))
                .body("message", equalTo(UNKNOWN_CABIN));
    }

    @Test
    @DisplayName("Updating an unknown cabin is refused with 404")
    void updatingAnUnknownCabinIs404() {
        // given a cabin id that does not exist, and valid details
        // when it is updated
        given()
                .body(cabinJson(newCabinName(), SLEEPS, NIGHTLY_RATE))
                .when()
                .put(CABIN_BY_ID, UNKNOWN_ID)
                // then it is refused with the contract's error shape
                .then()
                .statusCode(NOT_FOUND)
                .body(matchesJsonSchemaInClasspath(API_ERROR_SCHEMA))
                .body("message", equalTo(UNKNOWN_CABIN));
    }

    @Test
    @DisplayName("Deleting an unknown cabin is refused with 404")
    void deletingAnUnknownCabinIs404() {
        // given a cabin id that does not exist
        // when it is deleted
        given()
                .when()
                .delete(CABIN_BY_ID, UNKNOWN_ID)
                // then it is refused with the contract's error shape
                .then()
                .statusCode(NOT_FOUND)
                .body(matchesJsonSchemaInClasspath(API_ERROR_SCHEMA))
                .body("message", equalTo(UNKNOWN_CABIN));
    }
}