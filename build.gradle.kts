plugins {
    java
    id("xyz.jpenilla.run-paper") version "3.0.2"
    id("de.eldoria.plugin-yml.paper") version "0.9.0"
}

group = "me.offensichtlicher"
version = "1.0.0"

repositories {
    mavenCentral()
    maven("https://repo.papermc.io/repository/maven-public/")
}

dependencies {
    // Ziel ist 26.2.x, nicht 26.3
    compileOnly("io.papermc.paper:paper-api:26.2.build.92-stable")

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
    main = "net.totorix.wikiui.WikiPlugin"
    apiVersion = "1.21"
    authors = listOf("Claude")
    description = "Markdown-Wiki als Dialog mit vertikalen Tabs"
    foliaSupported = false
}

// Das Resource Pack lebt als CraftEngine-Resource "wiki-ui" im Repo und wird vor jedem Start in den Testserver gespiegelt.
val syncWikiPack by tasks.registering(Sync::class) {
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
