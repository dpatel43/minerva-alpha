plugins {
    id("stockpilot.spring-module")
    `java-test-fixtures`
}

dependencies {
    api(project(":stockpilot-common"))
    implementation(project(":stockpilot-infrastructure:database"))
    implementation(project(":stockpilot-infrastructure:redis"))
    implementation(project(":stockpilot-infrastructure:kafka"))
    implementation("org.springframework.boot:spring-boot-starter-restclient")
    implementation("org.springframework.boot:spring-boot-starter-jdbc")
    implementation(libs.shedlock.spring)
    implementation(libs.shedlock.jdbc)

}
