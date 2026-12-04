plugins {
    id("stockpilot.spring-module")
}

dependencies {
    api(project(":stockpilot-common"))
    api("org.springframework.boot:spring-boot-starter-kafka")
}
