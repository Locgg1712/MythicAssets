# Compatibility Matrix

## Version support

| Minecraft | Java | Paper API | Status |
| --- | --- | --- | --- |
| 1.21.4 | 21 | `1.21.4-R0.1-SNAPSHOT` | ✅ Tested |
| 26.1.2 | 25 | `26.1.2.build.74-stable` | ✅ Tested |
| 26.2 | 25 | `26.2.build.135-stable` | ✅ Tested |
| 26.3 | 25 | `26.3.build.278-stable` (default) | ✅ Tested |
| 26.4.1 | 25 | `26.4.1.build.93-beta` | ✅ Tested |

## API dùng qua Compat

| Tính năng | 1.21.4 | 26.1 | 26.4.1 |
| --- | --- | --- | --- |
| `item_model` component | ✅ | ✅ | ✅ |
| `equipment` armor (vanilla JSON) | ✅ | ✅ | ✅ |
| `min_format`/`max_format` pack | ✅ | ✅ | ✅ |
| `BlockDisplay` / `ItemDisplay` | ✅ | ✅ | ✅ |
| `PlayerResourcePackStatusEvent` | ✅ | ✅ | ✅ |
| `data/.../equipment/` | ✅ | ✅ | ✅ |
| `font` bitmap PUA | ✅ | ✅ | ✅ |

## NMS / reflection

Chỉ dùng khi bắt buộc:

- `Compat.get().getServerVersion()` — detect version
- `Compat.get().spawnDisplay(...)` — nếu API chưa ổn định

**Luật:** nếu API Paper có sẵn → dùng API. NMS chỉ khi không có cách nào khác.

## Dependency

| Plugin | Loại | Required |
| --- | --- | --- |
| Paper 1.21.4+ | Platform | ✅ |
| PlaceholderAPI | Soft | ❌ |
| BetterModel | Soft | ❌ |
| WorldGuard | Soft (hook) | ❌ |
| GriefPrevention | Soft (hook) | ❌ |
| Towny | Soft (hook) | ❌ |
| Vault | Soft | ❌ |
| ProtocolLib | **KHÔNG** | ❌ |

## Known incompatibilities

- KHÔNG support 1.21.3 trở xuống (thiếu `item_model` component)
- KHÔNG support Folia (chưa test — TODO)
- KHÔNG chạy với ProtocolLib cũ (không dùng, không xung đột)

## Hợp đồng tương thích định dạng (`v4.0.2`)

| Thành phần | Phiên bản | Đọc ngược | Ghi khi gặp bản mới hơn / lỗi |
| --- | --- | --- | --- |
| Plugin | `4.0.2` | — | — |
| Public API (`MythicAssetsApi`) | `4.0` | Tương thích ngược với addon `v2.x`/`v3.x` qua `default` methods (`supportedCapabilities`, `canTriggerEffect`, `isModelReady`, `getLanguage`, `hasActiveBuild`, `isDataWriteLocked`) | — |
| Pack Schema | `1` | Chỉ nhận `schema: 1` (đồng nhất `MythicAssetsCore.SCHEMA_VERSION`, `PackLoader`, `MythicAssetsApi`, `/ma diag`) | Báo `E_SCHEMA_INVALID` kèm giá trị nhận được và cách sửa |
| Player Data (`wardrobe`, `pets`, `mounts`, `player-stats`, `boss-rewards` + `format-meta.json`) | `3` | Tự nâng cấp an toàn từ `v1`/`v2` kèm sao lưu `.migration-backups/run-<timestamp>/` + `manifest.json` và `.bak` | Fail-closed khóa ghi từ lúc boot; kiểm tra số nguyên chặt, `stores.<file>.formatVersion`, và chỉ mở khóa sau khi kiểm tra + nạp lại sạch cả 5 kho từ đĩa |
| Signed Studio Bundle (`CreatorStudioPipeline`) | `HmacSHA256` | Manifest JSON kèm SHA-256 & `keyId` | Constant-time `MessageDigest.isEqual`; từ chối publish khi chữ ký/ZIP/phụ thuộc lỗi |

