plugins {
    alias(libs.plugins.kotlin.jvm)
}

kotlin {
    jvmToolchain(21)
    compilerOptions.jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
}

java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}

dependencies {
    testImplementation(kotlin("test-junit"))
}

// 仅供本机评估使用，不进入 core 和 APK 的依赖。
val evaluation by sourceSets.creating
kotlin.sourceSets.named("evaluation") { kotlin.srcDir("tools") }
dependencies {
    add(evaluation.implementationConfigurationName, sourceSets.main.get().output)
    add(evaluation.implementationConfigurationName, "com.google.code.gson:gson:2.11.0")
}
tasks.register<JavaExec>("q3Eval") {
    classpath = evaluation.runtimeClasspath
    mainClass.set("Q3EvalKt")
    args(providers.gradleProperty("q3Dir").getOrElse(""))
    providers.gradleProperty("mlkitDir").orNull?.let {
        args(it, providers.gradleProperty("newLabels").get())
    }
}
