package dev.mythicassets.core.catalog;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.reflect.TypeToken;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.lang.reflect.Type;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/**
 * Self-hosted pack catalog index with strict archive integrity and no-executable-code enforcement.
 */
public final class PackCatalogIndex {

    public record CatalogEntry(
        String id,
        String version,
        String author,
        String license,
        List<String> dependencies,
        List<String> namespaces,
        List<String> requiredRenderers,
        String sha256,
        String previewPath,
        String uninstallNotes,
        boolean revoked
    ) {
        public CatalogEntry {
            dependencies = dependencies == null ? List.of() : List.copyOf(dependencies);
            namespaces = namespaces == null ? List.of() : List.copyOf(namespaces);
            requiredRenderers = requiredRenderers == null ? List.of() : List.copyOf(requiredRenderers);
        }
    }

    public record ArchiveCheckResult(boolean valid, String reason) {
    }

    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();
    private static final Type LIST_TYPE = new TypeToken<List<CatalogEntry>>() {}.getType();
    private static final Set<String> FORBIDDEN_EXTENSIONS = Set.of(".class", ".jar", ".sh", ".bat", ".exe", ".ps1");

    private PackCatalogIndex() {
    }

    public static List<CatalogEntry> load(Path file) throws IOException {
        if (file == null || !Files.isRegularFile(file)) {
            return List.of();
        }
        List<CatalogEntry> parsed = GSON.fromJson(Files.readString(file, StandardCharsets.UTF_8), LIST_TYPE);
        return parsed == null ? List.of() : List.copyOf(parsed);
    }

    public static void save(Path file, List<CatalogEntry> entries) throws IOException {
        Files.createDirectories(file.toAbsolutePath().getParent());
        Files.writeString(file, GSON.toJson(entries == null ? List.of() : entries), StandardCharsets.UTF_8);
    }

    public static ArchiveCheckResult verifyArchiveIntegrity(CatalogEntry entry, byte[] zipBytes) {
        if (entry == null) {
            return new ArchiveCheckResult(false, "Thiếu thông tin gói trong danh mục.");
        }
        if (entry.revoked()) {
            return new ArchiveCheckResult(false, "Gói '" + entry.id() + "' đã bị thu hồi.");
        }
        if (zipBytes == null || zipBytes.length < 4 || zipBytes[0] != 'P' || zipBytes[1] != 'K') {
            return new ArchiveCheckResult(false, "Tệp ZIP không hợp lệ hoặc bị hỏng.");
        }
        String actualSha = sha256Hex(zipBytes);
        if (entry.sha256() != null && !entry.sha256().isBlank()
            && !entry.sha256().equalsIgnoreCase(actualSha)) {
            return new ArchiveCheckResult(false, "Sai lệch SHA-256 cho '" + entry.id() + "'.");
        }
        int entryCount = 0;
        try (ZipInputStream zis = new ZipInputStream(new ByteArrayInputStream(zipBytes))) {
            ZipEntry ze;
            while ((ze = zis.getNextEntry()) != null) {
                entryCount++;
                String lower = ze.getName().toLowerCase(Locale.ROOT);
                for (String ext : FORBIDDEN_EXTENSIONS) {
                    if (lower.endsWith(ext)) {
                        return new ArchiveCheckResult(false, "Phát hiện tệp thực thi bị cấm trong content pack: " + ze.getName());
                    }
                }
            }
        } catch (IOException ex) {
            return new ArchiveCheckResult(false, "Không thể đọc cấu trúc ZIP: " + ex.getMessage());
        }
        if (entryCount == 0) {
            return new ArchiveCheckResult(false, "Tệp ZIP rỗng.");
        }
        return new ArchiveCheckResult(true, "OK");
    }

    public static String sha256Hex(byte[] bytes) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException("SHA-256 unavailable", ex);
        }
    }
}
