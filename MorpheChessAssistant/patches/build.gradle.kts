group = "app.k00byme"

patches {
    about {
        name = "BEST Chess Assistant 14.5.5"
        description = "Android adaptation of Ech0's BEST Cheat 14.5.5 userscript for Chess.com 4.10.28: Stockfish, Maia-3, move grading, humanization and mobile floating menu."
        source = "https://github.com/k00byme/Test/tree/chess-script-14-5-5-rebuild/MorpheChessAssistant"
        author = "Ech0 / k00byme Android adaptation"
        contact = "GitHub issues"
        website = "https://github.com/k00byme/Test"
        license = "MIT"
    }
}

val patchListGeneratorClasspath = configurations.create("patchListGeneratorClasspath")

dependencies {
    compileOnly(libs.gson)
    patchListGeneratorClasspath(libs.gson)
}

tasks {
    register<JavaExec>("generatePatchesList") {
        description = "Build patch with patch list"
        dependsOn(build)
        classpath = sourceSets["main"].runtimeClasspath + patchListGeneratorClasspath
        mainClass.set("util.PatchListGeneratorKt")
    }

    publish {
        dependsOn("generatePatchesList")
    }
}
