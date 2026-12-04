plugins {
    id("stockpilot.spring-module")
}

dependencies {
    api(project(":stockpilot-common"))
    implementation(project(":stockpilot-infrastructure:database"))
}
