package dev.mythicassets.paper;

import dev.mythicassets.paper.delivery.PackDeliveryManager;
import org.bukkit.event.player.PlayerResourcePackStatusEvent.Status;
import org.junit.jupiter.api.Test;

import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PackDeliveryTrackerTest {

    @Test
    void tracksClientResourcePackStatusesSeparatelyAndClearsOnReset() {
        PackDeliveryManager mgr = new PackDeliveryManager(null, "", true, false, "test");
        UUID p1 = UUID.randomUUID();
        UUID p2 = UUID.randomUUID();
        UUID p3 = UUID.randomUUID();

        mgr.recordStatus(p1, Status.SUCCESSFULLY_LOADED);
        mgr.recordStatus(p2, Status.DECLINED);
        mgr.recordStatus(p3, Status.FAILED_DOWNLOAD);

        Map<Status, Integer> counts = mgr.getStatusCounts();
        assertEquals(1, counts.get(Status.SUCCESSFULLY_LOADED));
        assertEquals(1, counts.get(Status.DECLINED));
        assertEquals(1, counts.get(Status.FAILED_DOWNLOAD));

        mgr.clearStatuses();
        assertTrue(mgr.getStatusCounts().isEmpty());
    }
}
