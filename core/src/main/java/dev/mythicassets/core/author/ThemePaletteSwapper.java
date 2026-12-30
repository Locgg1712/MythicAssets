package dev.mythicassets.core.author;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * Pure Java theme/palette recolor utility allowing authors to clone a pack
 * (for example Shadowmancer) into a new visual theme (Ice, Solar, Emerald, or custom
 * hex mappings) while preserving namespace and every logical asset ID.
 */
public final class ThemePaletteSwapper {

    private static final Pattern HEX_COLOR = Pattern.compile("#[0-9A-Fa-f]{6}");

    public enum ThemePreset {
        ICE(orderedMap(
            "#8A2BE2", "#38BDF8",
            "#A855F7", "#7DD3FC",
            "#6B21A8", "#0369A1",
            "#C084FC", "#BAE6FD",
            "#4B0082", "#0C4A6E",
            "#9333EA", "#0EA5E9",
            "#7E22CE", "#0284C7",
            "#9B59B6", "#38BDF8",
            "#6C3483", "#0369A1",
            "#D2B4DE", "#E0F2FE"
        )),
        SOLAR(orderedMap(
            "#8A2BE2", "#F59E0B",
            "#A855F7", "#FBBF24",
            "#6B21A8", "#B45309",
            "#C084FC", "#FDE68A",
            "#4B0082", "#78350F",
            "#9333EA", "#D97706",
            "#7E22CE", "#EA580C",
            "#9B59B6", "#F59E0B",
            "#6C3483", "#B45309",
            "#D2B4DE", "#FEF3C7"
        )),
        EMERALD(orderedMap(
            "#8A2BE2", "#10B981",
            "#A855F7", "#34D399",
            "#6B21A8", "#047857",
            "#C084FC", "#A7F3D0",
            "#4B0082", "#064E3B",
            "#9333EA", "#059669",
            "#7E22CE", "#0D9488",
            "#9B59B6", "#10B981",
            "#6C3483", "#047857",
            "#D2B4DE", "#D1FAE5"
        ));

        private final Map<String, String> colors;

        ThemePreset(Map<String, String> colors) {
            this.colors = colors;
        }

        public Map<String, String> colors() {
            return colors;
        }
    }

    @FunctionalInterface
    interface DirectoryMover {
        void move(Path src, Path dest) throws IOException;
    }

    public record RecolorResult(
        boolean success,
        Path outputDir,
        int filesCopied,
        int colorReplacements,
        String message
    ) {
    }

    private static final Pattern VALID_NAMESPACE = Pattern.compile("[a-z0-9_.-]+");

    private ThemePaletteSwapper() {
    }

    public static Map<String, String> parseMappingSpec(String spec) {
        if (spec == null || spec.isBlank()) {
            return Map.of();
        }
        String trimmed = spec.trim();
        for (ThemePreset preset : ThemePreset.values()) {
            if (preset.name().equalsIgnoreCase(trimmed)) {
                return preset.colors();
            }
        }
        Map<String, String> map = new LinkedHashMap<>();
        for (String pair : trimmed.split(",")) {
            String[] parts = pair.trim().split("=");
            if (parts.length != 2) {
                return Map.of();
            }
            String from = normalizeHex(parts[0]);
            String to = normalizeHex(parts[1]);
            if (from == null || to == null) {
                return Map.of();
            }
            map.put(from, to);
        }
        return map.isEmpty() ? Map.of() : Collections.unmodifiableMap(map);
    }

    public static RecolorResult recolorPack(
        Path sourcePackDir,
        Path targetPackDir,
        Map<String, String> colorMap,
        boolean overwrite
    ) {
        return recolorPack(sourcePackDir, targetPackDir, colorMap, overwrite, null, ThemePaletteSwapper::defaultMove);
    }

    public static RecolorResult recolorPack(
        Path sourcePackDir,
        Path targetPackDir,
        Map<String, String> colorMap,
        boolean overwrite,
        String targetNamespace
    ) {
        return recolorPack(sourcePackDir, targetPackDir, colorMap, overwrite, targetNamespace, ThemePaletteSwapper::defaultMove);
    }

    static RecolorResult recolorPack(
        Path sourcePackDir,
        Path targetPackDir,
        Map<String, String> colorMap,
        boolean overwrite,
        String targetNamespace,
        DirectoryMover mover
    ) {
        if (sourcePackDir == null || targetPackDir == null) {
            return new RecolorResult(false, targetPackDir, 0, 0, "Thiếu đường dẫn pack nguồn hoặc đích.");
        }
        if (!Files.isDirectory(sourcePackDir) || !Files.isRegularFile(sourcePackDir.resolve("pack.yml"))) {
            return new RecolorResult(false, targetPackDir, 0, 0, "Pack nguồn không hợp lệ (thiếu pack.yml).");
        }
        if (colorMap == null || colorMap.isEmpty()) {
            return new RecolorResult(false, targetPackDir, 0, 0, "Bảng màu thay thế rỗng hoặc không hợp lệ.");
        }

        String normTargetNs = null;
        if (targetNamespace != null && !targetNamespace.isBlank()) {
            normTargetNs = targetNamespace.trim().toLowerCase(Locale.ROOT);
            if (!VALID_NAMESPACE.matcher(normTargetNs).matches()) {
                return new RecolorResult(false, targetPackDir, 0, 0,
                    "Namespace đích không hợp lệ (chỉ dùng [a-z0-9_.-]+): " + targetNamespace);
            }
        }

        Map<String, String> normalizedMap = new LinkedHashMap<>();
        for (Map.Entry<String, String> e : colorMap.entrySet()) {
            String from = normalizeHex(e.getKey());
            String to = normalizeHex(e.getValue());
            if (from == null || to == null) {
                return new RecolorResult(false, targetPackDir, 0, 0,
                    "Màu hex không hợp lệ (dùng #RRGGBB): " + e.getKey() + "=" + e.getValue());
            }
            normalizedMap.put(from, to);
        }

        Path normSrc = sourcePackDir.toAbsolutePath().normalize();
        Path normDst = targetPackDir.toAbsolutePath().normalize();
        if (normDst.equals(normSrc) || normDst.startsWith(normSrc) || normSrc.startsWith(normDst)) {
            return new RecolorResult(false, normDst, 0, 0,
                "Thư mục đích không được trùng, nằm bên trong hoặc chứa thư mục nguồn.");
        }
        if (Files.exists(normDst) && Files.isRegularFile(normDst)) {
            return new RecolorResult(false, normDst, 0, 0,
                "Đường dẫn đích đang là tệp tin, không thể ghi pack.");
        }
        Path srcParent = normSrc.getParent();
        Path dstParent = normDst.getParent();
        if (normTargetNs == null && srcParent != null && srcParent.equals(dstParent)) {
            return new RecolorResult(false, normDst, 0, 0,
                "Không thể xuất biến thể giữ nguyên namespace cạnh pack nguồn (tránh lỗi E_ID_DUPLICATE). "
                    + "Hãy xuất vào thư mục nháp khác hoặc truyền --namespace <tenMoi>.");
        }
        if (Files.exists(normDst) && !overwrite) {
            return new RecolorResult(false, normDst, 0, 0,
                "Thư mục đích đã tồn tại (dùng --overwrite để ghi đè).");
        }

        int filesCopied = 0;
        int replacements = 0;
        Path stageDir = null;
        Path backupDir = null;
        DirectoryMover activeMover = mover != null ? mover : ThemePaletteSwapper::defaultMove;
        try {
            Path parent = normDst.getParent();
            if (parent != null) {
                Files.createDirectories(parent);
            }
            stageDir = (parent != null ? parent : normDst).resolve(".recolor-staging-" + System.nanoTime());
            Files.createDirectories(stageDir);

            String origContent = Files.readString(normSrc.resolve("pack.yml"), StandardCharsets.UTF_8);
            String oldNs = extractNamespace(origContent);
            if (normTargetNs != null && oldNs != null && oldNs.equalsIgnoreCase(normTargetNs)
                && srcParent != null && srcParent.equals(dstParent)) {
                return new RecolorResult(false, normDst, 0, 0,
                    "Namespace đích trùng pack nguồn '" + oldNs + "' trong cùng thư mục packs (tránh E_ID_DUPLICATE).");
            }

            try (Stream<Path> walk = Files.walk(normSrc)) {
                for (Path p : walk.toList()) {
                    Path rel = normSrc.relativize(p);
                    Path dst = stageDir.resolve(rel);
                    if (Files.isDirectory(p)) {
                        Files.createDirectories(dst);
                    } else if (Files.isRegularFile(p)) {
                        Path dstFileParent = dst.getParent();
                        if (dstFileParent != null) {
                            Files.createDirectories(dstFileParent);
                        }
                        if (rel.toString().equals("pack.yml")) {
                            ReplaceOutcome outcome = replaceColors(origContent, normalizedMap);
                            String outText = outcome.text();
                            if (normTargetNs != null && oldNs != null && !oldNs.equalsIgnoreCase(normTargetNs)) {
                                outText = rewriteNamespace(outText, oldNs, normTargetNs);
                            }
                            Files.writeString(dst, outText, StandardCharsets.UTF_8);
                            replacements = outcome.count();
                        } else {
                            Files.copy(p, dst);
                        }
                        filesCopied++;
                    }
                }
            }

            if (Files.exists(normDst)) {
                backupDir = (parent != null ? parent : normDst).resolve(".recolor-backup-" + System.nanoTime());
                activeMover.move(normDst, backupDir);
            }
            activeMover.move(stageDir, normDst);
            stageDir = null;
            if (backupDir != null) {
                deleteQuietly(backupDir);
                backupDir = null;
            }
            String nsNote = normTargetNs != null ? " (namespace=" + normTargetNs + ")" : "";
            return new RecolorResult(true, normDst, filesCopied, replacements,
                "Đã đổi bảng màu " + filesCopied + " tệp (" + replacements + " màu thay thế)" + nsNote + " tại " + normDst.getFileName() + ".");
        } catch (IOException | RuntimeException ex) {
            if (backupDir != null && Files.exists(backupDir) && !Files.exists(normDst)) {
                try {
                    defaultMove(backupDir, normDst);
                } catch (IOException ignored) {
                }
            }
            return new RecolorResult(false, normDst, filesCopied, replacements,
                "Lỗi khi sao chép/đổi màu pack (đã giữ nguyên bản gốc): " + ex.getMessage());
        } finally {
            deleteQuietly(stageDir);
            deleteQuietly(backupDir);
        }
    }

    public static RecolorResult activateDraft(Path draftDir, Path activePackDir, Path backupRoot) {
        return activateDraft(draftDir, activePackDir, backupRoot, null, ThemePaletteSwapper::defaultMove);
    }

    public static RecolorResult activateDraft(Path draftDir, Path activePackDir, Path backupRoot, Path importsDir) {
        return activateDraft(draftDir, activePackDir, backupRoot, importsDir, ThemePaletteSwapper::defaultMove);
    }

    static RecolorResult activateDraft(Path draftDir, Path activePackDir, Path backupRoot, DirectoryMover mover) {
        return activateDraft(draftDir, activePackDir, backupRoot, null, mover);
    }

    static RecolorResult activateDraft(Path draftDir, Path activePackDir, Path backupRoot, Path importsDir, DirectoryMover mover) {
        if (draftDir == null || activePackDir == null || backupRoot == null) {
            return new RecolorResult(false, activePackDir, 0, 0, "Thiếu đường dẫn draft, pack đích hoặc backup.");
        }
        Path normDraft = draftDir.toAbsolutePath().normalize();
        Path normActive = activePackDir.toAbsolutePath().normalize();
        Path normBackupRoot = backupRoot.toAbsolutePath().normalize();
        if (!Files.isDirectory(normDraft) || !Files.isRegularFile(normDraft.resolve("pack.yml"))) {
            return new RecolorResult(false, normActive, 0, 0, "Bản nháp không hợp lệ (thiếu pack.yml): " + draftDir);
        }
        if (normDraft.equals(normActive) || normDraft.startsWith(normActive) || normActive.startsWith(normDraft)) {
            return new RecolorResult(false, normActive, 0, 0, "Đường dẫn nháp và pack đang dùng không được chồng lấn.");
        }
        Path stageParent = normActive.getParent();
        Path stageCopy = null;
        Path backupPath = null;
        DirectoryMover activeMover = mover != null ? mover : ThemePaletteSwapper::defaultMove;
        try {
            if (stageParent != null) {
                Files.createDirectories(stageParent);
            }
            stageCopy = (stageParent != null ? stageParent : normActive).resolve(".activate-staging-" + System.nanoTime());
            copyDirectory(normDraft, stageCopy);

            // Validate staged draft in the FULL server pack candidate tree (V3-04)
            String validationError = validateCandidateTree(stageParent, normActive.getFileName(), stageCopy, importsDir);
            if (validationError != null) {
                return new RecolorResult(false, normActive, 0, 0,
                    "Từ chối kích hoạt bản nháp (pack đang dùng và bản nháp đều được giữ nguyên): " + validationError);
            }

            if (Files.exists(normActive)) {
                Files.createDirectories(normBackupRoot);
                String stamp = java.time.format.DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss-SSS")
                    .withZone(java.time.ZoneOffset.UTC)
                    .format(java.time.Instant.now());
                backupPath = normBackupRoot.resolve("recolor-" + normActive.getFileName() + "-" + stamp);
                int idx = 1;
                while (Files.exists(backupPath)) {
                    backupPath = normBackupRoot.resolve("recolor-" + normActive.getFileName() + "-" + stamp + "-" + idx++);
                }
                activeMover.move(normActive, backupPath);
            }
            activeMover.move(stageCopy, normActive);
            stageCopy = null;
            String bkMsg = backupPath != null ? " (backup: " + backupPath.getFileName() + ")" : "";
            return new RecolorResult(true, normActive, 0, 0,
                "Đã kích hoạt bản nháp " + normDraft.getFileName() + " vào " + normActive.getFileName() + bkMsg + ".");
        } catch (IOException | RuntimeException ex) {
            if (backupPath != null && Files.exists(backupPath) && !Files.exists(normActive)) {
                try {
                    defaultMove(backupPath, normActive);
                } catch (IOException ignored) {
                }
            }
            return new RecolorResult(false, normActive, 0, 0,
                "Kích hoạt thất bại (đã giữ nguyên/khôi phục pack gốc): " + ex.getMessage());
        } finally {
            deleteQuietly(stageCopy);
        }
    }

    public static RecolorResult restoreBackup(Path backupDir, Path activePackDir) {
        return restoreBackup(backupDir, activePackDir, null);
    }

    public static RecolorResult restoreBackup(Path backupDir, Path activePackDir, Path importsDir) {
        if (backupDir == null || activePackDir == null || !Files.isDirectory(backupDir) || !Files.isRegularFile(backupDir.resolve("pack.yml"))) {
            return new RecolorResult(false, activePackDir, 0, 0, "Thư mục backup không hợp lệ (thiếu pack.yml).");
        }
        Path normBackup = backupDir.toAbsolutePath().normalize();
        Path normActive = activePackDir.toAbsolutePath().normalize();
        if (normBackup.equals(normActive) || normBackup.startsWith(normActive) || normActive.startsWith(normBackup)) {
            return new RecolorResult(false, normActive, 0, 0, "Đường dẫn backup và pack đích không được chồng lấn.");
        }
        Path parent = normActive.getParent();
        Path stageCopy = null;
        Path oldSwap = null;
        try {
            if (parent != null) {
                Files.createDirectories(parent);
            }
            stageCopy = (parent != null ? parent : normActive).resolve(".restore-staging-" + System.nanoTime());
            copyDirectory(normBackup, stageCopy);

            // Validate backup in the FULL server pack candidate tree before swapping (V3-04)
            String validationError = validateCandidateTree(parent, normActive.getFileName(), stageCopy, importsDir);
            if (validationError != null) {
                return new RecolorResult(false, normActive, 0, 0,
                    "Từ chối khôi phục backup do xung đột với tập pack hiện tại: " + validationError);
            }

            if (Files.exists(normActive)) {
                oldSwap = (parent != null ? parent : normActive).resolve(".restore-prev-" + System.nanoTime());
                defaultMove(normActive, oldSwap);
            }
            defaultMove(stageCopy, normActive);
            stageCopy = null;
            deleteQuietly(oldSwap);
            oldSwap = null;
            return new RecolorResult(true, normActive, 0, 0,
                "Đã khôi phục pack " + normActive.getFileName() + " từ backup " + normBackup.getFileName() + ".");
        } catch (IOException | RuntimeException ex) {
            if (oldSwap != null && Files.exists(oldSwap) && !Files.exists(normActive)) {
                try {
                    defaultMove(oldSwap, normActive);
                } catch (IOException ignored) {
                }
            }
            return new RecolorResult(false, normActive, 0, 0, "Khôi phục thất bại: " + ex.getMessage());
        } finally {
            deleteQuietly(stageCopy);
            deleteQuietly(oldSwap);
        }
    }

    private static String validateCandidateTree(Path packsParent, Path targetDirName, Path stagedReplacement, Path importsDir) throws IOException {
        Path validationRoot = (packsParent != null ? packsParent : stagedReplacement.getParent())
            .resolve(".candidate-validate-" + System.nanoTime());
        try {
            Files.createDirectories(validationRoot);
            if (packsParent != null && Files.isDirectory(packsParent)) {
                try (Stream<Path> s = Files.list(packsParent)) {
                    for (Path entry : s.toList()) {
                        String name = entry.getFileName().toString();
                        if (name.startsWith(".") || !Files.isDirectory(entry)) {
                            continue;
                        }
                        if (targetDirName != null && name.equals(targetDirName.toString())) {
                            continue;
                        }
                        if (Files.isRegularFile(entry.resolve("pack.yml"))) {
                            copyDirectory(entry, validationRoot.resolve(name));
                        }
                    }
                }
            }
            Path destName = targetDirName != null ? targetDirName : stagedReplacement.getFileName();
            copyDirectory(stagedReplacement, validationRoot.resolve(destName));
            var builder = new dev.mythicassets.core.zip.DeterministicPackBuilder(
                dev.mythicassets.core.PackFormatConfig.UNVERIFIED,
                dev.mythicassets.core.loader.DefaultMaterialCatalog.INSTANCE,
                dev.mythicassets.core.zip.ZipSafetyLimits.DEFAULT
            );
            var validation = builder.validate(validationRoot, importsDir);
            var errs = validation.errors();
            if (!errs.isEmpty()) {
                return errs.size() + " lỗi xác thực (ví dụ: " + errs.getFirst().code() + " — " + errs.getFirst().message() + ").";
            }
            return null;
        } finally {
            deleteQuietly(validationRoot);
        }
    }

    private record ReplaceOutcome(String text, int count) {
    }

    private static ReplaceOutcome replaceColors(String content, Map<String, String> normalizedMap) {
        Matcher matcher = HEX_COLOR.matcher(content);
        StringBuffer sb = new StringBuffer();
        int count = 0;
        while (matcher.find()) {
            String found = matcher.group().toUpperCase(Locale.ROOT);
            String replacement = normalizedMap.get(found);
            if (replacement != null) {
                matcher.appendReplacement(sb, Matcher.quoteReplacement(replacement));
                count++;
            } else {
                matcher.appendReplacement(sb, Matcher.quoteReplacement(matcher.group()));
            }
        }
        matcher.appendTail(sb);
        return new ReplaceOutcome(sb.toString(), count);
    }

    private static String extractNamespace(String yamlContent) {
        Matcher m = Pattern.compile("(?m)^namespace:\\s*['\"]?([a-zA-Z0-9_.-]+)['\"]?\\s*$").matcher(yamlContent);
        return m.find() ? m.group(1).toLowerCase(Locale.ROOT) : null;
    }

    private static String rewriteNamespace(String yamlContent, String oldNs, String newNs) {
        String updated = yamlContent.replaceFirst(
            "(?m)^namespace:\\s*['\"]?" + Pattern.quote(oldNs) + "['\"]?\\s*$",
            Matcher.quoteReplacement("namespace: " + newNs)
        );
        // Rewrite internal namespaced ID references (e.g. oldns:item_id) without touching URLs
        return updated.replaceAll("(?<![a-zA-Z0-9_.-])" + Pattern.quote(oldNs) + ":(?=[a-zA-Z0-9_./-]+)",
            Matcher.quoteReplacement(newNs + ":"));
    }

    private static String normalizeHex(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim().toUpperCase(Locale.ROOT);
        return HEX_COLOR.matcher(trimmed).matches() ? trimmed : null;
    }

    private static void defaultMove(Path src, Path dest) throws IOException {
        try {
            Files.move(src, dest, java.nio.file.StandardCopyOption.ATOMIC_MOVE);
        } catch (java.nio.file.AtomicMoveNotSupportedException ignored) {
            Files.move(src, dest);
        }
    }

    private static void copyDirectory(Path src, Path dst) throws IOException {
        Files.createDirectories(dst);
        try (Stream<Path> walk = Files.walk(src)) {
            for (Path p : walk.toList()) {
                Path rel = src.relativize(p);
                Path target = dst.resolve(rel);
                if (Files.isDirectory(p)) {
                    Files.createDirectories(target);
                } else if (Files.isRegularFile(p)) {
                    Path parent = target.getParent();
                    if (parent != null) {
                        Files.createDirectories(parent);
                    }
                    Files.copy(p, target, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
                }
            }
        }
    }

    private static void deleteQuietly(Path dir) {
        if (dir == null || !Files.exists(dir)) {
            return;
        }
        try (Stream<Path> walk = Files.walk(dir)) {
            var paths = walk.sorted((a, b) -> b.compareTo(a)).toList();
            for (Path p : paths) {
                Files.deleteIfExists(p);
            }
        } catch (IOException ignored) {
        }
    }

    private static Map<String, String> orderedMap(String... kv) {
        Map<String, String> map = new LinkedHashMap<>();
        for (int i = 0; i + 1 < kv.length; i += 2) {
            map.put(kv[i].toUpperCase(Locale.ROOT), kv[i + 1].toUpperCase(Locale.ROOT));
        }
        return Collections.unmodifiableMap(map);
    }
}
