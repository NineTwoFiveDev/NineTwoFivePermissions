plugins {
    id("com.gradleup.shadow") version "9.6.1"
    id("xyz.jpenilla.run-paper") version "3.1.0"
}

val minecraftVersion: String by rootProject.extra

/** Root package that every shaded dependency is relocated under, so we never clash with other plugins. */
val relocationBase = "dev.ninetwofive.permissions.libs"

dependencies {
    implementation(project(":api"))

    // Provided by the server at runtime (Paper, Purpur or Folia). Includes Adventure and MiniMessage.
    compileOnly("io.papermc.paper:paper-api:$minecraftVersion-R0.1-SNAPSHOT")
    compileOnly("org.jetbrains:annotations:26.0.2")
    compileOnly("me.clip:placeholderapi:2.11.6")

    // Shaded and relocated. The SQLite and MySQL JDBC drivers are bundled by Paper, so they are not shaded.
    implementation("com.zaxxer:HikariCP:6.3.0") {
        // Paper already ships SLF4J; bundling a second copy breaks logging bindings.
        exclude(group = "org.slf4j")
    }

    testImplementation("io.papermc.paper:paper-api:$minecraftVersion-R0.1-SNAPSHOT")
    testImplementation(platform("org.junit:junit-bom:5.13.4"))
    testImplementation("org.junit.jupiter:junit-jupiter")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
    testRuntimeOnly("org.xerial:sqlite-jdbc:3.47.1.0")
}

tasks {
    processResources {
        val props = mapOf("version" to project.version.toString())
        inputs.properties(props)
        filteringCharset = Charsets.UTF_8.name()
        filesMatching("plugin.yml") {
            expand(props)
        }
    }

    jar {
        // The thin jar is never deployed; mark it so it is not confused with the shaded plugin jar.
        archiveClassifier.set("thin")
    }

    shadowJar {
        archiveClassifier.set("")
        archiveFileName.set("NineTwoFivePermissions-${project.version}.jar")
        relocate("com.zaxxer.hikari", "$relocationBase.hikari")
        mergeServiceFiles()
        exclude("org/jetbrains/annotations/**")
        exclude("META-INF/*.SF", "META-INF/*.DSA", "META-INF/*.RSA", "META-INF/maven/**")
    }

    assemble {
        dependsOn(shadowJar)
    }

    runServer {
        minecraftVersion(minecraftVersion)
        jvmArgs("-Xms256M", "-Xmx1G")
    }
}
