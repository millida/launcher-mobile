plugins {
    id("java-library")
}

// The jar runs inside whatever Java the runtime pack carries, so it is compiled
// for the oldest one a pack may hold. Tests run on the build's own Java.
tasks.named<JavaCompile>("compileJava") {
    options.release.set(8)
}

dependencies {
    // The game brings its own LWJGL; the jar only borrows its OpenAL calls.
    compileOnly("org.lwjgl:lwjgl:3.3.3")
    compileOnly("org.lwjgl:lwjgl-openal:3.3.3")
    testImplementation(libs.junit)
}

tasks.jar {
    archiveBaseName.set("millida-audio")
    manifest {
        attributes(
            "Implementation-Title" to "Millida phone audio lines",
            "Implementation-Version" to (project.version.toString()),
        )
    }
}
