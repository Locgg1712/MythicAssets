package dev.mythicassets.core.emoji;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import dev.mythicassets.core.loader.PackLoader;
import dev.mythicassets.core.model.ErrorCodes;
import dev.mythicassets.core.model.TtfFontDefinition;
import dev.mythicassets.core.model.ValidationIssue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import java.util.Optional;

/**
 * Validates and packages TrueType/OpenType font binaries ({@code .ttf}, {@code .otf}) into
 * deterministic Minecraft resource-pack font definitions ({@code assets/<ns>/font/<id>.json}).
 */
public final class TtfFontPackager {

    public static final long DEFAULT_MAX_FONT_BYTES = 16L * 1024L * 1024L;
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();

    public record PackagedTtfFont(
        String fontJsonPath,
        byte[] fontJsonBytes,
        String binaryAssetPath,
        byte[] binaryBytes
    ) {
    }

    private TtfFontPackager() {
    }

    /**
     * Checks that the given binary begins with a recognized SFNT/TTC font header:
     * {@code 0x00010000} (TrueType), {@code OTTO} (CFF/OpenType), {@code true}, {@code typ1},
     * or {@code ttcf} (TrueType Collection).
     */
    public static boolean isValidTtfOrOtfHeader(byte[] bytes) {
        if (bytes == null || bytes.length < 12) {
            return false;
        }
        int b0 = bytes[0] & 0xFF;
        int b1 = bytes[1] & 0xFF;
        int b2 = bytes[2] & 0xFF;
        int b3 = bytes[3] & 0xFF;
        if (b0 == 0x00 && b1 == 0x01 && b2 == 0x00 && b3 == 0x00) {
            return true;
        }
        String tag = new String(new byte[]{bytes[0], bytes[1], bytes[2], bytes[3]}, StandardCharsets.US_ASCII);
        return "OTTO".equals(tag) || "true".equals(tag) || "typ1".equals(tag) || "ttcf".equals(tag);
    }

    public static Optional<PackagedTtfFont> packageFont(
        TtfFontDefinition def,
        Path packDir,
        long maxBytes,
        List<ValidationIssue> issues
    ) {
        if (def == null) {
            return Optional.empty();
        }
        String field = "ttf_fonts." + def.id().path();
        String source = def.sourceFile();
        String rawFile = def.file().replace('\\', '/').trim();
        if (rawFile.startsWith("/") || rawFile.contains("..")) {
            issues.add(ValidationIssue.withRemediation(
                ErrorCodes.E_TTF_FONT_INVALID, ValidationIssue.Severity.ERROR, source, field + ".file",
                "Đường dẫn font chứa traversal hoặc đường dẫn tuyệt đối.",
                rawFile, "fonts/custom.ttf", "Dùng đường dẫn tương đối nằm trong thư mục pack."
            ));
            return Optional.empty();
        }
        String lower = rawFile.toLowerCase(Locale.ROOT);
        if (!lower.endsWith(".ttf") && !lower.endsWith(".otf")) {
            issues.add(ValidationIssue.withRemediation(
                ErrorCodes.E_TTF_FONT_INVALID, ValidationIssue.Severity.ERROR, source, field + ".file",
                "Chỉ hỗ trợ tệp font .ttf hoặc .otf.",
                rawFile, "fonts/custom.ttf", "Chuyển đổi hoặc đổi tên tệp font đúng định dạng .ttf/.otf."
            ));
            return Optional.empty();
        }
        Path resolved = PackLoader.resolveSafe(packDir, rawFile);
        if (resolved == null || !Files.isRegularFile(resolved)) {
            issues.add(ValidationIssue.withRemediation(
                ErrorCodes.E_TTF_FONT_INVALID, ValidationIssue.Severity.ERROR, source, field + ".file",
                "Không tìm thấy tệp font trong pack: " + rawFile,
                rawFile, "fonts/custom.ttf", "Đặt tệp font vào trong thư mục pack trước khi build."
            ));
            return Optional.empty();
        }
        long effectiveMax = maxBytes <= 0 ? DEFAULT_MAX_FONT_BYTES : maxBytes;
        byte[] bytes;
        try {
            long size = Files.size(resolved);
            if (size == 0) {
                issues.add(ValidationIssue.withRemediation(
                    ErrorCodes.E_TTF_FONT_INVALID, ValidationIssue.Severity.ERROR, source, field + ".file",
                    "Tệp font rỗng (0 byte).",
                    rawFile, "> 12 bytes", "Cung cấp tệp TrueType/OpenType hợp lệ."
                ));
                return Optional.empty();
            }
            if (size > effectiveMax) {
                issues.add(ValidationIssue.withRemediation(
                    ErrorCodes.E_TTF_FONT_INVALID, ValidationIssue.Severity.ERROR, source, field + ".file",
                    "Tệp font vượt giới hạn dung lượng (" + size + " > " + effectiveMax + " bytes).",
                    size + " bytes", "<= " + effectiveMax + " bytes", "Rút gọn bộ ký tự (subset) của font."
                ));
                return Optional.empty();
            }
            bytes = Files.readAllBytes(resolved);
        } catch (IOException ex) {
            issues.add(ValidationIssue.error(
                ErrorCodes.E_IO_ERROR, source, field + ".file",
                "Không thể đọc tệp font: " + ex.getMessage()
            ));
            return Optional.empty();
        }

        if (!isValidTtfOrOtfHeader(bytes)) {
            issues.add(ValidationIssue.withRemediation(
                ErrorCodes.E_TTF_FONT_INVALID, ValidationIssue.Severity.ERROR, source, field + ".file",
                "Header nhị phân của tệp font không đúng chuẩn SFNT (.ttf/.otf).",
                rawFile, "0x00010000 / OTTO / ttcf", "Xuất lại tệp font chuẩn TrueType hoặc OpenType."
            ));
            return Optional.empty();
        }

        String ns = def.id().namespace();
        String normFile = normalizeFontAssetName(rawFile, ns);
        if (normFile.isBlank() || normFile.contains("..")) {
            issues.add(ValidationIssue.error(
                ErrorCodes.E_TTF_FONT_INVALID, source, field + ".file",
                "Tên tệp font sau chuẩn hóa không hợp lệ: " + rawFile
            ));
            return Optional.empty();
        }

        String binaryAssetPath = "assets/" + ns + "/font/" + normFile;
        String fontJsonPath = "assets/" + ns + "/font/" + def.id().path() + ".json";

        JsonObject provider = new JsonObject();
        provider.addProperty("type", "ttf");
        provider.addProperty("file", ns + ":" + normFile);
        JsonArray shift = new JsonArray();
        shift.add(def.shiftX());
        shift.add(def.shiftY());
        provider.add("shift", shift);
        provider.addProperty("size", def.size());
        provider.addProperty("oversample", def.oversample());
        if (!def.skip().isEmpty()) {
            provider.addProperty("skip", def.skip());
        }

        JsonArray providers = new JsonArray();
        providers.add(provider);
        if (def.includeDefaultFallback()) {
            JsonObject ref = new JsonObject();
            ref.addProperty("type", "reference");
            ref.addProperty("id", "minecraft:default");
            providers.add(ref);
        }

        JsonObject root = new JsonObject();
        root.add("providers", providers);
        return Optional.of(new PackagedTtfFont(
            fontJsonPath,
            GSON.toJson(root).getBytes(StandardCharsets.UTF_8),
            binaryAssetPath,
            bytes
        ));
    }

    private static String normalizeFontAssetName(String rawFile, String ns) {
        String s = rawFile.replace('\\', '/');
        String assetPrefix = "assets/" + ns + "/font/";
        if (s.startsWith(assetPrefix)) {
            s = s.substring(assetPrefix.length());
        } else if (s.startsWith("fonts/")) {
            s = s.substring("fonts/".length());
        } else if (s.startsWith("font/")) {
            s = s.substring("font/".length());
        }
        return s.toLowerCase(Locale.ROOT);
    }
}
