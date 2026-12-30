package dev.mythicassets.core.catalog;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.InvalidKeyException;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Objects;

/**
 * Deterministic HMAC-SHA256 signer and constant-time verifier for packaged content-pack bundles.
 */
public final class CatalogBundleSigner {

    public static final String ALGORITHM = "HmacSHA256";
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();

    public record SignedBundleManifest(
        String packId,
        String version,
        String sha256,
        String keyId,
        String algorithm,
        String signatureHex,
        long signedAtEpochMs
    ) {
    }

    private CatalogBundleSigner() {
    }

    public static SignedBundleManifest sign(
        String packId,
        String version,
        byte[] bundleBytes,
        String keyId,
        byte[] secretKey,
        long signedAtEpochMs
    ) {
        if (packId == null || packId.isBlank()) {
            throw new IllegalArgumentException("packId must not be blank");
        }
        if (version == null || version.isBlank()) {
            throw new IllegalArgumentException("version must not be blank");
        }
        if (keyId == null || keyId.isBlank()) {
            throw new IllegalArgumentException("keyId must not be blank");
        }
        Objects.requireNonNull(bundleBytes, "bundleBytes");
        if (secretKey == null || secretKey.length == 0) {
            throw new IllegalArgumentException("secretKey must not be empty");
        }
        String sha256 = PackCatalogIndex.sha256Hex(bundleBytes);
        String payload = canonicalPayload(packId, version, sha256, keyId, signedAtEpochMs);
        String signatureHex = HexFormat.of().formatHex(hmacSha256(payload, secretKey));
        return new SignedBundleManifest(packId, version, sha256, keyId, ALGORITHM, signatureHex, signedAtEpochMs);
    }

    public static boolean verify(SignedBundleManifest manifest, byte[] bundleBytes, byte[] secretKey) {
        if (manifest == null || bundleBytes == null || secretKey == null || secretKey.length == 0) {
            return false;
        }
        if (manifest.packId() == null || manifest.packId().isBlank()
            || manifest.version() == null || manifest.version().isBlank()
            || manifest.keyId() == null || manifest.keyId().isBlank()
            || manifest.sha256() == null || manifest.sha256().isBlank()
            || manifest.signatureHex() == null || manifest.signatureHex().isBlank()) {
            return false;
        }
        if (!ALGORITHM.equals(manifest.algorithm())) {
            return false;
        }
        String actualSha = PackCatalogIndex.sha256Hex(bundleBytes);
        if (!actualSha.equalsIgnoreCase(manifest.sha256())) {
            return false;
        }
        byte[] providedSig;
        try {
            providedSig = HexFormat.of().parseHex(manifest.signatureHex());
        } catch (IllegalArgumentException ex) {
            return false;
        }
        String payload = canonicalPayload(
            manifest.packId(), manifest.version(), manifest.sha256(), manifest.keyId(), manifest.signedAtEpochMs()
        );
        byte[] expectedSig = hmacSha256(payload, secretKey);
        return MessageDigest.isEqual(expectedSig, providedSig);
    }

    public static String toJson(SignedBundleManifest manifest) {
        Objects.requireNonNull(manifest, "manifest");
        return GSON.toJson(manifest);
    }

    public static SignedBundleManifest fromJson(String json) {
        if (json == null || json.isBlank()) {
            throw new IllegalArgumentException("Manifest JSON must not be blank");
        }
        return GSON.fromJson(json, SignedBundleManifest.class);
    }

    private static String canonicalPayload(
        String packId,
        String version,
        String sha256,
        String keyId,
        long signedAtEpochMs
    ) {
        return packId + "\n" + version + "\n" + sha256.toLowerCase(java.util.Locale.ROOT)
            + "\n" + keyId + "\n" + signedAtEpochMs;
    }

    private static byte[] hmacSha256(String payload, byte[] secretKey) {
        try {
            Mac mac = Mac.getInstance(ALGORITHM);
            mac.init(new SecretKeySpec(secretKey, ALGORITHM));
            return mac.doFinal(payload.getBytes(StandardCharsets.UTF_8));
        } catch (NoSuchAlgorithmException | InvalidKeyException ex) {
            throw new IllegalStateException("Unable to compute HMAC-SHA256", ex);
        }
    }
}
