plugins {
    id("minerva-alpha.spring-module")
    `java-test-fixtures`
}

dependencies {
    api(project(":common"))
    implementation(project(":infrastructure:database"))
    implementation(project(":infrastructure:redis"))
    implementation(project(":infrastructure:kafka"))
    implementation("org.springframework.boot:spring-boot-starter-restclient")
    implementation("org.springframework.boot:spring-boot-starter-jdbc")
    implementation(libs.shedlock.spring)
    implementation("io.micrometer:micrometer-core")

}
