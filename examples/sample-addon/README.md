# MythicAssets Sample Addon

Ví dụ plugin độc lập sử dụng `mythicassets-api-1.0.0.jar` qua Bukkit `ServicesManager`.

## Tính năng minh họa
- Lấy `MythicAssetsApi` từ `Bukkit.getServicesManager().getRegistration(MythicAssetsApi.class)`
- Lắng nghe `MythicAssetsRegistryReloadEvent` khi pack đổi build / rollback
- Đọc danh sách `items`, `effects`, `bosses`, `emotes`, `cosmetics`, `pets`, `mounts`, `models`
- Kiểm tra quyền mở khóa cosmetic (`hasUnlockedCosmetic`), `tickP95Ms`, và trạng thái backend (`isBetterModelAvailable`, `isMythicMobsAvailable`, `isStandaloneModelEngineAvailable`)
- Tạo `ItemStack` tùy biến (`createItem`)

## Build
```bash
# Tạo API JAR từ repo gốc trước
../../gradlew :paper:apiJar

# Biên dịch sample addon
../../gradlew clean build -PmythicAssetsApiJar=../../paper/build/libs/mythicassets-api-1.0.0.jar --no-daemon
```
