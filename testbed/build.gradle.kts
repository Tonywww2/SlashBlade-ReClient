plugins {
    id("dev.architectury.loom") version "1.11.458"
}

// Test harness for SlashBlade input behaviour. Never shipped: it is not part of the ReClient jar.
val minecraftVersion = property("vers.mcVersion").toString()
val reclientJar = providers.gradleProperty("reclientJar").orNull

group = "com.tonywww.reclient_testbed"
version = property("mod.version").toString()

base {
    archivesName.set("reclient-testbed")
}

loom {
    silentMojangMappingsLicense()
    mixin {
        defaultRefmapName = "reclient_testbed.refmap.json"
    }
    forge {
        mixinConfig("reclient_testbed.mixins.json")
    }
    runs {
        named("client") {
            runDir("run/client")
            vmArg("-Xmx1536M")
        }
        named("server") {
            runDir("run/server")
            vmArg("-Xmx1G")
        }
    }
}

repositories {
    mavenCentral()
    maven("https://maven.minecraftforge.net/")
    maven("https://api.modrinth.com/maven")
}

dependencies {
    minecraft("com.mojang:minecraft:$minecraftVersion")
    mappings(loom.officialMojangMappings())
    forge("net.minecraftforge:forge:$minecraftVersion-${property("vers.deps.fml")}")
    modImplementation("maven.modrinth:slashblade-resharped:${property("deps.slashblade")}")
    // Optional: the mod under test. -PreclientJar=<path> adds a ReClient jar to both sides.
    reclientJar?.let { modImplementation(files(it)) }
    // Optional: more mods, separated by commas.
    providers.gradleProperty("extraMods").orNull?.split(",")?.forEach { modImplementation(files(it)) }
    // Plain libraries those mods bring along inside their jar, which a development environment does not unpack.
    providers.gradleProperty("extraLibs").orNull?.split(",")?.forEach { "forgeRuntimeLibrary"(files(it)) }
}

// Game tests that talk to ReClient directly only exist when it is there.
if (reclientJar != null) {
    sourceSets.main {
        java.srcDir("src/reclient/java")
        resources.srcDir("src/reclient/resources")
    }
}

tasks.withType<JavaCompile>().configureEach {
    options.encoding = "UTF-8"
    options.release.set(17)
}

java {
    toolchain.languageVersion.set(JavaLanguageVersion.of(17))
}

// Writes plain java command lines so the matrix can be run without a Gradle process per game.
tasks.register("writeLaunchFiles") {
    dependsOn("classes", "processResources", "configureLaunch")
    val out = layout.buildDirectory.dir("launch")
    outputs.upToDateWhen { false }
    doLast {
        listOf("runClient", "runServer").forEach { name ->
            val task = tasks.getByName<JavaExec>(name)
            val dir = out.get().asFile.apply { mkdirs() }
            val lines = mutableListOf<String>()
            fun q(s: String) = "\"" + s.replace("\\", "\\\\").replace("\"", "\\\"") + "\""
            // Java does not expand an @file inside another @file, so inline the ones Loom adds.
            task.allJvmArgs.forEach { arg ->
                if (arg.startsWith("@")) lines += File(arg.substring(1)).readLines() else lines += q(arg)
            }
            lines += "-cp"
            lines += q(task.classpath.asPath)
            lines += q(task.mainClass.get())
            task.args.orEmpty().forEach { lines += q(it) }
            dir.resolve("$name.args").writeText(lines.joinToString("\n"))
            // Forge groups the class and resource directories of a mod through this variable.
            val main = sourceSets.main.get().output
            val roots = listOfNotNull(main.resourcesDir) + main.classesDirs.files
            dir.resolve("$name.env").writeText("MOD_CLASSES=" + roots.joinToString(File.pathSeparator) { "main%%" + it.absolutePath })
            dir.resolve("java.path").writeText(task.javaLauncher.get().executablePath.asFile.absolutePath)
        }
    }
}
