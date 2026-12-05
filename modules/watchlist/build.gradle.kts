plugins {
    id("minerva-alpha.spring-module")
}

dependencies {
    api(project(":common"))
    implementation(project(":infrastructure:database"))
}
