// Conventions for a library module that uses Spring (no bootJar).
plugins {
    id("minerva-alpha.java-conventions")
}

val libs = the<VersionCatalogsExtension>().named("libs")
val springBootBom = libs.findLibrary("spring-boot-dependencies").get()

dependencies {
    "api"(platform(springBootBom))
    "annotationProcessor"(platform(springBootBom))
    "testImplementation"(platform(springBootBom))

    "testImplementation"("org.springframework.boot:spring-boot-starter-test")
    "testRuntimeOnly"("org.junit.platform:junit-platform-launcher")
}

pluginManager.withPlugin("java-test-fixtures") {
    dependencies {
        "testFixturesApi"(platform(springBootBom))
    }
}
