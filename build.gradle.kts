plugins {
    id("dev.architectury.loom") version "1.11.458"
}

val modId = property("mod.id").toString()
val minecraftVersion = property("vers.mcVersion").toString()

group = property("mod.group").toString()
version = "${property("mod.version")}+$minecraftVersion"

base {
    archivesName.set("$modId-forge")
}

loom {
    silentMojangMappingsLicense()
    mixin {
        defaultRefmapName = "$modId.refmap.json"
    }
    forge {
        mixinConfig("$modId.mixins.json")
    }
    if (stonecutter.current.isActive) {
        runConfigs.all {
            ideConfigGenerated(true)
            runDir("../../run")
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
}

tasks {
    configureEach {
        if (name == "createMinecraftArtifacts") {
            dependsOn("stonecutterGenerate")
        }
    }

    processResources {
        val props = mapOf(
            "id" to project.property("mod.id"),
            "name" to project.property("mod.name"),
            "version" to project.property("mod.version"),
            "authors" to project.property("mod.authors"),
            "description" to project.property("mod.description"),
            "license" to project.property("mod.license")
        )
        inputs.properties(props)
        filesMatching("META-INF/mods.toml") {
            expand(props)
        }
    }

    withType<JavaCompile>().configureEach {
        dependsOn("stonecutterGenerate")
        options.encoding = "UTF-8"
        options.release.set(17)
    }
}

java {
    withSourcesJar()
    toolchain.languageVersion.set(JavaLanguageVersion.of(17))
}