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

    public record UninstallImpact(boolean safe, List<String> dependentPacks, List<String> affectedNamespaces, String message) {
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
        List<String> dependents = new ArrayList<>();
        List<String> affectedNs = new ArrayList<>();
        if (installed != null && targetId != null) {
            for (CatalogEntry e : installed) {
                if (targetId.equals(e.id())) {
                    affectedNs.addAll(e.namespaces());
                } else if (e.dependencies().contains(targetId)) {
                    dependents.add(e.id());
                }
            }
        }
        boolean safe = dependents.isEmpty();
        String msg = safe
            ? "Có thể gỡ '" + targetId + "' an toàn (không có gói phụ thuộc)."
            : "Gỡ '" + targetId + "' sẽ làm gián đoạn các gói: " + dependents;
        return new UninstallImpact(safe, List.copyOf(dependents), List.copyOf(affectedNs), msg);
    }
}
