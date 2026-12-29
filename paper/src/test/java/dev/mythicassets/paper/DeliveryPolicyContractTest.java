package dev.mythicassets.paper;

import dev.mythicassets.paper.delivery.ExternalHostResolver;
import dev.mythicassets.paper.delivery.RateLimiter;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.*;

@Tag("contract")
class DeliveryPolicyContractTest {
    private static final String PATH = "/packs/v7/abc.zip";

    @Test
    void incompleteOrDisabledHostSettingsFallBackToEmbeddedServer() {
        for (var resolver : new ExternalHostResolver[] {
            new ExternalHostResolver(false, "https://cdn.test"),
            new ExternalHostResolver(true, null),
            new ExternalHostResolver(true, " ")
        }) {
            assertFalse(resolver.isActive());
            assertEquals("http://local" + PATH, resolver.resolveUrl("v7", "abc", " http://local/// ", PATH));
            assertEquals("", resolver.resolveUrl(null, null, null, null));
        }
    }

    @Test
    void externalBaseAndSignedZipUrlsHaveDifferentPathRules() {
        var base = new ExternalHostResolver(true, " https://cdn.test/base/// ");
        assertTrue(base.isActive());
        assertEquals("https://cdn.test/base" + PATH, base.resolveUrl("v7", "abc", "", PATH));
        for (String suffix : new String[] {"", "?token=123", "#pack", "?token=123#pack"}) {
            String url = "https://cdn.test/server.ZIP" + suffix;
            assertEquals(url, new ExternalHostResolver(true, " " + url + " ").resolveUrl("v7", "abc", "", PATH));
        }
    }

    @Test
    void individualAndCombinedTokensOverrideZipDetection() {
        var build = new ExternalHostResolver(true, "https://cdn.test/{build}.zip");
        var sha = new ExternalHostResolver(true, "https://cdn.test/{sha1}.zip");
        var both = new ExternalHostResolver(true, "https://cdn.test/{build}/{sha1}.zip");
        assertEquals("https://cdn.test/v7.zip", build.resolveUrl("v7", "abc", "", PATH));
        assertEquals("https://cdn.test/abc.zip", sha.resolveUrl("v7", "abc", "", PATH));
        assertEquals("https://cdn.test/v7/abc.zip", both.resolveUrl("v7", "abc", "", PATH));
        assertEquals("https://cdn.test//.zip", both.resolveUrl(null, null, "", PATH));
    }

    @Test
    void httpAndHttpsAreAcceptedIgnoringCaseAndWhitespace() {
        assertTrue(ExternalHostResolver.hasHttpScheme(" HTTP://local "));
        assertTrue(ExternalHostResolver.hasHttpScheme("https://cdn.test"));
        assertFalse(ExternalHostResolver.hasHttpScheme("ftp://cdn.test"));
        assertFalse(ExternalHostResolver.hasHttpScheme(null));
    }

    @Test
    void tokenRefillAtExactHalfSecondAndBurstCapArePerClient() {
        var now = new AtomicLong();
        var limiter = new RateLimiter(true, 2, now::get);
        assertTrue(limiter.tryAcquire("a"));
        assertTrue(limiter.tryAcquire("a"));
        assertFalse(limiter.tryAcquire("a"));
        assertTrue(limiter.tryAcquire("b"));
        now.set(250_000_000);
        assertFalse(limiter.tryAcquire("a"));
        now.set(500_000_000);
        assertTrue(limiter.tryAcquire("a"));
        assertFalse(limiter.tryAcquire("a"));
        now.set(10_000_000_000L);
        assertTrue(limiter.tryAcquire("a"));
        assertTrue(limiter.tryAcquire("a"));
        assertFalse(limiter.tryAcquire("a"));
        assertEquals(4, limiter.blockedCount());
    }

    @Test
    void reloadResetsBucketsButPreservesBlockedCountAndGroupsUnknownAddresses() {
        var limiter = new RateLimiter(true, 1, () -> 0);
        assertTrue(limiter.tryAcquire(null));
        assertFalse(limiter.tryAcquire("  "));
        assertFalse(limiter.tryAcquire("unknown"));
        limiter.reconfigure(true, 2);
        assertTrue(limiter.isEnabled());
        assertEquals(2, limiter.requestsPerSecond());
        assertTrue(limiter.tryAcquire(null));
        assertTrue(limiter.tryAcquire(null));
        assertFalse(limiter.tryAcquire(null));
        limiter.reconfigure(false, 1);
        assertFalse(limiter.isEnabled());
        for (int i = 0; i < 3; i++) assertTrue(limiter.tryAcquire("x"));
        limiter.reconfigure(true, 0);
        assertTrue(limiter.tryAcquire("x"));
        assertEquals(3, limiter.blockedCount());
    }

    @Test
    void defaultClockAllowsAnInitialRequest() {
        assertTrue(new RateLimiter(true, 1).tryAcquire("fresh"));
        assertTrue(new RateLimiter(true, 1, null).tryAcquire("fresh"));
    }

    @Test
    void pruningDropsOnlyClientsIdleLongerThanOneMinuteAboveThreshold() throws ReflectiveOperationException {
        var now = new AtomicLong();
        var limiter = new RateLimiter(true, 1, now::get);
        // A stale bucket and a fresh bucket both have full quota. Inspect retention
        // separately so a disabled cleanup pass cannot masquerade as a refill.
        var field = RateLimiter.class.getDeclaredField("buckets");
        field.setAccessible(true);
        var clients = (Map<?, ?>) field.get(limiter);
        for (int i = 0; i < 4095; i++) assertTrue(limiter.tryAcquire("idle-" + i));
        now.set(1);
        assertTrue(limiter.tryAcquire("boundary"));
        now.set(60_000_000_001L);
        assertTrue(limiter.tryAcquire("active"));
        assertEquals(4097, clients.size());
        assertFalse(limiter.tryAcquire("active"));
        assertEquals(2, clients.size());
        assertTrue(clients.containsKey("boundary"));
        assertTrue(limiter.tryAcquire("idle-0"));
    }
}
