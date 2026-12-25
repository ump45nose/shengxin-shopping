plugins {
    alias(libs.plugins.kotlin.jvm)
    kotlin("plugin.serialization") version "2.0.21"
    application
}

kotlin { jvmToolchain(21) }
application { mainClass.set("app.shengxin.server.ServerKt") }

dependencies {
    implementation(project(":core"))
    val ktor = "3.0.3"
    implementation("io.ktor:ktor-server-cio:$ktor")
    implementation("io.ktor:ktor-server-websockets:$ktor")
    implementation("io.ktor:ktor-server-status-pages:$ktor")
    implementation("io.ktor:ktor-server-content-negotiation:$ktor")
    implementation("io.ktor:ktor-serialization-kotlinx-json:$ktor")
    implementation("org.xerial:sqlite-jdbc:3.49.1.0")
    implementation("at.favre.lib:bcrypt:0.10.2")
    runtimeOnly("org.slf4j:slf4j-simple:2.0.17")

    testImplementation(kotlin("test-junit"))
    testImplementation("io.ktor:ktor-server-test-host:$ktor")
    testImplementation("io.ktor:ktor-client-websockets:$ktor")
}

tasks.test {
    inputs.files(rootProject.fileTree("seed") { include("evidence-cards.json") })
    testLogging { events("passed", "skipped", "failed") }
}
