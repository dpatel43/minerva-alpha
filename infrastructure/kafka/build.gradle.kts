plugins {
    id("minerva-alpha.spring-module")
}

dependencies {
    api(project(":common"))
    api("org.springframework.boot:spring-boot-starter-kafka")
}
