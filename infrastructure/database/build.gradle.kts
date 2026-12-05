plugins {
    id("minerva-alpha.spring-module")
}

dependencies {
    api("org.springframework.boot:spring-boot-starter-data-jpa")
    api("org.springframework.boot:spring-boot-starter-liquibase")
    runtimeOnly("com.mysql:mysql-connector-j")
}
