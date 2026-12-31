package dev.mythicassets.core.compat;

import dev.mythicassets.core.MythicAssetsCore;

/**
 * Explicit compatibility contract separating plugin, API, pack schema, and player data versions.
 * Refuses writes when encountering a data format newer than this plugin can safely handle.
 */
public final class FormatCompatibilityMatrix {

    public static final String PLUGIN_VERSION = "4.0.1";
    public static final String API_VERSION = "4.0";
    public static final int PACK_SCHEMA_VERSION = MythicAssetsCore.SCHEMA_VERSION;
    public static final int DATA_FORMAT_VERSION = 3;
    public static final int MIN_READABLE_DATA_VERSION = 1;

    public enum AccessMode {
        READ_WRITE,
        REFUSE_WRITE_TOO_NEW,
        INVALID
    }

    public record CompatibilityDecision(
        AccessMode mode,
        boolean needsUpgrade,
        String message
    ) {
        public boolean canWrite() {
            return mode == AccessMode.READ_WRITE;
        }
    }

    private FormatCompatibilityMatrix() {
    }

    public static CompatibilityDecision evaluateDataVersion(int fileVersion) {
        if (fileVersion < MIN_READABLE_DATA_VERSION) {
            return new CompatibilityDecision(
                AccessMode.INVALID,
                false,
                "Phiên bản dữ liệu không hợp lệ (" + fileVersion + "). Yêu cầu >= " + MIN_READABLE_DATA_VERSION + "."
            );
        }
        if (fileVersion > DATA_FORMAT_VERSION) {
            return new CompatibilityDecision(
                AccessMode.REFUSE_WRITE_TOO_NEW,
                false,
                "Định dạng dữ liệu v" + fileVersion + " mới hơn plugin hiện tại (v" + DATA_FORMAT_VERSION
                    + "). Đã dừng ghi để bảo vệ dữ liệu — hãy nâng cấp plugin hoặc khôi phục bản sao lưu phù hợp."
            );
        }
        boolean needsUpgrade = fileVersion < DATA_FORMAT_VERSION;
        String msg = needsUpgrade
            ? "Có thể nâng cấp dữ liệu từ v" + fileVersion + " lên v" + DATA_FORMAT_VERSION + "."
            : "Định dạng dữ liệu v" + fileVersion + " đã tương thích hiện hành.";
        return new CompatibilityDecision(AccessMode.READ_WRITE, needsUpgrade, msg);
    }
}
