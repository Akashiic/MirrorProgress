plugins {
    java
}

group = "com.akashic"
version = providers.gradleProperty("pluginVersion").getOrElse("1.6.2")

repositories {
    mavenCentral()
}

dependencies {
    /*
     * The Bukkit API exactly as the production Crucible ships it (1.7.10-staging-67b53034), the same jar
     * HoshiekyBlock compiles against. Everything below net.minecraft / CraftBukkit is reached by reflection
     * (see nms/Nms.java), so nothing server-internal is needed at compile time.
     */
    compileOnly(files("libs/crucible-api-1.7.10-staging-67b53034.jar"))
    // The Forge 1.7.10 channel pipeline uses the Netty API bundled with the Minecraft server.
    compileOnly("io.netty:netty-all:4.0.10.Final")
    compileOnly("org.yaml:snakeyaml:1.9")

    testImplementation(files("libs/crucible-api-1.7.10-staging-67b53034.jar"))
    testImplementation("com.google.guava:guava:20.0")
    testImplementation("org.yaml:snakeyaml:1.9")
    testImplementation("commons-lang:commons-lang:2.6")
    testImplementation(platform("org.junit:junit-bom:5.11.4"))
    testImplementation("org.junit.jupiter:junit-jupiter")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
}

java {
    toolchain.languageVersion.set(JavaLanguageVersion.of(21))
}

tasks.withType<JavaCompile>().configureEach {
    // The production Crucible runs Java 21 (HoshiekyBlock already ships Java 21 bytecode there).
    options.release.set(21)
    options.encoding = "UTF-8"
    options.compilerArgs.addAll(listOf("-Xlint:all", "-Xlint:-processing", "-Werror"))
}

tasks.processResources {
    val props = mapOf("version" to project.version)
    inputs.properties(props)
    filteringCharset = "UTF-8"
    filesMatching("plugin.yml") { expand(props) }
}

tasks.jar {
    archiveBaseName.set("MirrorProgress")
    manifest {
        attributes(
            "Implementation-Title" to "MirrorProgress",
            "Implementation-Version" to project.version,
        )
    }
}

tasks.test {
    useJUnitPlatform()
    testLogging {
        events("failed")
        exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL
    }
}
