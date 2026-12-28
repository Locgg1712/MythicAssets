package dev.mythicassets.core.model;

import java.util.List;
import java.util.stream.Collectors;

/**
 * Aggregated result of validating one or more resource packs.
 */
public record ValidationResult(List<ValidationIssue> issues) {

    public ValidationResult {
        issues = issues == null ? List.of() : List.copyOf(issues);
    }

    public static ValidationResult ok() {
        return new ValidationResult(List.of());
    }

    public boolean isValid() {
        return issues.stream().noneMatch(i -> i.severity() == ValidationIssue.Severity.ERROR);
    }

    public List<ValidationIssue> errors() {
        return issues.stream()
            .filter(i -> i.severity() == ValidationIssue.Severity.ERROR)
            .toList();
    }

    public List<ValidationIssue> warnings() {
        return issues.stream()
            .filter(i -> i.severity() == ValidationIssue.Severity.WARNING)
            .toList();
    }

    public String formatReport() {
        if (issues.isEmpty()) {
            return "OK — không có lỗi.";
        }
        return issues.stream()
            .map(ValidationIssue::format)
            .collect(Collectors.joining(System.lineSeparator() + System.lineSeparator()));
    }
}
