package dev.mythicassets.core.zip;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.mythicassets.core.model.ErrorCodes;
import dev.mythicassets.core.model.ValidationIssue;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Enumeration;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * Safely reads external ZIP archives (e.g., BetterModel exports), enforcing byte-level
 * limits during decompression, rejecting path traversal, duplicates, and unsupported overlays.
 */
public final class SafeZipReader {

    public record ZipReadResult(Map<String, byte[]> entries, List<ValidationIssue> issues) {
        public boolean isOk() {
            return issues.stream().noneMatch(i -> i.severity() == ValidationIssue.Severity.ERROR);
        }
    }

    private SafeZipReader() {
    }

    public static ZipReadResult read(Path zipPath, ZipSafetyLimits limits) {
        String source = zipPath.getFileName() == null ? zipPath.toString() : zipPath.getFileName().toString();
        Map<String, byte[]> result = new LinkedHashMap<>();
        List<ValidationIssue> issues = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        long totalBytes = 0L;
        int fileCount = 0;

        try (ZipFile zipFile = new ZipFile(zipPath.toFile())) {
            Enumeration<? extends ZipEntry> entries = zipFile.entries();
            byte[] buffer = new byte[8192];

            while (entries.hasMoreElements()) {
                ZipEntry entry = entries.nextElement();
                String name = entry.getName();

                if (!isSafeEntryPath(name)) {
                    issues.add(ValidationIssue.error(
                        ErrorCodes.E_ZIP_UNSAFE, source, name,
                        "Đường dẫn ZIP không an toàn: " + name
                    ));
                    continue;
                }

                if (entry.isDirectory()) {
                    continue;
                }

                if (!seen.add(name)) {
                    issues.add(ValidationIssue.error(
                        ErrorCodes.E_ZIP_UNSAFE, source, name,
                        "ZIP chứa mục trùng lặp: " + name
                    ));
                    continue;
                }

                fileCount++;
                if (fileCount > limits.maxFiles()) {
                    issues.add(ValidationIssue.error(
                        ErrorCodes.E_ZIP_UNSAFE, source, name,
                        "ZIP vượt giới hạn số lượng file (" + limits.maxFiles() + ")."
                    ));
                    return new ZipReadResult(Map.of(), issues);
                }

                ByteArrayOutputStream out = new ByteArrayOutputStream();
                long entryBytes = 0L;
                try (InputStream in = zipFile.getInputStream(entry)) {
                    int read;
                    while ((read = in.read(buffer)) != -1) {
                        entryBytes += read;
                        totalBytes += read;
                        if (entryBytes > limits.maxSingleFileBytes()) {
                            issues.add(ValidationIssue.error(
                                ErrorCodes.E_ZIP_UNSAFE, source, name,
                                "File trong ZIP vượt kích thước tối đa (" + limits.maxSingleFileBytes() + " bytes)."
                            ));
                            return new ZipReadResult(Map.of(), issues);
                        }
                        if (totalBytes > limits.maxTotalUncompressedBytes()) {
                            issues.add(ValidationIssue.error(
                                ErrorCodes.E_ZIP_UNSAFE, source, name,
                                "Tổng dung lượng giải nén ZIP vượt giới hạn (" + limits.maxTotalUncompressedBytes() + " bytes)."
                            ));
                            return new ZipReadResult(Map.of(), issues);
                        }
                        out.write(buffer, 0, read);
                    }
                }

                long compressed = entry.getCompressedSize();
                if (compressed > 0 && entryBytes > 1024L) {
                    double ratio = (double) entryBytes / (double) compressed;
                    if (ratio > limits.maxCompressionRatio()) {
                        issues.add(ValidationIssue.error(
                            ErrorCodes.E_ZIP_UNSAFE, source, name,
                            String.format("Tỷ lệ nén bất thường (%.1fx > %.1fx) cho %s.", ratio, limits.maxCompressionRatio(), name)
                        ));
                        return new ZipReadResult(Map.of(), issues);
                    }
                }

                byte[] bytes = out.toByteArray();
                if ("pack.mcmeta".equals(name)) {
                    checkOverlays(source, bytes, issues);
                }
                result.put(name, bytes);
            }
        } catch (IOException ex) {
            issues.add(ValidationIssue.error(
                ErrorCodes.E_ZIP_UNSAFE, source, "",
                "Không thể đọc file ZIP: " + ex.getMessage()
            ));
            return new ZipReadResult(Map.of(), issues);
        }

        return new ZipReadResult(result, issues);
    }

    public static boolean isSafeEntryPath(String name) {
        if (name == null || name.isEmpty()) {
            return false;
        }
        if (name.startsWith("/") || name.indexOf('\\') >= 0 || name.indexOf('\0') >= 0) {
            return false;
        }
        if (name.matches("^[A-Za-z]:.*")) {
            return false;
        }
        String check = name.endsWith("/") ? name.substring(0, name.length() - 1) : name;
        String[] parts = check.split("/", -1);
        for (String part : parts) {
            if (part.isEmpty() || ".".equals(part) || "..".equals(part)) {
                return false;
            }
        }
        return true;
    }

    private static void checkOverlays(String source, byte[] bytes, List<ValidationIssue> issues) {
        try {
            JsonElement parsed = JsonParser.parseString(new String(bytes, StandardCharsets.UTF_8));
            if (parsed.isJsonObject()) {
                JsonObject obj = parsed.getAsJsonObject();
                if (obj.has("overlays")) {
                    issues.add(ValidationIssue.error(
                        ErrorCodes.E_OVERLAY_UNSUPPORTED, source, "pack.mcmeta.overlays",
                        "Pack nguồn " + source + " sử dụng 'overlays' chưa được hỗ trợ khi gộp."
                    ));
                }
            }
        } catch (Exception ex) {
            issues.add(ValidationIssue.error(
                ErrorCodes.E_ZIP_UNSAFE, source, "pack.mcmeta",
                "pack.mcmeta không hợp lệ trong " + source + ": " + ex.getMessage()
            ));
        }
    }
}
