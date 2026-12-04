plugins {
    id("stockpilot.spring-module")
    `java-test-fixtures`
}

dependencies {
    api(project(":stockpilot-common"))
    implementation(project(":stockpilot-infrastructure:database"))
    // JwtDecoder/JwtEncoder (Nimbus) for verifying Google/Apple tokens and issuing our own.
    api("org.springframework.security:spring-security-oauth2-jose")
    api("org.springframework.security:spring-security-oauth2-resource-server")

    // Test fixtures: fake Google/Apple identity provider (local JWKS server + token minting).
    testFixturesApi("com.nimbusds:nimbus-jose-jwt")
}
