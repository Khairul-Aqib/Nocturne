// The PC upload page's merging, built from the app's own code so both make the same book.
plugins {
    id("org.jetbrains.kotlin.jvm")
}

kotlin {
    compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) }
    sourceSets.main {
        kotlin.srcDir("src")
        kotlin.srcDir("../app/src/main/java")
        kotlin.include("Merge.kt", "Append.kt", "**/Series.kt", "**/Numbers.kt")
    }
}

java { targetCompatibility = JavaVersion.VERSION_17 }

tasks.register<Sync>("lib") {
    from(tasks.named("jar"), configurations.runtimeClasspath)
    into(layout.buildDirectory.dir("lib"))
}
