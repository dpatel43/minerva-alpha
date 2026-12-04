plugins {
    id("stockpilot.spring-module")
    alias(libs.plugins.spring.boot)
}

dependencies {
    implementation(project(":stockpilot-api"))
    implementation(project(":stockpilot-infrastructure:database"))
    implementation(project(":stockpilot-infrastructure:redis"))
    implementation("org.springframework.boot:spring-boot-starter-actuator")

    developmentOnly(platform(libs.spring.boot.dependencies))
    developmentOnly("org.springframework.boot:spring-boot-docker-compose")

    testImplementation(testFixtures(project(":stockpilot-modules:authentication")))
    testImplementation("org.springframework.boot:spring-boot-starter-webmvc-test")
    testImplementation("org.springframework.boot:spring-boot-starter-security-test")
    testImplementation("org.springframework.boot:spring-boot-testcontainers")
    testImplementation("org.testcontainers:testcontainers-junit-jupiter")
    testImplementation("org.testcontainers:testcontainers-mysql")
}

// The app is the only project that produces a runnable jar.
tasks.named<Jar>("jar") {
    enabled = false
}

// Run from the repository root so the dev profile finds docker-compose.yml.
tasks.named<org.springframework.boot.gradle.tasks.run.BootRun>("bootRun") {
    workingDir = rootDir
}
