plugins {
    id("minerva-alpha.spring-module")
}

dependencies {
    api(project(":common"))
    implementation(project(":infrastructure:database"))
    implementation(project(":infrastructure:kafka"))
    implementation("org.springframework.boot:spring-boot-starter-restclient")
    implementation("org.springframework.boot:spring-boot-starter-jackson")
    implementation(libs.shedlock.spring)
    implementation("io.micrometer:micrometer-core")
}
