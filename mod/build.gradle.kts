plugins {
    id("net.fabricmc.fabric-loom")
}

val mcVersion = stonecutter.current.version
version = "${property("mod_version")}+mc$mcVersion"
group = property("maven_group") as String
base.archivesName.set(property("mod_id") as String)

repositories {
    maven("https://maven.fabricmc.net/")
    mavenCentral()
}

loom {
    splitEnvironmentSourceSets()
    mods {
        create("kotobacraft") {
            sourceSet(sourceSets["main"])
            sourceSet(sourceSets["client"])
        }
    }
}

dependencies {
    minecraft("com.mojang:minecraft:${property("minecraft_version")}")
    implementation("net.fabricmc:fabric-loader:${property("loader_version")}")
    implementation("net.fabricmc.fabric-api:fabric-api:${property("fabric_api_version")}")

    testImplementation(platform("org.junit:junit-bom:5.11.4"))
    testImplementation("org.junit.jupiter:junit-jupiter")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
}

java {
    toolchain.languageVersion.set(JavaLanguageVersion.of(25))
    withSourcesJar()
}

tasks.withType<JavaCompile>().configureEach {
    options.encoding = "UTF-8"
    options.release.set(25)
}

// Canonical project root (…/kotoba-craft): mod/ is the Stonecutter root project.
val projectRoot = rootProject.projectDir.parentFile
val canonicalLexicon = File(projectRoot, "data/lexicon_ja_en.json")

tasks.test {
    useJUnitPlatform()
    systemProperty("kotobacraft.projectRoot", projectRoot.absolutePath)
    // Live sidecar round trip only runs with KOTOBA_LIVE_E2E=1 (see LiveSpeechTest).
    inputs.property("liveE2E", providers.environmentVariable("KOTOBA_LIVE_E2E").orElse("0"))
    testLogging { events("failed", "skipped"); showStandardStreams = System.getenv("KOTOBA_LIVE_E2E") == "1" }
}

tasks.processResources {
    val props = mapOf(
        "version" to project.version,
        "minecraft_range" to project.property("minecraft_range"),
        "loader_version" to project.property("loader_version"),
    )
    inputs.properties(props)
    filesMatching("fabric.mod.json") { expand(props) }
    // Always ship the canonical ../data lexicon (the copy under src/ is only a fallback seed), so each
    // jar is self-contained and can never drift from the speech engine's lexicon.
    if (canonicalLexicon.isFile) {
        inputs.file(canonicalLexicon)
        exclude("assets/kotobacraft/data/lexicon_ja_en.json")
        from(canonicalLexicon) { into("assets/kotobacraft/data") }
    }
}
