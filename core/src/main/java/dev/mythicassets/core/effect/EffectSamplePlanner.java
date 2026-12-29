package dev.mythicassets.core.effect;

import dev.mythicassets.core.model.EffectDefinition;

import java.util.ArrayList;
import java.util.List;

/**
 * Deterministic 3D sample point planner for {@link EffectDefinition} templates.
 * Pure Java math shared by headless tests and the Paper particle renderer.
 */
public final class EffectSamplePlanner {

    private static final double GOLDEN_ANGLE = Math.PI * (3.0 - Math.sqrt(5.0));

    public record Point3D(double x, double y, double z) {
    }

    private EffectSamplePlanner() {
    }

    public static int effectivePointCount(EffectDefinition def, boolean reduced) {
        int base = def.points();
        if (!reduced) {
            return Math.max(4, Math.min(256, base));
        }
        int scaled = (int) Math.round(base * def.reduced().particleMultiplier());
        int capped = Math.min(scaled, def.reduced().maxPoints());
        // Keep >= 6 perimeter points for rings so combat telegraphs remain readable
        int minFloor = def.type() == EffectDefinition.EffectType.RING ? 6 : 4;
        return Math.max(minFloor, Math.min(base, capped));
    }

    public static List<Point3D> sample(
        EffectDefinition def,
        double dirX, double dirY, double dirZ,
        double progress01,
        boolean reduced
    ) {
        double p = clamp01(progress01);
        return switch (def.type()) {
            case RING -> sampleRing(def, p, reduced);
            case TRAIL -> sampleTrail(def, dirX, dirY, dirZ, p, reduced);
            case IMPACT -> sampleImpact(def, reduced);
        };
    }

    public static List<Point3D> sampleRing(EffectDefinition def, double progress01, boolean reduced) {
        double p = clamp01(progress01);
        int count = effectivePointCount(def, reduced);
        double factor = def.speed() < 0.0
            ? (1.0 - 0.65 * p)
            : (0.35 + 0.65 * p);
        double r = Math.max(0.1, def.radius() * factor);
        double y = 0.05;
        List<Point3D> points = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            double angle = (2.0 * Math.PI * i) / count;
            points.add(new Point3D(Math.cos(angle) * r, y, Math.sin(angle) * r));
        }
        return points;
    }

    public static List<Point3D> sampleTrail(
        EffectDefinition def,
        double dirX, double dirY, double dirZ,
        double progress01,
        boolean reduced
    ) {
        double p = clamp01(progress01);
        int count = effectivePointCount(def, reduced);
        double len = Math.sqrt(dirX * dirX + dirY * dirY + dirZ * dirZ);
        double nx;
        double ny;
        double nz;
        if (!Double.isFinite(len) || len < 1e-6) {
            nx = 0.0;
            ny = 0.0;
            nz = 1.0;
        } else {
            nx = dirX / len;
            ny = dirY / len;
            nz = dirZ / len;
        }
        double travel = def.length() * (0.15 + 0.85 * p);
        List<Point3D> points = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            double t = count == 1 ? travel : (travel * i) / (count - 1);
            points.add(new Point3D(nx * t, ny * t, nz * t));
        }
        return points;
    }

    public static List<Point3D> sampleImpact(EffectDefinition def, boolean reduced) {
        int count = effectivePointCount(def, reduced);
        double r = Math.max(0.2, def.radius());
        List<Point3D> points = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            double y = count == 1 ? 0.0 : 1.0 - (2.0 * i) / (count - 1);
            double ringR = Math.sqrt(Math.max(0.0, 1.0 - y * y));
            double theta = GOLDEN_ANGLE * i;
            points.add(new Point3D(
                Math.cos(theta) * ringR * r,
                y * r,
                Math.sin(theta) * ringR * r
            ));
        }
        return points;
    }

    private static double clamp01(double value) {
        if (!Double.isFinite(value)) {
            return 0.0;
        }
        return Math.max(0.0, Math.min(1.0, value));
    }
}
