plugins {
    // Applies the correct Loom variant for the Minecraft version of this node.
    id("dev.kikugie.loom-back-compat")
}

version = "${sc.properties["mod.version"]}+${sc.current.version}"
group = sc.properties["mod.group"]
base.archivesName = sc.properties["mod.id"]

val requiredJava: JavaVersion = when {
    sc.current.parsed >= "26.1" -> JavaVersion.VERSION_25
    else -> JavaVersion.VERSION_21
}

// The portal mod (RenderingPortalMod) is an OPTIONAL dependency: compile against its jar, and load it in the dev client so the
// two can be tried together. At runtime the race mod works without it (the portal layer only switches itself on when it is loaded).
// Which jar: -PportalJarDir=<dir with renderingportalmod-*+<mc version>.jar>, or the env var RENDERINGPORTAL_JAR_DIR, or (default) the
// jar in `libs/portal/` (ignored by git; copy the portal mod's per-version jars there), then a sibling checkout (`../DriveThroughPortals` or `../RenderingPortalMod`). No absolute path is written in this file.
// Why a jar and not a maven coordinate: the portal mod is not on a maven repository.
val portalJar: File = run {
    val ver = sc.current.version
    val dirs = listOfNotNull(
        providers.gradleProperty("portalJarDir").orNull,
        providers.environmentVariable("RENDERINGPORTAL_JAR_DIR").orNull,
    ).map { file(it) } + listOf(rootProject.file("libs/portal"), rootProject.file("../DriveThroughPortals/versions/$ver/build/libs"), rootProject.file("../RenderingPortalMod/versions/$ver/build/libs"))
    val found = dirs.flatMap { d ->
        d.listFiles { f -> f.name.startsWith("renderingportalmod-") && f.name.endsWith("+$ver.jar") }?.toList() ?: emptyList()
    }.maxByOrNull { it.lastModified() }
    found ?: throw GradleException("RenderingPortalMod jar for $ver not found. Build it, or pass -PportalJarDir=<dir> (searched: $dirs)")
}

dependencies {
    minecraft("com.mojang:minecraft:${sc.current.version}")
    // Mojang names on obfuscated versions (1.21.11); no-op on 26.1+ (already unobfuscated).
    loomx.applyMojangMappings()

    // mod* configurations work on both Loom variants (aliased on 26.1+).
    modImplementation("net.fabricmc:fabric-loader:${sc.properties["deps.fabric_loader"]}")
    modImplementation("net.fabricmc.fabric-api:fabric-api:${sc.properties["deps.fabric_api"]}")

    modCompileOnly(files(portalJar))
    if (providers.gradleProperty("withPortal").orNull != "false") modLocalRuntime(files(portalJar))

    testImplementation("org.junit.jupiter:junit-jupiter:${sc.properties["deps.junit"]}")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
}

loom {
    // main = common + server, client = client-only code. Both belong to the one mod.
    splitEnvironmentSourceSets()
    mods {
        register(sc.properties["mod.id"]) {
            sourceSet(sourceSets["main"])
            sourceSet(sourceSets["client"])
        }
    }

    runConfigs.all {
        runDirectory = rootProject.file("run/${sc.current.version}")
        // Development helpers: -Pquickplay=<world folder name> opens that save at once, -Pwidth/-Pheight set the window size.
        providers.gradleProperty("quickplay").orNull?.let { programArgs("--quickPlaySingleplayer", it) }
        // the server of 26.x rejects --width/--height (and --quickPlay), so these go to the client runs only
        if (environment == "client") {
            // -Pjoin=<host:port> goes to a server at once
            providers.gradleProperty("join").orNull?.let { programArgs("--quickPlayMultiplayer", it) }
            programArgs("--width", providers.gradleProperty("width").orNull ?: "1280", "--height", providers.gradleProperty("height").orNull ?: "720")
        }
    }
}

java {
    withSourcesJar()
    targetCompatibility = requiredJava
    sourceCompatibility = requiredJava

    toolchain {
        languageVersion = JavaLanguageVersion.of(requiredJava.majorVersion)
    }
}

tasks {
    processResources {
        val props = mapOf(
            "id" to sc.properties["mod.id"],
            "name" to sc.properties["mod.name"],
            "version" to sc.properties["mod.version"],
            "minecraft" to sc.properties["mod.mc_compat"],
            "loader" to Regex("\\d+\\.\\d+").find(sc.properties["deps.fabric_loader"])!!.value,
            "java" to requiredJava.majorVersion,
        )
        props.forEach { (k, v) -> inputs.property(k, v) }
        filesMatching("fabric.mod.json") { expand(props) }
    }

    test {
        useJUnitPlatform()
    }

    withType<Jar> {
        val id = sc.properties["mod.id"]
        inputs.property("mod_id", id)
        from(rootProject.file("LICENSE")) { rename { "${it}_$id" } }
    }

    register<Copy>("buildAndCollect") {
        group = "build"
        description = "Builds the mod jar and copies it to `build/libs/{mod version}/` in the root project."
        inputs.property("version", sc.properties["mod.version"])
        from(loomx.modJar.flatMap { it.archiveFile }, loomx.modSourcesJar.flatMap { it.archiveFile })
        into(rootProject.layout.buildDirectory.file("libs/${sc.properties["mod.version"]}"))
    }
}
