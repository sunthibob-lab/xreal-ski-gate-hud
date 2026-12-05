import org.jetbrains.kotlin.gradle.dsl.JvmTarget

// Pure Kotlin/JVM module: course model, run simulation, motion sources and
// 3D math. No Android dependencies, so it is unit-testable on any JVM and can
// later be shared with other front-ends (e.g. a GPS-driven mode).
plugins {
    id("org.jetbrains.kotlin.jvm")
}

java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}

kotlin {
    compilerOptions { jvmTarget.set(JvmTarget.JVM_17) }
}

dependencies {
    testImplementation(kotlin("test-junit"))
}

tasks.test {
    // Preview renders are written here by SceneProjectionTest.
    systemProperty("preview.dir", layout.buildDirectory.dir("preview").get().asFile.absolutePath)
    // Opt-in demo video frames: ./gradlew :core:test --tests '*DemoVideoTest*' -PdemoDir=build/demo
    providers.gradleProperty("demoDir").orNull?.let {
        systemProperty("demo.dir", file(it).absolutePath)
        outputs.upToDateWhen { false }
    }
}
