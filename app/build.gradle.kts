import java.util.Properties

plugins {
    id("com.android.application")
}

val keystoreProps = Properties().apply {
    val file = rootProject.file("keystore.properties")
    if (file.exists()) file.inputStream().use { load(it) }
}

android {
    namespace = "at.daschmidt.backrestwidget"
    compileSdk = 36

    defaultConfig {
        applicationId = "at.daschmidt.backrestwidget"
        minSdk = 26
        targetSdk = 36
        versionCode = 10
        versionName = "0.7.0"
    }

    signingConfigs {
        if (keystoreProps.isNotEmpty()) {
            create("release") {
                storeFile = rootProject.file(keystoreProps.getProperty("storeFile"))
                storePassword = keystoreProps.getProperty("storePassword")
                keyAlias = keystoreProps.getProperty("keyAlias")
                keyPassword = keystoreProps.getProperty("keyPassword")
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"))
            signingConfig = signingConfigs.findByName("release") ?: signingConfigs.getByName("debug")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    testOptions {
        unitTests.isReturnDefaultValues = true
    }
}

kotlin {
    jvmToolchain(21)
}

// Lint runs with its own tool classpath, which pins the same outdated libraries
// as AGP's buildscript (see the root build file). Build-time only, not in the APK.
val patchedToolLibraries = listOf(
    "org.bouncycastle:bcprov-jdk18on:1.87",
    "org.bouncycastle:bcpkix-jdk18on:1.87",
    "org.bouncycastle:bcutil-jdk18on:1.87",
    "com.google.guava:guava:33.8.0-jre",
    "org.apache.commons:commons-lang3:3.22.0",
    "org.apache.httpcomponents:httpclient:4.5.14",
)
configurations.matching { it.name == "androidLintTool" }.configureEach {
    dependencyConstraints.addAll(patchedToolLibraries.map { project.dependencies.constraints.create(it) })
}

dependencies {
    implementation("androidx.work:work-runtime-ktx:2.12.0")
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20260814")
}
