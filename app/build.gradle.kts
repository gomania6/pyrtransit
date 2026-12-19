import groovy.json.JsonOutput
import groovy.json.JsonSlurper
import java.io.File
import java.util.Properties
import java.util.zip.ZipFile
import javax.xml.parsers.DocumentBuilderFactory

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.ksp)
    alias(libs.plugins.wire)
}

android {
    namespace = "pl.poznan.pyrtransit"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.gomania.pyrtransit"
        minSdk = 26
        targetSdk = 36
        versionCode = 54
        versionName = "1.0.53.191226"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        resourceConfigurations += listOf("ru", "uk", "pl", "en", "de")
    }

    signingConfigs {
        create("release") {
            val propsFile = rootProject.file("keystore.properties")
            val props = Properties()
            if (propsFile.exists()) {
                propsFile.inputStream().use { props.load(it) }
            }
            val ksPath = System.getenv("KEYSTORE_PATH") ?: props.getProperty("storeFile")
            val ksPass = System.getenv("KEYSTORE_PASSWORD") ?: props.getProperty("storePassword")
            val kAlias = System.getenv("KEY_ALIAS") ?: props.getProperty("keyAlias")
            val kPass = System.getenv("KEY_PASSWORD") ?: props.getProperty("keyPassword")
            if (!ksPath.isNullOrBlank() && !ksPass.isNullOrBlank() && !kAlias.isNullOrBlank() && !kPass.isNullOrBlank()) {
                storeFile = rootProject.file(ksPath)
                storePassword = ksPass
                keyAlias = kAlias
                keyPassword = kPass
            }
        }
    }

    buildTypes {
        debug {
            buildConfigField("boolean", "ENABLE_PUBLIC_DEMO_OSRM", "true")
            buildConfigField("boolean", "ENABLE_PUBLIC_DEMO_PHOTON", "true")
        }
        release {
            buildConfigField("boolean", "ENABLE_PUBLIC_DEMO_OSRM", "false")
            buildConfigField("boolean", "ENABLE_PUBLIC_DEMO_PHOTON", "false")
            isMinifyEnabled = true
            isShrinkResources = true
            val releaseSigning = signingConfigs.getByName("release")
            signingConfig = if (releaseSigning.storeFile?.exists() == true) {
                releaseSigning
            } else {
                signingConfigs.getByName("debug")
            }
            ndk {
                abiFilters += listOf("arm64-v8a", "armeabi-v7a")
            }
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    packaging {
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
            excludes += "/META-INF/LICENSE*"
            excludes += "/META-INF/NOTICE*"
            excludes += "DebugProbesKt.bin"
        }
    }
}

wire {
    kotlin {
        android = false
    }
}

ksp {
    arg("room.schemaLocation", "$projectDir/schemas")
    arg("room.incremental", "true")
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.activity.compose)

    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.ui)
    implementation(libs.androidx.ui.graphics)
    implementation(libs.androidx.ui.tooling.preview)
    implementation(libs.androidx.material3)
    implementation(libs.androidx.material.icons.extended)
    implementation(libs.androidx.navigation.compose)
    debugImplementation(libs.androidx.ui.tooling)

    implementation(libs.androidx.room.runtime)
    implementation(libs.androidx.room.ktx)
    ksp(libs.androidx.room.compiler)

    implementation(libs.androidx.datastore.preferences)
    implementation(libs.androidx.work.runtime.ktx)

    implementation(libs.koin.android)
    implementation(libs.koin.androidx.compose)
    implementation(libs.koin.androidx.workmanager)

    implementation(libs.okhttp)
    implementation(libs.wire.runtime)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.kotlinx.coroutines.play.services)

    implementation(libs.play.services.location)
    implementation(libs.maplibre.android.sdk)

    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
}

/**
 * Repeatable third-party license inventory generator from the resolved `releaseRuntimeClasspath`.
 * Inspects every packaged JAR and AAR (including MapLibre Native Android SDK and any bundled
 * LICENSE/NOTICE/THIRD_PARTY files and native `.so` entries) without touching `packaging.resources.excludes`.
 *
 * Run on a build machine with JDK 17/21 + Android SDK:
 *   ./gradlew :app:generateThirdPartyLicenses
 *   ./gradlew :app:verifyThirdPartyLicenses
 */
val supplementalLicenses = mapOf(
    "org.maplibre.gl:android-sdk:11.13.5" to listOf(
        "maplibre-native-11.13.5.txt", "maplibre-android-11.13.5.txt", "maplibre-core-11.13.5.txt"
    ),
    "org.maplibre.gl:maplibre-android-gestures:0.0.4" to listOf("maplibre-gestures-0.0.4.txt"),
    "com.google.code.gson:gson:2.10.1" to listOf("Apache-2.0.txt"),
    "com.google.guava:listenablefuture:1.0" to listOf("Apache-2.0.txt"),
    "org.jetbrains:annotations:23.0.0" to listOf("Apache-2.0.txt")
)

fun supplementalNotices(coord: String) = supplementalLicenses[coord].orEmpty().map { name ->
    mapOf("path" to "licenses/$name", "text" to rootProject.file("licenses/$name").readText().trim())
}

tasks.register("generateThirdPartyLicenses") {
    group = "verification"
    description = "Generates app/src/main/assets/licenses/third_party_licenses.json from resolved releaseRuntimeClasspath."
    doLast {
        val outFile = file("src/main/assets/licenses/third_party_licenses.json")
        outFile.parentFile.mkdirs()

        val releaseConfig = configurations.getByName("releaseRuntimeClasspath")
        val resolvedArtifacts = releaseConfig.incoming.artifactView { }.artifacts.artifacts

        fun readZipNoticeEntries(file: File): Pair<List<Map<String, String>>, List<String>> {
            val notices = mutableListOf<Map<String, String>>()
            val nativeLibs = mutableSetOf<String>()
            if (!file.isFile || (!file.name.endsWith(".jar") && !file.name.endsWith(".aar"))) {
                return notices to emptyList()
            }
            ZipFile(file).use { zip ->
                val entries = zip.entries()
                while (entries.hasMoreElements()) {
                    val entry = entries.nextElement()
                    if (entry.isDirectory) continue
                    val name = entry.name
                    val upper = name.uppercase()
                    if (name.startsWith("jni/") && name.endsWith(".so")) {
                        nativeLibs += name.substringAfterLast('/')
                    } else if (
                        upper.contains("LICENSE") ||
                        upper.contains("NOTICE") ||
                        upper.contains("THIRD_PARTY") ||
                        upper.contains("COPYING")
                    ) {
                        if (!upper.endsWith(".CLASS") && !upper.endsWith(".RSA") && !upper.endsWith(".SF")) {
                            val text = zip.getInputStream(entry).bufferedReader(Charsets.UTF_8).use { it.readText() }.trim()
                            if (text.isNotEmpty()) {
                                notices += mapOf("path" to name, "text" to text)
                            }
                        }
                    } else if (name == "classes.jar") {
                        val tmpJar = File.createTempFile("aar-classes-", ".jar")
                        try {
                            zip.getInputStream(entry).use { input ->
                                tmpJar.outputStream().use { output -> input.copyTo(output) }
                            }
                            val (innerNotices, _) = readZipNoticeEntries(tmpJar)
                            notices += innerNotices.map { mapOf("path" to "classes.jar!/${it["path"]}", "text" to (it["text"] ?: "")) }
                        } finally {
                            tmpJar.delete()
                        }
                    }
                }
            }
            return notices to nativeLibs.sorted()
        }

        val entriesOut = mutableListOf<Map<String, Any>>()
        val seenCoords = linkedSetOf<String>()
        for (artifact in resolvedArtifacts.sortedBy { it.id.componentIdentifier.displayName }) {
            val coord = artifact.id.componentIdentifier.displayName
            if (!seenCoords.add(coord)) continue
            val file = artifact.file
            val (notices, nativeLibs) = readZipNoticeEntries(file)

            // Try to locate sibling .pom in Gradle cache for license name / URL metadata
            val pomFile = file.parentFile?.parentFile?.walkTopDown()?.firstOrNull { it.name.endsWith(".pom") }
            var pomName = coord
            var pomUrl = ""
            val pomLicenses = mutableListOf<Map<String, String>>()
            if (pomFile != null && pomFile.isFile) {
                runCatching {
                    val doc = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(pomFile)
                    doc.documentElement.normalize()
                    val nameNodes = doc.getElementsByTagName("name")
                    if (nameNodes.length > 0 && nameNodes.item(0).textContent.isNotBlank()) {
                        pomName = nameNodes.item(0).textContent.trim()
                    }
                    val urlNodes = doc.getElementsByTagName("url")
                    if (urlNodes.length > 0 && urlNodes.item(0).textContent.isNotBlank()) {
                        pomUrl = urlNodes.item(0).textContent.trim()
                    }
                    val licNodes = doc.getElementsByTagName("license")
                    for (i in 0 until licNodes.length) {
                        val node = licNodes.item(i)
                        var lName = ""
                        var lUrl = ""
                        val children = node.childNodes
                        for (c in 0 until children.length) {
                            val ch = children.item(c)
                            when (ch.nodeName) {
                                "name" -> lName = ch.textContent.trim()
                                "url" -> lUrl = ch.textContent.trim()
                            }
                        }
                        if (lName.isNotEmpty() || lUrl.isNotEmpty()) {
                            pomLicenses += mapOf("name" to lName, "url" to lUrl)
                        }
                    }
                }
            }

            if (pomLicenses.isEmpty() && supplementalLicenses[coord]?.contains("Apache-2.0.txt") == true) {
                pomLicenses += mapOf("name" to "Apache-2.0", "url" to "https://www.apache.org/licenses/LICENSE-2.0.txt")
            }
            entriesOut += mapOf(
                "coordinate" to coord,
                "name" to pomName,
                "url" to pomUrl,
                "licenses" to pomLicenses,
                "nativeLibraries" to nativeLibs,
                "notices" to notices + supplementalNotices(coord)
            )
        }

        outFile.writeText(JsonOutput.prettyPrint(JsonOutput.toJson(entriesOut)) + "\n", Charsets.UTF_8)
        logger.lifecycle("Generated ${entriesOut.size} third-party license records -> ${outFile.relativeTo(rootDir)}")
    }
}

val verifyThirdPartyLicenses = tasks.register("verifyThirdPartyLicenses") {
    group = "verification"
    description = "Checks the release inventory and required bundled license texts."
    mustRunAfter("generateThirdPartyLicenses")
    doLast {
        val inventory = file("src/main/assets/licenses/third_party_licenses.json")
        val rows = JsonSlurper().parse(inventory, "UTF-8") as List<*>
        val expected = configurations.getByName("releaseRuntimeClasspath").incoming.artifacts.artifacts
            .map { it.id.componentIdentifier.displayName }.toSet()
        val actual = rows.map { row ->
            val entry = row as Map<*, *>
            val coord = entry["coordinate"] as String
            check((entry["licenses"] as List<*>).isNotEmpty()) { "Missing license for $coord" }
            val notices = entry["notices"] as List<*>
            check(notices.containsAll(supplementalNotices(coord))) { "Missing license text for $coord" }
            coord
        }
        check(actual.size == expected.size && actual.toSet() == expected) {
            "Release inventory out of date. Run :app:generateThirdPartyLicenses."
        }
        check(expected.containsAll(supplementalLicenses.keys)) { "Review pinned supplemental licenses after dependency changes" }
    }
}

tasks.matching { it.name == "mergeReleaseAssets" }.configureEach {
    dependsOn(verifyThirdPartyLicenses)
}
