package dev.mythicassets.paper.delivery;

import org.bukkit.Location;

import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;
import java.util.function.LongSupplier;

/**
 * Tracks players currently downloading/applying the resource pack ({@code ACCEPTED}/{@code DOWNLOADED}),
 * cancelling positional movement and optionally hiding HUDs until load completion or timeout.
 */
public final class PackLockService {

    private final ConcurrentHashMap<UUID, Long> lockedUntilMillis = new ConcurrentHashMap<>();
    private final LongSupplier clockMillis;
    private volatile boolean enabled;
    private volatile long timeoutMillis;
    private volatile boolean hideHud;
    private volatile Consumer<UUID> onLockCallback;

    public PackLockService(boolean enabled, long timeoutSeconds, boolean hideHud) {
        this(enabled, timeoutSeconds, hideHud, System::currentTimeMillis);
    }

    public PackLockService(boolean enabled, long timeoutSeconds, boolean hideHud, LongSupplier clockMillis) {
        this.enabled = enabled;
        this.timeoutMillis = Math.max(1L, timeoutSeconds) * 1_000L;
        this.hideHud = hideHud;
        this.clockMillis = clockMillis == null ? System::currentTimeMillis : clockMillis;
    }

    public void setOnLockCallback(Consumer<UUID> onLockCallback) {
        this.onLockCallback = onLockCallback;
    }

    public void lock(UUID playerId) {
        if (!enabled || playerId == null) {
            return;
        }
        long expiry = clockMillis.getAsLong() + Math.max(1_000L, timeoutMillis);
        lockedUntilMillis.put(playerId, expiry);
        Consumer<UUID> cb = this.onLockCallback;
        if (cb != null) {
            cb.accept(playerId);
        }
    }

    public void unlock(UUID playerId) {
        if (playerId != null) {
            lockedUntilMillis.remove(playerId);
        }
    }

    public boolean isLocked(UUID playerId) {
        if (!enabled || playerId == null) {
            return false;
        }
        Long expiry = lockedUntilMillis.get(playerId);
        if (expiry == null) {
            return false;
        }
        if (clockMillis.getAsLong() >= expiry) {
            lockedUntilMillis.remove(playerId, expiry);
            return false;
        }
        return true;
    }

    public boolean shouldHideHud(UUID playerId) {
        return hideHud && isLocked(playerId);
    }

    public boolean shouldCancelMove(UUID playerId, Location from, Location to) {
        if (!isLocked(playerId) || from == null || to == null) {
            return false;
        }
        return Double.compare(from.getX(), to.getX()) != 0
            || Double.compare(from.getY(), to.getY()) != 0
            || Double.compare(from.getZ(), to.getZ()) != 0;
    }

    public int lockedCount() {
        long now = clockMillis.getAsLong();
        lockedUntilMillis.entrySet().removeIf(e -> now >= e.getValue());
        return lockedUntilMillis.size();
    }

    public void reload(boolean enabled, long timeoutSeconds, boolean hideHud) {
        this.enabled = enabled;
        this.timeoutMillis = Math.max(1L, timeoutSeconds) * 1_000L;
        this.hideHud = hideHud;
        if (!enabled) {
            lockedUntilMillis.clear();
        }
    }

    public void clearAll() {
        lockedUntilMillis.clear();
    }

    public boolean isEnabled() {
        return enabled;
    }

    public long getTimeoutSeconds() {
        return timeoutMillis / 1_000L;
    }

    public boolean isHideHud() {
        return hideHud;
    }
}
