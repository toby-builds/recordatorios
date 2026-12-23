// core-di — the family's shared DI vocabulary: the `@IoDispatcher`,
// `@DefaultDispatcher` and `@ApplicationScope` qualifiers plus the Hilt module
// that provides them. A plain JVM library (nothing here touches Android), but
// the one kit module that carries an annotation processor: a `@Module
// @InstallIn(...)` only reaches a consuming app's component if the *library*
// itself is run through `hilt-compiler`, which generates the `@AggregatedDeps`
// metadata the app's processor reads off the classpath.
plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.ksp)
}

java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}

kotlin {
    compilerOptions {
        jvmTarget = org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17
    }
}

dependencies {
    // `CoroutineDispatcher` / `CoroutineScope` are returned from the module.
    api(libs.kotlinx.coroutines.core)
    implementation(libs.hilt.core)
    ksp(libs.hilt.compiler)

    testImplementation(libs.junit.jupiter.api)
    testRuntimeOnly(libs.junit.jupiter.engine)
    testRuntimeOnly(libs.junit.platform.launcher)
    testImplementation(libs.truth)
    testImplementation(libs.kotlinx.coroutines.test)
}

tasks.test {
    useJUnitPlatform()
}
