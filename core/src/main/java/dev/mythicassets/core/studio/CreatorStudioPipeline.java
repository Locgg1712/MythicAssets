package dev.mythicassets.core.studio;

import dev.mythicassets.core.MythicAssetsCore;
import dev.mythicassets.core.bbmodel.BbModelDocument;
import dev.mythicassets.core.bbmodel.BbModelExportValidator;
import dev.mythicassets.core.bbmodel.BbModelParser;
import dev.mythicassets.core.catalog.CatalogBundleSigner;
import dev.mythicassets.core.catalog.PackCatalogIndex;
import dev.mythicassets.core.catalog.PackDependencyResolver;
import dev.mythicassets.core.loader.DefaultMaterialCatalog;
import dev.mythicassets.core.loader.PackLoader;
import dev.mythicassets.core.model.BbModelDefinition;
import dev.mythicassets.core.model.PackDefinition;
import dev.mythicassets.core.model.ValidationIssue;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/**
 * End-to-end Creator Studio pipeline for scaffolding drafts, auditing packs + {@code .bbmodel}
 * exports, deterministically packaging and signing bundles, verifying signed archives, and
 * atomically publishing into a self-hosted pack catalog.
 */
public final class CreatorStudioPipeline {

    private static final LocalDateTime FIXED_ZIP_TIME = LocalDateTime.of(2000, 1, 1, 0, 0, 0);
    private static final Set<String> FORBIDDEN_EXTENSIONS = Set.of(".class", ".jar", ".sh", ".bat", ".exe", ".ps1");
    private static final Pattern SAFE_SEGMENT = Pattern.compile("^[A-Za-z0-9][A-Za-z0-9._-]{0,63}$");

    public record AuditReport(
        String packId,
        boolean valid,
        int errorCount,
        int warningCount,
        List<ValidationIssue> issues
    ) {
        public String formatSummary() {
            StringBuilder sb = new StringBuilder();
            sb.append("[MythicAssets] Studio audit ").append(packId)
                .append(": ").append(valid ? "PASS" : "FAIL")
                .append(" (").append(errorCount).append(" lỗi, ").append(warningCount).append(" cảnh báo)");
            for (ValidationIssue issue : issues) {
                sb.append("\n- [").append(issue.severity()).append("] ").append(issue.code())
                    .append(" (").append(issue.fieldPath()).append("): ").append(issue.message());
            }
            return sb.toString();
        }
    }

    public record PackageResult(
        boolean ok,
        String packId,
        Path archivePath,
        Path manifestPath,
        CatalogBundleSigner.SignedBundleManifest manifest,
        String message
    ) {
    }

    public record VerifyResult(
        boolean ok,
        String packId,
        String version,
        String message
    ) {
    }

    public record PublishResult(
        boolean ok,
        List<PackCatalogIndex.CatalogEntry> catalog,
        String message
    ) {
    }

    private CreatorStudioPipeline() {
    }

    public static boolean isSafeSegment(String value) {
        return value != null && !value.contains("..") && SAFE_SEGMENT.matcher(value).matches();
    }

    public static Path scaffoldDraft(Path draftsRoot, String packId, String namespace, String author) throws IOException {
        if (!isSafeSegment(packId)) {
            throw new IllegalArgumentException("Tên gói không an toàn: " + packId);
        }
        Path packDir = PackLoader.resolveSafe(draftsRoot, packId);
        if (packDir == null) {
            throw new IllegalArgumentException("Tên gói không an toàn: " + packId);
        }
        String safeNs = (namespace == null || namespace.isBlank()) ? packId.trim().toLowerCase(Locale.ROOT) : namespace.trim().toLowerCase(Locale.ROOT);
        String safeAuthor = (author == null || author.isBlank()) ? "creator" : author.trim();
        Files.createDirectories(packDir);
        String packYml = "schema: " + MythicAssetsCore.SCHEMA_VERSION + "\n"
            + "namespace: " + safeNs + "\n"
            + "meta:\n"
            + "  author: \"" + safeAuthor.replace("\"", "") + "\"\n"
            + "  version: \"1.0.0\"\n"
            + "  uninstall_notes: \"Created by MythicAssets Creator Studio\"\n";
        Path out = packDir.resolve("pack.yml");
        Files.writeString(out, packYml, StandardCharsets.UTF_8, StandardOpenOption.CREATE_NEW);
        return packDir;
    }

    public static AuditReport auditPack(Path packsRoot, String packId) {
        if (packsRoot == null || !isSafeSegment(packId)) {
            ValidationIssue err = ValidationIssue.error("STUDIO_INVALID_INPUT", "", "packId",
                "Đường dẫn packs thiếu hoặc tên gói không hợp lệ: " + packId);
            return new AuditReport(String.valueOf(packId), false, 1, 0, List.of(err));
        }
        Path packDir = PackLoader.resolveSafe(packsRoot, packId);
        if (packDir == null || !Files.isDirectory(packDir)) {
            ValidationIssue err = ValidationIssue.error("STUDIO_PACK_NOT_FOUND", packId, "pack", "Không tìm thấy gói '" + packId + "' trong thư mục packs.");
            return new AuditReport(packId, false, 1, 0, List.of(err));
        }

        if (!Files.isRegularFile(packDir.resolve("pack.yml"))) {
            ValidationIssue err = ValidationIssue.error("STUDIO_MISSING_MANIFEST", packId, "pack.yml",
                "Không tìm thấy pack.yml trong gói '" + packId + "'.");
            return new AuditReport(packId, false, 1, 0, List.of(err));
        }

        PackLoader loader = new PackLoader(DefaultMaterialCatalog.INSTANCE);
        List<ValidationIssue> allIssues = new ArrayList<>();
        PackLoader.LoadOutcome outcome = loader.loadAll(packsRoot);
        String normPackPrefix = packId.replace('\\', '/') + "/";
        String packsPrefixed = "packs/" + normPackPrefix;
        Path normPackDir = packDir.toAbsolutePath().normalize();
        String normPackDirStr = normPackDir.toString().replace('\\', '/');
        for (ValidationIssue issue : outcome.issues()) {
            String src = issue.sourcePath() == null ? "" : issue.sourcePath().replace('\\', '/');
            if (src.isEmpty() || src.equals(packId) || src.startsWith(normPackPrefix)
                || src.startsWith(packsPrefixed) || src.equals(normPackDirStr) || src.startsWith(normPackDirStr + "/")) {
                allIssues.add(issue);
            }
        }

        PackDefinition targetPack = null;
        for (PackDefinition candidate : outcome.packs()) {
            if (candidate.packDir() != null && candidate.packDir().toAbsolutePath().normalize().equals(normPackDir)) {
                targetPack = candidate;
                break;
            }
        }
        if (targetPack == null) {
            if (allIssues.stream().noneMatch(i -> i.severity() == ValidationIssue.Severity.ERROR)) {
                allIssues.add(ValidationIssue.error("STUDIO_PACK_NOT_LOADED", packId, "pack.yml",
                    "Không nạp được gói '" + packId + "'."));
            }
        } else {
            for (BbModelDefinition def : targetPack.models().values()) {
                Path bbPath = PackLoader.resolveSafe(packDir, def.sourcePath());
                if (bbPath == null || !Files.isRegularFile(bbPath)) {
                    allIssues.addAll(BbModelExportValidator.audit(null, def, def.sourcePath()));
                    continue;
                }
                try {
                    String json = Files.readString(bbPath, StandardCharsets.UTF_8);
                    BbModelParser.ParseResult parsed = BbModelParser.parse(json, bbPath.getParent(), bbPath.getFileName().toString());
                    BbModelDocument doc = parsed.isOk() ? parsed.document() : null;
                    allIssues.addAll(BbModelExportValidator.audit(doc, def, def.sourcePath()));
                } catch (IOException ex) {
                    allIssues.add(ValidationIssue.error("BB_READ_ERROR", def.sourcePath(), "file", "Không đọc được .bbmodel: " + ex.getMessage()));
                }
            }
        }

        int errors = 0;
        int warnings = 0;
        for (ValidationIssue issue : allIssues) {
            if (issue.severity() == ValidationIssue.Severity.ERROR) {
                errors++;
            } else {
                warnings++;
            }
        }
        return new AuditReport(packId, errors == 0, errors, warnings, List.copyOf(allIssues));
    }

    public static PackageResult packageAndSign(
        Path packsRoot,
        Path distDir,
        String packId,
        String version,
        String keyId,
        byte[] secretKey,
        long nowMs
    ) throws IOException {
        if (!isSafeSegment(packId)) {
            return new PackageResult(false, String.valueOf(packId), null, null, null,
                "Tên gói không an toàn: " + packId);
        }
        String safeVersion = (version == null || version.isBlank()) ? "1.0.0" : version.trim();
        if (!isSafeSegment(safeVersion)) {
            return new PackageResult(false, packId, null, null, null,
                "Phiên bản gói không an toàn (chỉ cho phép [A-Za-z0-9._-], không chứa '..'): " + safeVersion);
        }
        AuditReport audit = auditPack(packsRoot, packId);
        if (!audit.valid()) {
            return new PackageResult(false, packId, null, null, null,
                "Đóng gói bị hủy vì audit thất bại (" + audit.errorCount() + " lỗi).");
        }
        Path packDir = PackLoader.resolveSafe(packsRoot, packId);
        if (packDir == null || !Files.isDirectory(packDir)) {
            return new PackageResult(false, packId, null, null, null, "Không tìm thấy gói: " + packId);
        }
        if (distDir == null) {
            return new PackageResult(false, packId, null, null, null, "Thiếu thư mục xuất distDir.");
        }
        String baseName = packId + "-" + safeVersion;
        Path normDist = distDir.toAbsolutePath().normalize();
        Path archivePath = normDist.resolve(baseName + ".zip").normalize();
        Path manifestPath = normDist.resolve(baseName + ".manifest.json").normalize();
        if (!archivePath.startsWith(normDist) || !manifestPath.startsWith(normDist)) {
            return new PackageResult(false, packId, null, null, null,
                "Đường dẫn tệp xuất vượt khỏi thư mục studio-dist.");
        }
        byte[] zipBytes = buildDeterministicZip(packDir);
        CatalogBundleSigner.SignedBundleManifest manifest = CatalogBundleSigner.sign(
            packId, safeVersion, zipBytes, keyId, secretKey, nowMs
        );
        Files.createDirectories(normDist);
        atomicWrite(archivePath, zipBytes);
        atomicWrite(manifestPath, CatalogBundleSigner.toJson(manifest).getBytes(StandardCharsets.UTF_8));
        return new PackageResult(
            true,
            packId,
            archivePath,
            manifestPath,
            manifest,
            "Đã đóng gói & ký " + archivePath.getFileName() + " (sha256=" + manifest.sha256().substring(0, 12) + "...)."
        );
    }

    public static VerifyResult verifyArchive(Path archivePath, Path manifestPath, byte[] secretKey) {
        if (archivePath == null || !Files.isRegularFile(archivePath)) {
            return new VerifyResult(false, "", "", "Không tìm thấy tệp ZIP: " + archivePath);
        }
        if (manifestPath == null || !Files.isRegularFile(manifestPath)) {
            return new VerifyResult(false, "", "", "Không tìm thấy tệp manifest: " + manifestPath);
        }
        if (secretKey == null || secretKey.length == 0) {
            return new VerifyResult(false, "", "", "Khóa ký bí mật trống.");
        }
        try {
            String json = Files.readString(manifestPath, StandardCharsets.UTF_8);
            CatalogBundleSigner.SignedBundleManifest manifest = CatalogBundleSigner.fromJson(json);
            byte[] zipBytes = Files.readAllBytes(archivePath);
            boolean ok = CatalogBundleSigner.verify(manifest, zipBytes, secretKey);
            if (!ok) {
                return new VerifyResult(false,
                    manifest == null || manifest.packId() == null ? "" : manifest.packId(),
                    manifest == null || manifest.version() == null ? "" : manifest.version(),
                    "Chữ ký HMAC-SHA256 không hợp lệ hoặc tệp ZIP đã bị thay đổi.");
            }
            return new VerifyResult(true, manifest.packId(), manifest.version(),
                "Xác minh thành công " + manifest.packId() + "@" + manifest.version()
                    + " (sha256=" + manifest.sha256().substring(0, 12) + "...).");
        } catch (Exception ex) {
            return new VerifyResult(false, "", "", "Không thể xác minh archive: " + ex.getMessage());
        }
    }

    public static PublishResult publishToCatalog(
        Path catalogFile,
        PackCatalogIndex.CatalogEntry entry,
        byte[] zipBytes,
        CatalogBundleSigner.SignedBundleManifest manifest,
        byte[] secretKey,
        Set<String> availableRenderers
    ) throws IOException {
        if (entry == null || entry.id() == null || entry.id().isBlank()) {
            return new PublishResult(false, List.of(), "Catalog entry không hợp lệ.");
        }
        if (!CatalogBundleSigner.verify(manifest, zipBytes, secretKey)) {
            return new PublishResult(false, List.of(), "Chữ ký HMAC-SHA256 không hợp lệ hoặc tệp ZIP đã bị chỉnh sửa.");
        }
        if (!entry.id().equals(manifest.packId())) {
            return new PublishResult(false, List.of(), "packId trong catalog entry không khớp manifest đã ký.");
        }
        if (entry.version() == null || !entry.version().equals(manifest.version())) {
            return new PublishResult(false, List.of(), "version trong catalog entry không khớp manifest đã ký.");
        }
        PackCatalogIndex.ArchiveCheckResult archiveCheck = PackCatalogIndex.verifyArchiveIntegrity(entry, zipBytes);
        if (!archiveCheck.valid()) {
            return new PublishResult(false, List.of(), "Kiểm tra archive thất bại: " + archiveCheck.reason());
        }
        PackCatalogIndex.CatalogLoadResult loaded = PackCatalogIndex.loadValidated(catalogFile);
        if (!loaded.ok()) {
            return new PublishResult(false, List.of(), "Catalog hiện tại bị lỗi: " + String.join("; ", loaded.errors()));
        }
        List<PackCatalogIndex.CatalogEntry> next = new ArrayList<>();
        for (PackCatalogIndex.CatalogEntry existing : loaded.entries()) {
            if (!existing.id().equals(entry.id())) {
                next.add(existing);
            }
        }
        next.add(entry);
        PackDependencyResolver.ResolutionResult resolution = PackDependencyResolver.resolveInstall(
            next, List.of(), entry.id(), availableRenderers == null ? Set.of("standalone") : availableRenderers
        );
        if (!resolution.ok()) {
            return new PublishResult(false, loaded.entries(),
                "Không thể xuất bản vì lỗi phụ thuộc: " + String.join("; ", resolution.issues()));
        }
        // Atomic catalog write via temp file
        Path parent = catalogFile.toAbsolutePath().getParent();
        if (parent != null) {
            Files.createDirectories(parent);
        }
        Path tmpFile = catalogFile.resolveSibling(catalogFile.getFileName().toString() + ".tmp");
        PackCatalogIndex.save(tmpFile, next);
        atomicMove(tmpFile, catalogFile);
        return new PublishResult(true, List.copyOf(next), "Đã xuất bản '" + entry.id() + "@" + entry.version() + "' vào catalog.");
    }

    private static byte[] buildDeterministicZip(Path packDir) throws IOException {
        List<Path> files;
        try (Stream<Path> walk = Files.walk(packDir)) {
            files = walk
                .filter(Files::isRegularFile)
                .filter(p -> {
                    String lower = p.getFileName().toString().toLowerCase(Locale.ROOT);
                    for (String ext : FORBIDDEN_EXTENSIONS) {
                        if (lower.endsWith(ext)) {
                            return false;
                        }
                    }
                    return true;
                })
                .sorted(Comparator.comparing(p -> packDir.relativize(p).toString().replace('\\', '/')))
                .toList();
        }
        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        try (ZipOutputStream zos = new ZipOutputStream(baos)) {
            for (Path file : files) {
                String entryName = packDir.relativize(file).toString().replace('\\', '/');
                ZipEntry ze = new ZipEntry(entryName);
                ze.setTimeLocal(FIXED_ZIP_TIME);
                zos.putNextEntry(ze);
                zos.write(Files.readAllBytes(file));
                zos.closeEntry();
            }
        }
        return baos.toByteArray();
    }

    private static void atomicWrite(Path target, byte[] bytes) throws IOException {
        Path parent = target.toAbsolutePath().getParent();
        if (parent != null) {
            Files.createDirectories(parent);
        }
        Path tmp = target.resolveSibling(target.getFileName().toString() + ".tmp");
        Files.write(tmp, bytes);
        atomicMove(tmp, target);
    }

    private static void atomicMove(Path src, Path dst) throws IOException {
        try {
            Files.move(src, dst, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (AtomicMoveNotSupportedException ignored) {
            Files.move(src, dst, StandardCopyOption.REPLACE_EXISTING);
        }
    }
}
