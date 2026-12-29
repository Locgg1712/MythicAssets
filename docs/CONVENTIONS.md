# Conventions

## Naming

| Loại | Pattern | Ví dụ |
| --- | --- | --- |
| Definition | `*Definition` | `BlockDefinition` |
| Service | `*Service` | `BlockService` |
| Listener | `*Listener` | `BlockListener` |
| Command | `*Command` | `BlockCommand` |
| Hook | `*Hook` | `WorldGuardHook` |
| Compat | `Compat_<ver>` | `Compat_26_1` |
| Schema | `*-schema.yml` | `block-schema.yml` |

## Package layout

- Core logic: `dev.mythicassets.core.<feature>`
- Paper adapter: `dev.mythicassets.paper.<feature>`
- KHÔNG đặt class Bukkit vào `core`

## Config file format

```yaml
# plugins/MythicAssets/blocks/my_block.yml
id: my_block
display-name: "My Block"
item-model: mythicassets:block/my_block
hardness: 3.0
tool:
  type: PICKAXE
  tier: WOOD
  cancel-break-wrong-tool: true
drops:
  - item: my_block_item
    chance: 1.0
    fortune: true
    silk-touch: true
```

## PDC

```java
NamespacedKey KEY_BLOCK = new NamespacedKey(plugin, "block_id");
```

- Namespace = `mythicassets`
- Key = `snake_case`
- Không dùng namespace khác

## Error handling

```java
// ĐÚNG
try {
    loadConfig(file);
} catch (IOException e) {
    logger.severe("Failed to load " + file.getName() + ": " + e.getMessage());
    throw new ConfigLoadException(file, e); // fail-fast
}

// SAI — nuốt lỗi
try { loadConfig(file); } catch (IOException ignored) {}
```

## Logging

```java
logger.info("[MythicAssets] Loaded " + count + " blocks");
logger.warning("[MythicAssets] Missing sound: " + name);
logger.severe("[MythicAssets] Pack build failed: " + reason);
```

- Prefix tay: `[MythicAssets]`
- KHÔNG log trong tick loop
- KHÔNG log INFO cho từng player event

## Threading

- Mọi thao tác Bukkit API: main thread
- I/O nặng (pack build, ZIP): async (`CompletableFuture`)
- Không block main thread

## Compat

```java
// ĐÚNG
Compat.get().sendResourcePack(player, url, hash);

// SAI
player.setResourcePack(url, hash); // hard-code API version
```

## Test

- `core`: JUnit 5, không cần server
- `paper`: integration test với PaperTest hoặc script manual
- Mỗi Service: tối thiểu 1 test cho happy path + 1 test cho fail case

## Commit message

```text
feat(hooks): worldguard protection check
fix(block): prevent break in protected region
refactor(delivery): extract rate limiter
docs(roadmap): update sprint 1
chore(deps): bump Paper API to 26.4.1
```

- `feat` / `fix` / `refactor` / `docs` / `chore` / `test`
- Scope = feature area
- Thì hiện tại, không viết hoa đầu
