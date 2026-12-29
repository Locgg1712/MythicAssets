# MythicAssets Build Performance Benchmarks

Measured on Linux VM (`OpenJDK 25`, Gradle 9.2.1, baseline commit `94e29e6`) using [`BuildPerformanceBenchmarkTest`](../core/src/test/java/dev/mythicassets/core/BuildPerformanceBenchmarkTest.java).

> Command: `./gradlew :core:test --tests "*BuildPerformanceBenchmarkTest" --info --no-daemon`

## 1. Shared Texture Scaling (`100` / `1,000` / `5,000` items)

| Items | Clean Build (ms) | Single-PNG Rebuild (ms) | ZIP Size (bytes) | Entries |
| ---: | ---: | ---: | ---: | ---: |
| 100 | 179* | 27 | 22,763 | 103 |
| 1,000 | 158 | 185 | 223,463 | 1,003 |
| 5,000 | 329 | 590 | 1,123,463 | 5,003 |

*\*First row includes JVM/Gson/SnakeYAML cold class-loading warmup.*

## 2. Unique Models + Textures vs Shared Texture (Median of 3 Runs)

Each **unique** item has its own distinct PNG texture (`textures/item/tex_<i>.png`) and its own JSON model (`models/item/model_<i>.json`), producing 3 ZIP entries per item (`items/*.json`, `models/*.json`, `textures/*.png`).

| Mode | Items | Clean Median (ms) | Single-PNG Rebuild Median (ms) | ZIP Size (bytes) | Entries | Heap Δ (MB) |
| --- | ---: | ---: | ---: | ---: | ---: | ---: |
| `shared` | 100 | 4 | 3 | 22,467 | 103 | 11.00 |
| `unique` | 100 | 10 | 10 | 64,811 | 301 | 38.00 |
| `shared` | 500 | 15 | 15 | 110,467 | 503 | 51.73 |
| `unique` | 500 | 46 | 45 | 326,621 | 1,501 | 0.00* |
| `shared` | 1,000 | 26 | 26 | 220,467 | 1,003 | 102.75 |
| `unique` | 1,000 | 95 | 93 | 653,877 | 3,001 | 27.19* |

*\*`Heap Δ` is `totalMemory - freeMemory` after GC cycles occurred between runs, so it reflects net live delta rather than peak allocated bytes.*

## Takeaways

- Build time scales linearly with **entry count** (~30–35 µs per ZIP entry after JVM warmup).
- `1,000` unique items with distinct models and textures (`3,001` ZIP entries) build in **~95 ms** off the main thread — roughly **3.6×** slower and **3.0×** larger than `1,000` shared-texture items (`1,003` entries), matching the 3× entry count ratio.
- Because `DeterministicPackBuilder` runs asynchronously and pack delivery (`publishAndBroadcastAsync`) reads ZIPs and executes HTTP `HEAD` checks off the main thread since `v0.4.1`, these builds add **0 ms** of blocking I/O to the Paper server tick.
- Caching/incremental rebuilds are not yet warranted for packs under `5,000` items; revisit only after measuring live production packs with large high-resolution PNG textures (e.g. 512×512+) and real server MSPT traces.
