package dev.mythicassets.core.catalog;

import dev.mythicassets.core.catalog.PackCatalogIndex.CatalogEntry;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Dependency graph resolver for self-hosted content packs.
 * Detects cycles, missing dependencies, revoked releases, renderer requirements,
 * namespace conflicts, and uninstall impact before modifying disk state.
 */
public final class PackDependencyResolver {

    public record ResolutionResult(boolean ok, List<String> installOrder, List<String> issues) {
    }

    public enum UninstallStatus {
        SAFE,
        BLOCKED_DEPENDENTS,
        NOT_FOUND,
        CATALOG_EMPTY_OR_UNKNOWN,
        CYCLE_DETECTED
    }

    public record UninstallImpact(
        boolean safe,
        List<String> dependentPacks,
        List<String> affectedNamespaces,
        String message,
        UninstallStatus status,
        List<String> directDependents,
        List<String> transitiveDependents
    ) {
        public UninstallImpact(boolean safe, List<String> dependentPacks, List<String> affectedNamespaces, String message) {
            this(safe, dependentPacks, affectedNamespaces, message,
                safe ? UninstallStatus.SAFE : UninstallStatus.BLOCKED_DEPENDENTS,
                dependentPacks, List.of());
        }
    }

    private PackDependencyResolver() {
    }

    public static ResolutionResult resolveInstall(
        Collection<CatalogEntry> catalog,
        Collection<String> installedIds,
        String targetId,
        Set<String> availableRenderers
    ) {
        Map<String, CatalogEntry> byId = new LinkedHashMap<>();
        if (catalog != null) {
            for (CatalogEntry e : catalog) {
                if (e != null && e.id() != null) {
                    byId.put(e.id(), e);
                }
            }
        }
        Set<String> installed = installedIds == null ? Set.of() : new LinkedHashSet<>(installedIds);
        Set<String> renderers = new LinkedHashSet<>();
        if (availableRenderers != null) {
            for (String r : availableRenderers) {
                if (r != null) {
                    renderers.add(r.toLowerCase(Locale.ROOT));
                }
            }
        }

        List<String> issues = new ArrayList<>();
        List<String> order = new ArrayList<>();
        Set<String> visiting = new LinkedHashSet<>();
        Set<String> visited = new LinkedHashSet<>();
        Map<String, String> claimedNamespaces = new LinkedHashMap<>();
        for (String inst : installed) {
            CatalogEntry e = byId.get(inst);
            if (e != null) {
                for (String ns : e.namespaces()) {
                    claimedNamespaces.put(ns, inst);
                }
            }
        }

        visit(targetId, byId, installed, renderers, visiting, visited, claimedNamespaces, order, issues);
        return new ResolutionResult(issues.isEmpty(), List.copyOf(order), List.copyOf(issues));
    }

    private static void visit(
        String id,
        Map<String, CatalogEntry> byId,
        Set<String> installed,
        Set<String> renderers,
        Set<String> visiting,
        Set<String> visited,
        Map<String, String> claimedNamespaces,
        List<String> order,
        List<String> issues
    ) {
        if (visited.contains(id)) {
            return;
        }
        if (visiting.contains(id)) {
            issues.add("Phát hiện phụ thuộc vòng tại gói '" + id + "'.");
            return;
        }
        CatalogEntry entry = byId.get(id);
        if (entry == null) {
            issues.add("Thiếu gói phụ thuộc '" + id + "' trong danh mục.");
            return;
        }
        if (entry.revoked()) {
            issues.add("Gói '" + id + "' đã bị thu hồi và không thể cài đặt.");
            return;
        }
        for (String req : entry.requiredRenderers()) {
            if (!renderers.contains(req.toLowerCase(Locale.ROOT))) {
                issues.add("Gói '" + id + "' yêu cầu renderer '" + req + "' chưa sẵn có.");
            }
        }
        for (String ns : entry.namespaces()) {
            String owner = claimedNamespaces.get(ns);
            if (owner != null && !owner.equals(id)) {
                issues.add("Xung đột namespace '" + ns + "' giữa '" + id + "' và '" + owner + "'.");
            } else {
                claimedNamespaces.put(ns, id);
            }
        }
        visiting.add(id);
        for (String dep : entry.dependencies()) {
            visit(dep, byId, installed, renderers, visiting, visited, claimedNamespaces, order, issues);
        }
        visiting.remove(id);
        visited.add(id);
        if (!installed.contains(id)) {
            order.add(id);
        }
    }

    public static UninstallImpact analyzeUninstall(Collection<CatalogEntry> installed, String targetId) {
        if (installed == null || installed.isEmpty()) {
            return new UninstallImpact(
                false, List.of(), List.of(),
                "Không thể kết luận gỡ an toàn cho '" + targetId + "': danh mục pack đã cài đang trống hoặc chưa xác định.",
                UninstallStatus.CATALOG_EMPTY_OR_UNKNOWN, List.of(), List.of()
            );
        }
        Map<String, CatalogEntry> byId = new LinkedHashMap<>();
        Map<String, List<String>> reverseDeps = new LinkedHashMap<>();
        for (CatalogEntry e : installed) {
            if (e != null && e.id() != null && !e.id().isBlank()) {
                byId.put(e.id(), e);
                for (String dep : e.dependencies()) {
                    reverseDeps.computeIfAbsent(dep, k -> new ArrayList<>()).add(e.id());
                }
            }
        }
        if (targetId == null || targetId.isBlank() || !byId.containsKey(targetId)) {
            return new UninstallImpact(
                false, List.of(), List.of(),
                "Không tìm thấy gói '" + targetId + "' trong danh mục pack đã cài — chưa thể xác nhận gỡ an toàn.",
                UninstallStatus.NOT_FOUND, List.of(), List.of()
            );
        }
        List<String> affectedNs = List.copyOf(byId.get(targetId).namespaces());
        List<String> direct = new ArrayList<>();
        List<String> transitive = new ArrayList<>();
        Set<String> seen = new LinkedHashSet<>();
        java.util.ArrayDeque<String> queue = new java.util.ArrayDeque<>();
        Map<String, Integer> depth = new LinkedHashMap<>();
        boolean cycleDetected = false;

        for (String dep : reverseDeps.getOrDefault(targetId, List.of())) {
            if (targetId.equals(dep)) {
                cycleDetected = true;
                continue;
            }
            if (seen.add(dep)) {
                direct.add(dep);
                depth.put(dep, 1);
                queue.add(dep);
            }
        }
        while (!queue.isEmpty()) {
            String cur = queue.poll();
            int nextDepth = depth.getOrDefault(cur, 1) + 1;
            for (String parent : reverseDeps.getOrDefault(cur, List.of())) {
                if (targetId.equals(parent)) {
                    cycleDetected = true;
                    continue;
                }
                if (seen.add(parent)) {
                    if (nextDepth >= 2) {
                        transitive.add(parent);
                    }
                    depth.put(parent, nextDepth);
                    queue.add(parent);
                }
            }
        }

        List<String> allDependents = new ArrayList<>(direct);
        allDependents.addAll(transitive);
        if (cycleDetected) {
            return new UninstallImpact(
                false, List.copyOf(allDependents), affectedNs,
                "Phát hiện chu trình phụ thuộc liên quan tới '" + targetId + "' (trực tiếp=" + direct + ", gián tiếp=" + transitive + ").",
                UninstallStatus.CYCLE_DETECTED, List.copyOf(direct), List.copyOf(transitive)
            );
        }
        if (!allDependents.isEmpty()) {
            String detail = transitive.isEmpty()
                ? "trực tiếp=" + direct
                : "trực tiếp=" + direct + ", gián tiếp=" + transitive;
            return new UninstallImpact(
                false, List.copyOf(allDependents), affectedNs,
                "Gỡ '" + targetId + "' sẽ làm gián đoạn các gói (" + detail + ").",
                UninstallStatus.BLOCKED_DEPENDENTS, List.copyOf(direct), List.copyOf(transitive)
            );
        }
        return new UninstallImpact(
            true, List.of(), affectedNs,
            "Có thể gỡ '" + targetId + "' an toàn (không có gói phụ thuộc trực tiếp hoặc gián tiếp).",
            UninstallStatus.SAFE, List.of(), List.of()
        );
    }
}
