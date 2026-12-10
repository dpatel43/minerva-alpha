plugins {
    id("minerva-alpha.spring-module")
}

dependencies {
    api(project(":common"))
    implementation(project(":infrastructure:database"))
    implementation("org.springframework.boot:spring-boot-starter-jdbc")
    implementation("org.springframework.boot:spring-boot-starter-jackson")
    implementation(libs.shedlock.spring)
    implementation(libs.anthropic.java)
    implementation("io.micrometer:micrometer-core")
}
