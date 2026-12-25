plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.ksp)
}

android {
    namespace = "app.shengxin.shopping"
    compileSdk = 35
    defaultConfig {
        applicationId = "app.shengxin.shopping"
        minSdk = 29
        targetSdk = 35
        versionCode = 1
        versionName = "0.1"
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
    }
    testOptions {
        unitTests.isIncludeAndroidResources = true
    }
    sourceSets {
        getByName("main") {
            assets.srcDir(layout.buildDirectory.dir("generated/evidenceSeedAssets"))
        }
    }
}

val generatedEvidenceSeedAssetsDir = layout.buildDirectory.dir("generated/evidenceSeedAssets")
val repoEvidenceSeedFile = rootProject.layout.projectDirectory.file("seed/evidence-cards.json").asFile

val generateEvidenceSeedAsset = tasks.register("generateEvidenceSeedAsset") {
    val seedExists = repoEvidenceSeedFile.exists()
    inputs.property("seedExists", seedExists)
    if (seedExists) {
        inputs.file(repoEvidenceSeedFile)
    }
    outputs.dir(generatedEvidenceSeedAssetsDir)
    doLast {
        val outDir = generatedEvidenceSeedAssetsDir.get().asFile
        outDir.mkdirs()
        val target = outDir.resolve("evidence-cards.json")
        if (repoEvidenceSeedFile.exists()) {
            repoEvidenceSeedFile.copyTo(target, overwrite = true)
        } else {
            target.writeText("""{"version":1,"checkedBy":"省心购物整理","cards":[]}""", Charsets.UTF_8)
        }
    }
}

tasks.named("preBuild").configure {
    dependsOn(generateEvidenceSeedAsset)
}

dependencies {
    implementation(project(":core"))
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.compose.foundation)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.room.runtime)
    implementation(libs.androidx.room.ktx)
    implementation(libs.androidx.exifinterface)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.kotlinx.coroutines.play.services)
    implementation(libs.mlkit.text.recognition.chinese)
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation("com.google.code.gson:gson:2.11.0")
    implementation("androidx.security:security-crypto:1.1.0-alpha06")
    ksp(libs.androidx.room.compiler)

    testImplementation(libs.junit)
    testImplementation(kotlin("test-junit"))
    testImplementation(libs.robolectric)
    testImplementation(libs.androidx.test.core)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation("com.squareup.okhttp3:mockwebserver:4.12.0")
}
