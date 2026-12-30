package dev.mythicassets.core.i18n;

import java.text.MessageFormat;
import java.util.Locale;
import java.util.Map;

/**
 * Built-in bilingual (VI/EN) message catalog with deterministic fallback:
 * active locale -> en -> [missing:key]. Never throws on missing keys or format errors.
 */
public final class MessageCatalog {

    private static final Map<String, String> VI = Map.ofEntries(
        Map.entry("status.ready", "MythicAssets {0} sẵn sàng | build={1} | delivery={2}"),
        Map.entry("error.no_permission", "Bạn không có quyền: {0}"),
        Map.entry("diag.header", "Báo cáo chẩn đoán MythicAssets (đã ẩn thông tin nhạy cảm)"),
        Map.entry("diag.saved", "Đã xuất báo cáo chẩn đoán vào {0}"),
        Map.entry("catalog.empty", "Danh mục pack hiện chưa có gói nào."),
        Map.entry("catalog.header", "Danh mục pack ({0} gói):"),
        Map.entry("catalog.impact.ok", "Có thể gỡ gói {0} an toàn (không có gói phụ thuộc)."),
        Map.entry("catalog.impact.blocked", "Gỡ {0} sẽ ảnh hưởng đến các gói: {1}"),
        Map.entry("compat.too_new", "Định dạng dữ liệu v{0} mới hơn bản plugin hiện tại (v{1}). Đã dừng ghi để tránh hỏng dữ liệu.")
    );

    private static final Map<String, String> EN = Map.ofEntries(
        Map.entry("status.ready", "MythicAssets {0} ready | build={1} | delivery={2}"),
        Map.entry("error.no_permission", "Missing permission: {0}"),
        Map.entry("diag.header", "MythicAssets Diagnostic Report (redacted)"),
        Map.entry("diag.saved", "Saved diagnostic bundle to {0}"),
        Map.entry("catalog.empty", "Pack catalog is currently empty."),
        Map.entry("catalog.header", "Pack catalog ({0} entries):"),
        Map.entry("catalog.impact.ok", "Safe to uninstall {0} (no dependents)."),
        Map.entry("catalog.impact.blocked", "Uninstalling {0} affects dependent packs: {1}"),
        Map.entry("compat.too_new", "Data format v{0} is newer than this plugin supports (v{1}). Refusing writes to prevent data loss.")
    );

    private final String language;

    public MessageCatalog(String language) {
        this.language = normalizeLanguage(language);
    }

    public String language() {
        return language;
    }

    public String format(String key, Object... args) {
        String template = resolveTemplate(key);
        if (template == null) {
            return "[missing:" + key + "]";
        }
        if (args == null || args.length == 0) {
            return template;
        }
        try {
            return MessageFormat.format(template, args);
        } catch (IllegalArgumentException ex) {
            return template;
        }
    }

    private String resolveTemplate(String key) {
        if (key == null) {
            return null;
        }
        if ("vi".equals(language)) {
            String vi = VI.get(key);
            if (vi != null) {
                return vi;
            }
        }
        return EN.get(key);
    }

    public static String normalizeLanguage(String raw) {
        if (raw == null) {
            return "vi";
        }
        String lower = raw.trim().toLowerCase(Locale.ROOT);
        return lower.startsWith("en") ? "en" : "vi";
    }
}
