plugins {
    `java-library`
    `maven-publish`
}

val minecraftVersion: String by rootProject.extra

java {
    withJavadocJar()
}

dependencies {
    compileOnly("io.papermc.paper:paper-api:$minecraftVersion-R0.1-SNAPSHOT")
    compileOnlyApi("org.jetbrains:annotations:26.0.2")
}

tasks.jar {
    archiveBaseName.set("NineTwoFivePermissions-API")
}

// `./gradlew :api:publishToMavenLocal` lets other plugins depend on dev.ninetwofive:ninetwofivepermissions-api.
publishing {
    publications {
        create<MavenPublication>("api") {
            artifactId = "ninetwofivepermissions-api"
            from(components["java"])
        }
    }
}
