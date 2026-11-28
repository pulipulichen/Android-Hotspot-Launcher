plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

val signingValues = listOf(
    "HOTSPOT_SIGNING_STORE_FILE",
    "HOTSPOT_SIGNING_STORE_PASSWORD",
    "HOTSPOT_SIGNING_KEY_ALIAS",
    "HOTSPOT_SIGNING_KEY_PASSWORD"
).associateWith { providers.environmentVariable(it).orNull }

android {
    namespace = "info.pulipuli.app.hotspotlauncher"
    compileSdk = 36
    buildToolsVersion = "36.0.0"

    defaultConfig {
        applicationId = "info.pulipuli.app.hotspotlauncher"
        minSdk = 30
        targetSdk = 36
        versionCode = 1
        versionName = "0.1.0"
        resourceConfigurations += listOf("en", "zh-rTW", "zh-rCN", "ja")
    }

    if (signingValues.values.all { !it.isNullOrBlank() }) {
        signingConfigs {
            create("distribution") {
                storeFile = file(signingValues.getValue("HOTSPOT_SIGNING_STORE_FILE")!!)
                storePassword = signingValues.getValue("HOTSPOT_SIGNING_STORE_PASSWORD")
                keyAlias = signingValues.getValue("HOTSPOT_SIGNING_KEY_ALIAS")
                keyPassword = signingValues.getValue("HOTSPOT_SIGNING_KEY_PASSWORD")
            }
        }
        buildTypes.getByName("release").signingConfig = signingConfigs.getByName("distribution")
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

abstract class PrepareLauncherArtwork : DefaultTask() {
    @get:InputFile
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val artwork: RegularFileProperty

    @get:OutputDirectory
    abstract val resources: DirectoryProperty

    @TaskAction
    fun copyArtwork() {
        val target = resources.file("drawable-nodpi/hotspot_art.png").get().asFile
        target.parentFile.mkdirs()
        artwork.get().asFile.copyTo(target, overwrite = true)
    }
}

val prepareLauncherArtwork = tasks.register<PrepareLauncherArtwork>("prepareLauncherArtwork") {
    artwork.set(rootProject.layout.projectDirectory.file("assets/icon.png"))
    resources.set(layout.buildDirectory.dir("generated/res/launcherArtwork"))
}

androidComponents {
    onVariants { variant ->
        variant.sources.res?.addGeneratedSourceDirectory(prepareLauncherArtwork, PrepareLauncherArtwork::resources)
    }
}

kotlin {
    compilerOptions.jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
}

dependencies {
    implementation("androidx.activity:activity-compose:1.10.1")
    implementation("androidx.appcompat:appcompat:1.7.1")
    implementation(platform("androidx.compose:compose-bom:2025.06.00"))
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-core")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.9.1")
    implementation("dev.rikka.shizuku:api:13.1.5")
    implementation("dev.rikka.shizuku:provider:13.1.5")
    implementation("org.lsposed.hiddenapibypass:hiddenapibypass:6.1")
    testImplementation("junit:junit:4.13.2")
}

tasks.register<Exec>("checkTranslations") {
    workingDir(rootProject.projectDir)
    commandLine("python3", "scripts/check_translations.py")
}

tasks.named("check") {
    dependsOn("checkTranslations")
}
