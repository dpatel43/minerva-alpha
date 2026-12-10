plugins {
    id("minerva-alpha.spring-module")
}

dependencies {
    api(project(":modules:authentication"))
    api(project(":modules:subscription"))
    api(project(":modules:marketdata"))
    api(project(":modules:watchlist"))
    api(project(":modules:signals"))
    api(project(":modules:alerts"))
    api(project(":modules:ai"))
    implementation(project(":infrastructure:redis"))

    api("org.springframework.boot:spring-boot-starter-webmvc")
    api("org.springframework.boot:spring-boot-starter-security")
    api("org.springframework.boot:spring-boot-starter-security-oauth2-resource-server")
    api("org.springframework.boot:spring-boot-starter-validation")
    implementation(libs.springdoc.webmvc.ui)
}
