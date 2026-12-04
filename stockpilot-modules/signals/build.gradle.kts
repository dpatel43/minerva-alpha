plugins {
    id("stockpilot.spring-module")
}

dependencies {
    api(project(":stockpilot-common"))
    implementation(project(":stockpilot-infrastructure:database"))
    implementation(project(":stockpilot-infrastructure:kafka"))
    implementation("org.springframework.boot:spring-boot-starter-jdbc")
    implementation("org.springframework.boot:spring-boot-starter-jackson")
    implementation(libs.shedlock.spring)
}
