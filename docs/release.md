# Release Checklist

1. Confirm target Paper API version (`paperApiVersion` in `gradle.properties`) and JDK 25 toolchain.
2. Run `./gradlew clean check --no-daemon` (includes unit tests and `:paper:verifyPluginJar`).
3. Confirm `paper/build/libs/MythicAssets-<version>.jar` contains `plugin.yml`, `:core` classes, and SnakeYAML, and contains ZERO `io/papermc/`, `org/bukkit/`, or `dev/lone/` entries.
4. Never commit commercial plugin JARs (e.g., ItemsAdder) into Git or release artifacts.
5. Verify loading on a clean Paper test server before publishing a release.
