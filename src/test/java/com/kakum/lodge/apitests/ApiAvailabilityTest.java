package com.kakum.lodge.apitests;

import io.restassured.http.ContentType;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.hasKey;
import static org.hamcrest.Matchers.startsWith;

@DisplayName("The API is running and publishes its contract")
class ApiAvailabilityTest extends ApiTestBase {

    private static final String OPENAPI_VERSION_PREFIX = "3.";

    @Test
    @DisplayName("GET /v3/api-docs answers 200 with an OpenAPI document that lists v2 bookings")
    void theApiPublishesItsOpenApiContract() {
        given()
                // the API is running at api.base-url
                .when()
                .get(API_DOCS)
                .then()
                .statusCode(OK)
                .contentType(ContentType.JSON)
                .body("openapi", startsWith(OPENAPI_VERSION_PREFIX))
                .body("paths", hasKey(V2_BOOKINGS));
    }
}