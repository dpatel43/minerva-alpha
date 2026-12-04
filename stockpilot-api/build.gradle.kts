plugins {
    id("stockpilot.spring-module")
}

dependencies {
    api(project(":stockpilot-modules:authentication"))
    api(project(":stockpilot-modules:subscription"))
    api(project(":stockpilot-modules:marketdata"))
    api(project(":stockpilot-modules:watchlist"))
    api(project(":stockpilot-modules:signals"))
    implementation(project(":stockpilot-infrastructure:redis"))

    api("org.springframework.boot:spring-boot-starter-webmvc")
    api("org.springframework.boot:spring-boot-starter-security")
    api("org.springframework.boot:spring-boot-starter-security-oauth2-resource-server")
    api("org.springframework.boot:spring-boot-starter-validation")
    implementation(libs.springdoc.webmvc.ui)
}
