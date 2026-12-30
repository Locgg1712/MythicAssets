package dev.mythicassets.core.bbmodel;

import dev.mythicassets.core.model.BbModelDefinition;
import dev.mythicassets.core.model.ValidationIssue;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Offline Blockbench {@code .bbmodel} export auditor that flags common Minecraft resource-pack
 * and display-entity compatibility issues before packaging or deployment.
 */
public final class BbModelExportValidator {

    private static final double MIN_COORD = -16.0;
    private static final double MAX_COORD = 32.0;
    private static final int MAX_RECOMMENDED_RESOLUTION = 256;
    private static final double MAX_SCALE = 8.0;
    private static final double ROT_EPS = 1e-6;

    private BbModelExportValidator() {
    }

    public static List<ValidationIssue> audit(BbModelDocument doc, BbModelDefinition def, String sourcePath) {
        String path = (sourcePath == null || sourcePath.isBlank())
            ? (def != null ? def.sourcePath() : "<bbmodel>")
            : sourcePath;
        List<ValidationIssue> issues = new ArrayList<>();
        if (doc == null) {
            issues.add(ValidationIssue.withRemediation(
                "BB_MISSING_DOCUMENT",
                ValidationIssue.Severity.ERROR,
                path,
                "document",
                "Không tìm thấy dữ liệu Blockbench (.bbmodel) đã phân tích.",
                "null",
                "guardian_golem.bbmodel",
                "Chạy /ma validate hoặc kiểm tra lại đường dẫn file .bbmodel."
            ));
            return List.copyOf(issues);
        }

        BbModelDocument.BbResolution res = doc.resolution();
        if (!isPowerOfTwo(res.width()) || !isPowerOfTwo(res.height())) {
            issues.add(ValidationIssue.withRemediation(
                "BB_NON_POT_RESOLUTION",
                ValidationIssue.Severity.WARNING,
                path,
                "resolution",
                "Độ phân giải texture không phải lũy thừa của 2, có thể gây lỗi mipmap.",
                res.width() + "x" + res.height(),
                "16x16, 32x32, 64x64, 128x128",
                "Chỉnh kích thước texture về lũy thừa của 2 trong Blockbench."
            ));
        }
        if (res.width() > MAX_RECOMMENDED_RESOLUTION || res.height() > MAX_RECOMMENDED_RESOLUTION) {
            issues.add(ValidationIssue.withRemediation(
                "BB_HIGH_RESOLUTION",
                ValidationIssue.Severity.WARNING,
                path,
                "resolution",
                "Độ phân giải texture vượt ngưỡng khuyến nghị 256px, có thể tốn VRAM client.",
                res.width() + "x" + res.height(),
                "<= 256x256",
                "Giảm kích thước atlas hoặc tách model thành nhiều texture nhỏ."
            ));
        }

        for (Map.Entry<String, BbModelDocument.BbCube> entry : doc.cubes().entrySet()) {
            BbModelDocument.BbCube cube = entry.getValue();
            String field = "elements." + cube.name();
            double[] from = cube.from();
            double[] to = cube.to();
            if (isOutOfBounds(from) || isOutOfBounds(to)) {
                issues.add(ValidationIssue.withRemediation(
                    "BB_CUBE_OUT_OF_BOUNDS",
                    ValidationIssue.Severity.WARNING,
                    path,
                    field,
                    "Cube vượt giới hạn chuẩn [-16, 32] của Minecraft item/block model.",
                    vecStr(from) + " -> " + vecStr(to),
                    "from/to trong khoảng [-16, 32]",
                    "Thu gọn tọa độ cube hoặc dùng bone scale thay thế."
                ));
            }
            double[] rot = cube.rotation();
            int nonZeroAxes = 0;
            for (double v : rot) {
                if (Math.abs(v) > ROT_EPS) {
                    nonZeroAxes++;
                }
            }
            if (nonZeroAxes > 1) {
                issues.add(ValidationIssue.withRemediation(
                    "BB_MULTI_AXIS_ROTATION",
                    ValidationIssue.Severity.WARNING,
                    path,
                    field + ".rotation",
                    "Cube xoay trên nhiều trục cùng lúc; JSON model vanilla chỉ hỗ trợ 1 trục xoay mỗi cube.",
                    vecStr(rot),
                    "[0, 22.5, 0]",
                    "Đưa phần xoay đa trục lên bone/group thay vì trực tiếp trên cube."
                ));
            }
        }

        for (String unsupported : doc.unsupportedFeatures()) {
            issues.add(ValidationIssue.withRemediation(
                "BB_UNSUPPORTED_FEATURE",
                ValidationIssue.Severity.WARNING,
                path,
                "unsupportedFeatures",
                "Model dùng tính năng Blockbench chưa được hỗ trợ đầy đủ.",
                unsupported,
                "box/bone keyframes (linear/step/catmullrom)",
                "Loại bỏ hoặc nướng (bake) hiệu ứng trước khi xuất."
            ));
        }

        if (def != null) {
            if (!Double.isFinite(def.scale()) || def.scale() <= 0.0 || def.scale() > MAX_SCALE) {
                issues.add(ValidationIssue.withRemediation(
                    "BB_INVALID_SCALE",
                    ValidationIssue.Severity.ERROR,
                    path,
                    "scale",
                    "Tỷ lệ model (scale) nằm ngoài phạm vi hợp lệ (0, 8.0].",
                    String.valueOf(def.scale()),
                    "1.0",
                    "Đặt scale trong khoảng 0.1 đến 8.0."
                ));
            }
            if (def.anchors().isEmpty()) {
                issues.add(ValidationIssue.withRemediation(
                    "BB_NO_ANCHORS",
                    ValidationIssue.Severity.WARNING,
                    path,
                    "anchors",
                    "Model chưa khai báo anchor (head/mount/hitbox/weapon).",
                    "{}",
                    "anchors: { head: head_bone }",
                    "Thêm ít nhất 1 anchor để hỗ trợ gắn VFX/mount/nameplate chính xác."
                ));
            }
        }

        return List.copyOf(issues);
    }

    public static String formatAuditSummary(String modelId, List<ValidationIssue> issues) {
        long errors = issues.stream().filter(i -> i.severity() == ValidationIssue.Severity.ERROR).count();
        long warnings = issues.stream().filter(i -> i.severity() == ValidationIssue.Severity.WARNING).count();
        StringBuilder sb = new StringBuilder();
        sb.append("[MythicAssets] BBModel audit ").append(modelId)
            .append(": ").append(errors).append(" lỗi, ").append(warnings).append(" cảnh báo");
        for (ValidationIssue issue : issues) {
            sb.append("\n- [").append(issue.severity()).append("] ").append(issue.code())
                .append(" (").append(issue.fieldPath()).append("): ").append(issue.message());
        }
        return sb.toString();
    }

    private static boolean isPowerOfTwo(int n) {
        return n > 0 && (n & (n - 1)) == 0;
    }

    private static boolean isOutOfBounds(double[] v) {
        for (double c : v) {
            if (!Double.isFinite(c) || c < MIN_COORD || c > MAX_COORD) {
                return true;
            }
        }
        return false;
    }

    private static String vecStr(double[] v) {
        return "[" + v[0] + ", " + v[1] + ", " + v[2] + "]";
    }
}
