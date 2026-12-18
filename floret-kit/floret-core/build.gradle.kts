import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import org.jetbrains.kotlin.gradle.dsl.KotlinJvmProjectExtension

// Every module shares one group, so a consuming build can depend on
// `de.jeanlucmakiola.floret.core:<module>` and the composite build substitutes
// the local source module. Not `de.jeanlucmakiola.floret`, which the design kits
// use: `core-time` and `core-reminders` will move here while the kits still
// carry their own, and two included builds offering the same coordinates is an
// ambiguity Gradle refuses.
plugins {
    alias(libs.plugins.kotlin.jvm) apply false
}

subprojects {
    group = "de.jeanlucmakiola.floret.core"
    version = "0.1.0"

    plugins.withId("org.jetbrains.kotlin.jvm") {
        // Java 17 bytecode, not a toolchain: Android consumers target 17, the
        // desktop runs it on 21, and a toolchain would download a JDK.
        extensions.configure<JavaPluginExtension> {
            sourceCompatibility = JavaVersion.VERSION_17
            targetCompatibility = JavaVersion.VERSION_17
        }
        extensions.configure<KotlinJvmProjectExtension> {
            compilerOptions {
                jvmTarget = JvmTarget.JVM_17
            }
        }
    }
}
