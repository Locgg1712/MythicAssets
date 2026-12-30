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
import java.util.ArrayList;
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

    public record CatalogLoadResult(boolean ok, List<CatalogEntry> entries, List<String> errors) {
    }

    public static CatalogLoadResult loadValidated(Path file) {
        if (file == null || !Files.isRegularFile(file)) {
            return new CatalogLoadResult(true, List.of(), List.of());
        }
        String fileName = file.getFileName().toString();
        String raw;
        try {
            raw = Files.readString(file, StandardCharsets.UTF_8);
        } catch (IOException ex) {
            return new CatalogLoadResult(false, List.of(), List.of(fileName + ": lỗi đọc tệp — " + ex.getMessage()));
        }
        if (raw.isBlank()) {
            return new CatalogLoadResult(true, List.of(), List.of());
        }
        com.google.gson.JsonElement root;
        try {
            root = com.google.gson.JsonParser.parseString(raw);
        } catch (com.google.gson.JsonParseException ex) {
            return new CatalogLoadResult(false, List.of(), List.of(fileName + ": JSON không hợp lệ — " + ex.getMessage()));
        }
        if (!root.isJsonArray()) {
            return new CatalogLoadResult(false, List.of(), List.of(fileName + ": gốc JSON phải là mảng []"));
        }
        List<CatalogEntry> entries = new ArrayList<>();
        List<String> errors = new ArrayList<>();
        java.util.Set<String> seenIds = new java.util.LinkedHashSet<>();
        com.google.gson.JsonArray arr = root.getAsJsonArray();
        for (int i = 0; i < arr.size(); i++) {
            com.google.gson.JsonElement el = arr.get(i);
            if (!el.isJsonObject()) {
                errors.add(fileName + "[" + i + "]: mục phải là JSON object.");
                continue;
            }
            CatalogEntry parsed;
            try {
                parsed = GSON.fromJson(el, CatalogEntry.class);
            } catch (com.google.gson.JsonParseException ex) {
                errors.add(fileName + "[" + i + "]: sai kiểu trường — " + ex.getMessage());
                continue;
            }
            if (parsed == null || parsed.id() == null || parsed.id().isBlank()) {
                errors.add(fileName + "[" + i + "]: thiếu trường bắt buộc 'id'.");
                continue;
            }
            if (!seenIds.add(parsed.id())) {
                errors.add(fileName + "[" + i + "]: trùng ID gói '" + parsed.id() + "'.");
                continue;
            }
            entries.add(parsed);
        }
        if (!errors.isEmpty()) {
            return new CatalogLoadResult(false, List.of(), List.copyOf(errors));
        }
        return new CatalogLoadResult(true, List.copyOf(entries), List.of());
    }

    public static List<CatalogEntry> load(Path file) throws IOException {
        CatalogLoadResult res = loadValidated(file);
        if (!res.ok()) {
            throw new IOException(String.join("; ", res.errors()));
        }
        return res.entries();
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
