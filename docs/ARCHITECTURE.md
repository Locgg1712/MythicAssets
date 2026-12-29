# Kiến trúc MythicAssets

## Sơ đồ tổng

```text
┌─────────────────────────────────────────────┐
│ paper/                                      │
│   Listener ──▶ Service ──▶ core logic       │
│   Command  ──▶ Service ──▶ core logic       │
│   Hook     ──▶ Service ──▶ core logic       │
└─────────────────────────────────────────────┘
                       │
                       ▼
┌─────────────────────────────────────────────┐
│ core/                                       │
│   Định nghĩa (Definition), Service          │
│   Không import org.bukkit.*                 │
│   Chỉ dùng java.* + thư viện thuần          │
└─────────────────────────────────────────────┘
```

## Luồng chính

### 1. Load config → build pack

```text
/ma reload
└─▶ ConfigLoader.load() (core)
    └─▶ SchemaValidator.validate()
    └─▶ PackBuilder.build()
        ├─▶ read *.yml từ plugins/MythicAssets/
        ├─▶ tạo assets/minecraft/...
        ├─▶ validate model + cycle + security
        └─▶ ghi pack.zip (tất định)
```

### 2. Player join → nhận pack

```text
PlayerJoinEvent
└─▶ PackListener
    └─▶ PackDeliveryService.deliver(player)
        ├─▶ tính SHA-1 pack hiện tại
        ├─▶ gửi PlayerResourcePackStatusEvent request
        └─▶ theo dõi status → log/kick/lock
```

### 3. Custom block placed

```text
BlockPlaceEvent (item non-block)
└─▶ BlockListener
    ├─▶ ProtectionHook.canPlace() ← WorldGuard, GriefPrevention, ...
    ├─▶ BlockService.place()
    │   ├─▶ set BARRIER (hoặc blockstate thật — đang chuyển)
    │   └─▶ spawn ItemDisplay + PDC id
    └─▶ cancel event gốc
```

## PDC schema

- Block: `mythicassets:block_id` = String
- Furniture: `mythicassets:furniture_id` = String + `mythicassets:seat` = UUID (nếu có ngồi)
- Item: `mythicassets:item_id` = String

## Compat layer

```text
paper/compat/
├── Compat.java (interface chung)
├── Compat_1_21_4.java
├── Compat_26_1.java
└── Compat_26_4.java
```

`CompatLoader.detect()` → trả về impl đúng.

Mọi class dùng NMS / API mới phải đi qua `Compat`.

## Hook layer (soft-depend)

```text
paper/hook/
├── ProtectionHook.java (interface)
├── WorldGuardHook.java (soft-depend WorldGuard)
├── GriefPreventionHook.java (soft-depend GP)
├── TownyHook.java (soft-depend Towny)
└── BukkitFakeEventHook.java (fallback: dispatch fake event)
```

Load qua `Bukkit.getServicesManager()` hoặc `HookLoader`.

## Service lifecycle

- Mọi Service: constructor nhận `JavaPlugin`, có `reload()` và `shutdown()`
- Register ở `MythicAssetsPlugin#onEnable`
- Shutdown ngược thứ tự ở `#onDisable`
