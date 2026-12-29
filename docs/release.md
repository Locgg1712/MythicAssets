# Release Checklist

1. Confirm default Paper API version (`paperApiVersion` in `gradle.properties`) and JDK 25 toolchain (`:core` compiles to Java 21 bytecode).
2. Run `./gradlew clean check --no-daemon` across the full matrix (`1.21.4-R0.1-SNAPSHOT`, `26.1.2.build.74-stable`, `26.2.build.135-stable`, `26.3.build.278-stable`, `26.4.1.build.93-beta`).
3. Confirm `paper/build/libs/MythicAssets-<version>.jar` contains `plugin.yml`, `:core` classes, and SnakeYAML, and contains ZERO `io/papermc/`, `org/bukkit/`, `dev/lone/`, `itemsadder/`, or `com/google/gson/` entries.
4. Never commit commercial plugin JARs (e.g., ItemsAdder) into Git or release artifacts.
5. Verify loading on a clean Paper test server before publishing a release.
