package dev.mythicassets.core.model;

import java.util.Objects;

/**
 * Single validation diagnostic attached to a source file and field path.
 */
public record ValidationIssue(
    String code,
    Severity severity,
    String sourcePath,
    String fieldPath,
    String message
) {
    public enum Severity {
        ERROR,
        WARNING
    }

    public ValidationIssue {
        Objects.requireNonNull(code, "code");
        Objects.requireNonNull(severity, "severity");
        sourcePath = sourcePath == null ? "" : sourcePath;
        fieldPath = fieldPath == null ? "" : fieldPath;
        message = message == null ? "" : message;
    }

    public static ValidationIssue error(String code, String sourcePath, String fieldPath, String message) {
        return new ValidationIssue(code, Severity.ERROR, sourcePath, fieldPath, message);
    }

    public static ValidationIssue warning(String code, String sourcePath, String fieldPath, String message) {
        return new ValidationIssue(code, Severity.WARNING, sourcePath, fieldPath, message);
    }

    public static ValidationIssue withRemediation(
        String code,
        Severity severity,
        String sourcePath,
        String fieldPath,
        String problem,
        String receivedValue,
        String validExample,
        String retryHint
    ) {
        String formatted = problem
            + " | received=" + (receivedValue == null ? "<null>" : receivedValue)
            + " | example=" + (validExample == null ? "" : validExample)
            + " | retry=" + (retryHint == null ? "" : retryHint);
        return new ValidationIssue(code, severity, sourcePath, fieldPath, formatted);
    }

    public String format() {
        return code + "  " + sourcePath + "  " + fieldPath + System.lineSeparator() + message;
    }
}
