# MythicAssets

Standalone Paper plugin for validating, building, merging, and versioning custom Minecraft item resource packs.

See [docs/plan.md](docs/plan.md) for the full design and PR roadmap. This repository currently implements **PR 1 — Scaffold & Tests**.

## Project Layout

- `core/` — Bukkit-free YAML/ID validation and pack metadata core (JUnit 5).
- `paper/` — Paper plugin entry point, `plugin.yml`, planned public API (`MythicAssetsApi`), and JAR verification.
- `fixtures/` — Original valid and invalid test fixtures (`shadowmancer:orb`).
- `docs/` — Technical plan, schema, error codes, and release checklist.
- `tools/setup-cloud-env.sh` — Idempotent JDK 25 + Gradle mirror setup script.

## Toolchain

- JDK 25 (`options.release = 25`)
- Gradle 9.2.1 wrapper (`./gradlew`)
- Paper API `26.3.build.277-stable` (`compileOnly` / `testImplementation`)
- JUnit 5

## Build & Verify

```bash
./gradlew clean check --no-daemon
```

`:paper:verifyPluginJar` checks that `paper/build/libs/MythicAssets-*.jar` includes `plugin.yml`, `:core` classes, and SnakeYAML while excluding `io/papermc/`, `org/bukkit/`, and `dev/lone/`.

## Optional Local Classpath (`local-libs/`)

Commercial or local-only plugin JARs (for example, `target.jar` / ItemsAdder) **must never be committed to Git or bundled into release JARs**.

Any `*.jar` placed under `local-libs/` (gitignored) is automatically added to `:paper`'s `compileOnly` and `testImplementation` classpaths:

```bash
# Inspect resolved optional local JARs
./gradlew :paper:printLocalClasspath

# Override the directory via Gradle property or environment variable
./gradlew clean check -PlocalLibsDir=/path/to/jars
MYTHICASSETS_LOCAL_LIBS=/path/to/jars ./gradlew clean check
```

When `local-libs/` is absent (such as in CI), the build and base tests pass without any commercial JARs.
