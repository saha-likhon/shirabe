// Top-level build file. Plugin versions live in gradle/libs.versions.toml.
plugins {
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.kotlin.compose) apply false
    alias(libs.plugins.ksp) apply false
}

// TEMP DIAGNOSTIC (remove after CI green)
gradle.buildFinished {
    println(
        "::error file=build.gradle.kts,line=1,title=diag-finished::failure=" +
            (failure != null),
    )
    if (failure != null) {
        val home: String = System.getProperty("user.home")
        var printed = 0
        val roots = arrayOf(
            java.io.File(home, ".gradle/daemon"),
            java.io.File(home, ".kotlin/daemon"),
        )
        for (root in roots) {
            val versions = root.listFiles() ?: continue
            for (version in versions) {
                val logs = version.listFiles() ?: continue
                for (file in logs) {
                    if (file.name.endsWith(".log") && printed < 40) {
                        val lines = java.nio.file.Files.readAllLines(file.toPath())
                        for (line in lines) {
                            if (line.startsWith("e: ") && printed < 40) {
                                println(
                                    "::error file=build.gradle.kts,line=1,title=diaglog::" +
                                        line.take(800),
                                )
                                printed++
                            }
                        }
                    }
                }
            }
        }
        println(
            "::error file=build.gradle.kts,line=1,title=diag-done::printed=" + printed,
        )
    }
}
