package com.kakum.lodge.apitests.support;

import io.qameta.allure.restassured.AllureRestAssured;
import io.restassured.RestAssured;
import io.restassured.builder.RequestSpecBuilder;
import io.restassured.http.ContentType;
import org.junit.jupiter.api.BeforeAll;

public abstract class ApiTestBase {
    private static final String BASE_URL_PROPERTY = "api.base-url";
    private static final String DEFAULT_BASE_URL = "http://localhost:8080";

    @BeforeAll
    static void pointRestAssuredAtTheApi() {
        RestAssured.baseURI = System.getProperty(BASE_URL_PROPERTY, DEFAULT_BASE_URL);
        RestAssured.requestSpecification = new RequestSpecBuilder()
                .setContentType(ContentType.JSON)
                .setAccept(ContentType.JSON)
                .addFilter(new AllureRestAssured())
                .build();
        RestAssured.enableLoggingOfRequestAndResponseIfValidationFails();
    }
}
