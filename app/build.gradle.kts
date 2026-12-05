import java.util.Base64

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
}
android {
    namespace = "com.afterglow.recordroom"
    compileSdk = 37
    defaultConfig {
        applicationId = "com.afterglow.recordroom"
        minSdk = 26
        targetSdk = 35
        versionCode = 1
        versionName = "0.1.0"
    }
    buildFeatures { compose = true; buildConfig = true }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

}
kotlin {
    compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) }
}
dependencies {
    implementation("com.github.MetrolistGroup.innertubex:innertubex:v0.13.2")
    implementation(libs.ktor.client.okhttp)
    implementation(libs.ktor.client.content.negotiation)
    implementation(libs.ktor.serialization.json)
    implementation(platform("androidx.compose:compose-bom:2024.12.01"))
    implementation("androidx.activity:activity-compose:1.10.0")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-graphics")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.animation:animation")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.7")
    implementation("androidx.media3:media3-exoplayer:1.5.1")
    implementation("androidx.media3:media3-exoplayer-hls:1.5.1")
    implementation("androidx.media3:media3-session:1.5.1")
    implementation("androidx.palette:palette-ktx:1.0.0")
    implementation("org.brotli:dec:0.1.2")
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20240303")
}

// Decode the exact six original artwork images from the untouched design demo.
// This is a build-time asset conversion only; the Android app never runs HTML.
val generatedArtwork = layout.buildDirectory.dir("generated/afterglowArtwork")
val prototypeHtml = rootProject.layout.projectDirectory.file("html-demos/Afterglow-Album-Handoff.html")
val extractPrototypeArtwork by tasks.registering {
    inputs.file(prototypeHtml)
    outputs.dir(generatedArtwork)
    doLast {
        val source = prototypeHtml.asFile.readText()
        val block = Regex("""const embeddedArtwork = \[(.*?)\];""", RegexOption.DOT_MATCHES_ALL)
            .find(source)?.groupValues?.get(1) ?: error("Embedded artwork not found in prototype")
        val images = Regex("""data:image/png;base64,([A-Za-z0-9+/=]+)""").findAll(block).toList()
        val names = listOf("slow_burn","soft_focus","blue_hour","golden","gravity","city_lights")
        require(images.size == names.size) { "Expected six prototype covers, got ${images.size}" }
        val drawable = generatedArtwork.get().dir("drawable-nodpi").asFile.apply { mkdirs() }
        names.zip(images).forEach { (name, image) ->
            drawable.resolve("$name.png").writeBytes(Base64.getDecoder().decode(image.groupValues[1]))
        }
    }
}
android.sourceSets.getByName("main").res.srcDir(generatedArtwork.get().asFile)
tasks.named("preBuild").configure { dependsOn(extractPrototypeArtwork) }
