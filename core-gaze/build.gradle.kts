plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.android.lint)
}

kotlin {
    jvmToolchain(17)
    compilerOptions { allWarningsAsErrors.set(true) }
}

dependencies {
    api(libs.coroutines.core)
    testImplementation(libs.junit)
}

tasks.test {
    testLogging { events("passed", "skipped", "failed") }
}
