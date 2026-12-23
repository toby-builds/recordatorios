// core-reminders lives in floret-core now. This module only forwards to it, so apps keep
// depending on de.jeanlucmakiola.floret:core-reminders and their imports
// (same package) stay as they are.
plugins {
    `java-library`
}

// No sources, but the JVM target still has to be stated: without it the module
// takes the build JDK's version and consumers on 17/21 cannot resolve it.
java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}

dependencies {
    api("de.jeanlucmakiola.floret.core:core-reminders")
}
