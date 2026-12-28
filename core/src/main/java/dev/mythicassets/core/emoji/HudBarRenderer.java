package dev.mythicassets.core.emoji;

import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Renders segmented icon bars inside HUD templates using the pipe-delimited syntax:
 * {@code {bar:<filledToken>|<emptyToken>|<metric>|<segments>}}.
 *
 * <p>Supported metrics: {@code hp}, {@code food}, {@code exp}, or explicit {@code <current>/<max>}.
 * Plain icon names like {@code heart_full} or {@code ns:heart_full} are wrapped as
 * {@code :heart_full:} / {@code :ns:heart_full:} so {@link EmojiReplacer} can resolve them;
 * tokens already wrapped in colons or single non-alphanumeric glyphs are kept as-is.</p>
 */
public final class HudBarRenderer {

    private static final Pattern BAR_PATTERN = Pattern.compile("\\{bar:([^|{}]+)\\|([^|{}]+)\\|([^|{}]+)\\|(\\d+)\\}");
    private static final Pattern ICON_NAME_PATTERN = Pattern.compile("[a-z0-9_.-]+(?::[a-z0-9_./-]+)?");

    private HudBarRenderer() {
    }

    public static String renderBars(String template, double hp, double maxHp, int food, int level, float exp) {
        if (template == null || template.isEmpty() || !template.contains("{bar:")) {
            return template;
        }
        Matcher matcher = BAR_PATTERN.matcher(template);
        StringBuilder sb = new StringBuilder(template.length());
        while (matcher.find()) {
            String filledToken = normalizeToken(matcher.group(1).trim());
            String emptyToken = normalizeToken(matcher.group(2).trim());
            String metric = matcher.group(3).trim();
            int segments;
            try {
                segments = Integer.parseInt(matcher.group(4));
            } catch (NumberFormatException ex) {
                matcher.appendReplacement(sb, Matcher.quoteReplacement(matcher.group(0)));
                continue;
            }
            if (segments <= 0) {
                matcher.appendReplacement(sb, "");
                continue;
            }
            segments = Math.min(segments, 100);
            double ratio = computeRatio(metric, hp, maxHp, food, exp);
            if (Double.isNaN(ratio)) {
                matcher.appendReplacement(sb, Matcher.quoteReplacement(matcher.group(0)));
                continue;
            }
            double clamped = Math.max(0.0, Math.min(1.0, ratio));
            int filledCount = (int) Math.round(clamped * segments);
            StringBuilder bar = new StringBuilder();
            for (int i = 0; i < segments; i++) {
                bar.append(i < filledCount ? filledToken : emptyToken);
            }
            matcher.appendReplacement(sb, Matcher.quoteReplacement(bar.toString()));
        }
        matcher.appendTail(sb);
        return sb.toString();
    }

    private static double computeRatio(String metric, double hp, double maxHp, int food, float exp) {
        String lower = metric.toLowerCase(Locale.ROOT);
        switch (lower) {
            case "hp", "health" -> {
                return maxHp <= 0.0 ? 0.0 : hp / maxHp;
            }
            case "food", "hunger" -> {
                return food / 20.0;
            }
            case "exp", "xp" -> {
                return exp;
            }
            default -> {
                int slash = metric.indexOf('/');
                if (slash > 0 && slash < metric.length() - 1) {
                    try {
                        double num = Double.parseDouble(metric.substring(0, slash).trim());
                        double den = Double.parseDouble(metric.substring(slash + 1).trim());
                        return den <= 0.0 ? 0.0 : num / den;
                    } catch (NumberFormatException ignored) {
                        return Double.NaN;
                    }
                }
                return Double.NaN;
            }
        }
    }

    private static String normalizeToken(String raw) {
        if (raw.isEmpty()) {
            return raw;
        }
        if (raw.startsWith(":") && raw.endsWith(":") && raw.length() >= 3) {
            return raw;
        }
        if (raw.length() == 1) {
            return raw;
        }
        if (ICON_NAME_PATTERN.matcher(raw).matches()) {
            return ":" + raw + ":";
        }
        return raw;
    }
}
