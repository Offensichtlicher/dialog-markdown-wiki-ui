plugins {
    java
    id("xyz.jpenilla.run-paper") version "3.0.2"
    id("de.eldoria.plugin-yml.paper") version "0.9.0"
}

group = "me.offensichtlicher"
version = "1.3.0"

repositories {
    mavenCentral()
    maven("https://repo.papermc.io/repository/maven-public/")
    maven("https://repo.extendedclip.com/releases/")
}

dependencies {
    // Ziel ist 26.2.x, nicht 26.3
    compileOnly("io.papermc.paper:paper-api:26.2.build.92-stable")
    compileOnly("me.clip:placeholderapi:2.12.3") // optional, siehe serverDependencies

    testImplementation("io.papermc.paper:paper-api:26.2.build.92-stable")
    testImplementation(platform("org.junit:junit-bom:5.13.4"))
    testImplementation("org.junit.jupiter:junit-jupiter")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
}

tasks.test {
    useJUnitPlatform()
}

java {
    toolchain.languageVersion = JavaLanguageVersion.of(25)
}

paper {
    name = "WikiUI"
    main = "me.offensichtlicher.wikiui.WikiPlugin"
    apiVersion = "1.21"
    authors = listOf("Claude")
    description = "Markdown-Wiki als Dialog mit vertikalen Tabs"
    foliaSupported = false
    serverDependencies {
        register("PlaceholderAPI") {
            required = false
            load = net.minecrell.pluginyml.paper.PaperPluginDescription.RelativeLoadOrder.BEFORE
            joinClasspath = true // ohne sieht ein Paper-Plugin die Klassen anderer Plugins nicht
        }
    }
    permissions {
        register("wiki.reload") {
            description = "Erlaubt /wiki reload"
            default = net.minecrell.pluginyml.bukkit.BukkitPluginDescription.Permission.Default.OP
        }
    }
}

// Das Resource Pack lebt als CraftEngine-Resource "wiki-ui" im Repo und wird vor jedem Start in den Testserver gespiegelt.
val syncWikiPack = tasks.register<Sync>("syncWikiPack") {
    from("src/main/craftengine/wiki-ui")
    into(layout.projectDirectory.dir("run/plugins/CraftEngine/resources/wiki-ui"))
}

tasks.runServer {
    minecraftVersion("26.2")
    pluginJars(files(providers.gradleProperty("craftengineJar")))
    dependsOn(syncWikiPack)
    val properties = layout.projectDirectory.file("run/server.properties").asFile
    doFirst {
        val kept =
            if (properties.exists()) properties.readLines().filterNot { it.startsWith("online-mode=") } else emptyList()
        properties.parentFile.mkdirs()
        properties.writeText((kept + "online-mode=false").joinToString("\n", postfix = "\n"))
    }
}

tasks.withType(xyz.jpenilla.runtask.task.AbstractRun::class).configureEach {
    javaLauncher = javaToolchains.launcherFor {
        vendor = JvmVendorSpec.ADOPTIUM
        languageVersion = JavaLanguageVersion.of(25)
    }
}
