# Release Checklist

1. Bump `version` in `gradle.properties` (and update `README.md` dependency snippet if needed).
2. Confirm default Paper API version (`paperApiVersion` in `gradle.properties`) and JDK 25 toolchain (`:core` and `mythicassets-api` release JARs compile to Java 21 bytecode).
3. Run `./gradlew clean check --no-daemon` across the full matrix (`1.21.4-R0.1-SNAPSHOT`, `26.1.2.build.74-stable`, `26.2.build.135-stable`, `26.3.build.278-stable`, `26.4.1.build.93-beta`).
4. Confirm every release JAR contains ZERO `io/papermc/`, `org/bukkit/`, `dev/lone/`, `itemsadder/`, or `com/google/gson/` entries (and `mythicassets-api` also excludes `org/yaml/snakeyaml/`).
5. Never commit commercial plugin JARs (e.g., `local-libs/target.jar`) into Git or release artifacts.
6. Release artifacts published by [`.github/workflows/release.yml`](../.github/workflows/release.yml):
   - `MythicAssets-<version>-paper-26.x.jar` — Paper 26.1.2–26.4.1 plugin JAR (Java 25)
   - `MythicAssets-<version>-paper-1.21.4+.jar` — Paper 1.21.4–1.21.11 plugin JAR (Java 21)
   - `mythicassets-api-<version>.jar` — Lightweight `compileOnly` API JAR (Java 21)
   - `mythicassets-core-<version>.jar` — Pure Java 21 core library JAR (no Bukkit/Paper)
   - `SHA256SUMS.txt` — SHA-256 checksums
7. Create and push an annotated tag to trigger an automated release:
   ```bash
   git tag -a vX.Y.Z -m "MythicAssets vX.Y.Z"
   git push origin vX.Y.Z
   ```
8. Verify loading on a clean Paper test server before marking production-ready.
