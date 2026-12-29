package dev.mythicassets.core.validator;

import dev.mythicassets.core.PackFormatConfig;
import dev.mythicassets.core.loader.MaterialCatalog;
import dev.mythicassets.core.model.ErrorCodes;
import dev.mythicassets.core.model.ValidationIssue;
import dev.mythicassets.core.model.ValidationResult;
import dev.mythicassets.core.zip.DeterministicPackBuilder;
import dev.mythicassets.core.zip.ZipSafetyLimits;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * Read-only scanner that categorizes validation issues into actionable conflict buckets
 * (ID collisions, archive path/case conflicts, sound/font conflicts, atlas mixing warnings).
 */
public final class PackConflictScanner {

    public record ConflictReport(
        List<ValidationIssue> idConflicts,
        List<ValidationIssue> pathConflicts,
        List<ValidationIssue> soundConflicts,
        List<ValidationIssue> fontConflicts,
        List<ValidationIssue> atlasWarnings,
        List<ValidationIssue> otherErrors,
        List<ValidationIssue> otherWarnings
    ) {
        public ConflictReport {
            idConflicts = idConflicts == null ? List.of() : List.copyOf(idConflicts);
            pathConflicts = pathConflicts == null ? List.of() : List.copyOf(pathConflicts);
            soundConflicts = soundConflicts == null ? List.of() : List.copyOf(soundConflicts);
            fontConflicts = fontConflicts == null ? List.of() : List.copyOf(fontConflicts);
            atlasWarnings = atlasWarnings == null ? List.of() : List.copyOf(atlasWarnings);
            otherErrors = otherErrors == null ? List.of() : List.copyOf(otherErrors);
            otherWarnings = otherWarnings == null ? List.of() : List.copyOf(otherWarnings);
        }

        public boolean hasConflicts() {
            return !idConflicts.isEmpty() || !pathConflicts.isEmpty()
                || !soundConflicts.isEmpty() || !fontConflicts.isEmpty();
        }

        public int totalErrors() {
            return idConflicts.size() + pathConflicts.size() + soundConflicts.size()
                + fontConflicts.size() + otherErrors.size();
        }

        public int totalWarnings() {
            return atlasWarnings.size() + otherWarnings.size();
        }

        public String formatSummary() {
            StringBuilder sb = new StringBuilder();
            sb.append("=== Pack Conflict Scan ===\n");
            sb.append("Errors: ").append(totalErrors())
                .append(" (id=").append(idConflicts.size())
                .append(", path/case=").append(pathConflicts.size())
                .append(", sound=").append(soundConflicts.size())
                .append(", font=").append(fontConflicts.size())
                .append(", other=").append(otherErrors.size()).append(")\n");
            sb.append("Warnings: ").append(totalWarnings())
                .append(" (atlas=").append(atlasWarnings.size())
                .append(", other=").append(otherWarnings.size()).append(")");
            appendBucket(sb, "ID conflicts", idConflicts);
            appendBucket(sb, "Path/case conflicts", pathConflicts);
            appendBucket(sb, "Sound conflicts", soundConflicts);
            appendBucket(sb, "Font conflicts", fontConflicts);
            appendBucket(sb, "Atlas warnings", atlasWarnings);
            appendBucket(sb, "Other errors", otherErrors);
            appendBucket(sb, "Other warnings", otherWarnings);
            return sb.toString();
        }

        private static void appendBucket(StringBuilder sb, String label, List<ValidationIssue> items) {
            if (items.isEmpty()) {
                return;
            }
            sb.append("\n").append(label).append(" (").append(items.size()).append("):");
            int limit = Math.min(8, items.size());
            for (int i = 0; i < limit; i++) {
                ValidationIssue v = items.get(i);
                sb.append("\n  - [").append(v.code()).append("] ").append(v.sourcePath())
                    .append(" ").append(v.fieldPath()).append(": ").append(v.message());
            }
            if (items.size() > limit) {
                sb.append("\n  ... (+").append(items.size() - limit).append(")");
            }
        }
    }

    private PackConflictScanner() {
    }

    public static ConflictReport scan(
        Path packsDir,
        Path importsDir,
        PackFormatConfig formatConfig,
        MaterialCatalog catalog,
        ZipSafetyLimits limits
    ) {
        DeterministicPackBuilder builder = new DeterministicPackBuilder(formatConfig, catalog, limits);
        ValidationResult result = builder.validate(packsDir, importsDir);
        return categorize(result);
    }

    public static ConflictReport categorize(ValidationResult result) {
        List<ValidationIssue> idConflicts = new ArrayList<>();
        List<ValidationIssue> pathConflicts = new ArrayList<>();
        List<ValidationIssue> soundConflicts = new ArrayList<>();
        List<ValidationIssue> fontConflicts = new ArrayList<>();
        List<ValidationIssue> atlasWarnings = new ArrayList<>();
        List<ValidationIssue> otherErrors = new ArrayList<>();
        List<ValidationIssue> otherWarnings = new ArrayList<>();

        if (result != null) {
            for (ValidationIssue issue : result.issues()) {
                switch (issue.code()) {
                    case ErrorCodes.E_ID_DUPLICATE -> idConflicts.add(issue);
                    case ErrorCodes.E_CONFLICT_PATH, ErrorCodes.E_CASE_CONFLICT -> pathConflicts.add(issue);
                    case ErrorCodes.E_SOUND_CONFLICT -> soundConflicts.add(issue);
                    case ErrorCodes.E_FONT_CONFLICT -> fontConflicts.add(issue);
                    case ErrorCodes.W_MULTIPLE_ATLASES -> atlasWarnings.add(issue);
                    default -> {
                        if (issue.severity() == ValidationIssue.Severity.ERROR) {
                            otherErrors.add(issue);
                        } else {
                            otherWarnings.add(issue);
                        }
                    }
                }
            }
        }

        return new ConflictReport(
            idConflicts, pathConflicts, soundConflicts, fontConflicts,
            atlasWarnings, otherErrors, otherWarnings
        );
    }
}
