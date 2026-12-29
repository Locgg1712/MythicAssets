# Resource Pack Delivery

MythicAssets supports both an **embedded JDK HTTP server** and **external hosting** (CDN, nginx, S3, GitHub Releases, etc.) with production hardening enabled through `config.yml`.

## Configuration (`delivery.*`)

```yaml
delivery:
  enabled: false
  bind-host: "0.0.0.0"
  port: 8085
  public-base-url: ""
  send-on-join: true
  required: false
  prompt: "MythicAssets Resource Pack"
  external-host:
    enabled: false
    url: ""
  rate-limit:
    enabled: true
    requests-per-second: 10
  kick-on-decline: false
  kick-decline-message: "&cBạn cần chấp nhận resource pack để tham gia server."
  kick-on-fail: false
  kick-fail-message: "&cKhông thể tải resource pack. Vui lòng thử kết nối lại."
  pack-lock:
    enabled: false
    timeout-seconds: 30
    hide-hud: true
  proxy-mode: false
  proxy-dedup-seconds: 0
  max-cache-mb: 128
```

## External Host Modes

When `delivery.external-host.enabled: true` and `url` is non-empty, `ExternalHostResolver` overrides the embedded server URL:

1. **Template URL** (recommended for versioned immutable caching):
   `https://cdn.example.com/packs/{build}/{sha1}.zip`
2. **Direct ZIP URL**:
   `https://cdn.example.com/resourcepack.zip`
3. **Base URL** (appends `/packs/<buildId>/<sha1>.zip`):
   `https://cdn.example.com/assets/`

Before broadcasting to online players, MythicAssets reads the ZIP and runs an HTTP `HEAD` reachability self-check **off the main thread** via `PackDeliveryManager#publishAndBroadcastAsync(...)`. If a newer build or rollback activates while the check is in flight, the stale result is discarded and never overwrites the active pack.

## Embedded HTTP Rate Limiting & Bounded Cache

`HttpPackServer` enforces a per-IP token-bucket `RateLimiter` (`delivery.rate-limit.requests-per-second`, default `10`). Requests exceeding the limit receive:

```http
HTTP/1.1 429 Too Many Requests
Retry-After: 1
```

Cached ZIPs in RAM are bounded by `delivery.max-cache-mb` (default `128`). Oldest non-active packs are evicted in LRU order while the currently active build is always kept pinned and downloadable. Cache usage and blocked request totals are reported in `/ma status`.

## Pack Lock & Kick Policies

- `ACCEPTED` / `DOWNLOADED`: when `pack-lock.enabled: true`, locks positional movement (`X/Y/Z`, head rotation remains allowed) and hides HUDs/BossBars when `pack-lock.hide-hud: true`.
- `SUCCESSFULLY_LOADED`: releases the lock immediately.
- `DECLINED`: releases the lock; kicks the player if `kick-on-decline: true`.
- `FAILED_DOWNLOAD` / `INVALID_URL` / `FAILED_RELOAD` / `DISCARDED`: releases the lock; kicks the player if `kick-on-fail: true`.
- **Timeout & Quit safety**: locks expire automatically after `pack-lock.timeout-seconds` (default `30s`) and are always cleared on `PlayerQuitEvent` or plugin shutdown.

## Diagnostics

Run `/ma status` to inspect:

- `Delivery Mode` (`external-host`, `embedded-http:<port>`, or `off`) and `Proxy Managed`
- `HTTP Server` state, `RateLimit Blocked` count, and RAM `Cache` usage (`packs`, `MB/maxMB`)
- `Pack URL`
- `Pack-Locked Players` count
- Per-status `Client Statuses` map
