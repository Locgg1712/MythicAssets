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
        // Keep >= 6 perimeter points for rings and portals so combat telegraphs/frames remain readable
        int minFloor = (def.type() == EffectDefinition.EffectType.RING || def.type() == EffectDefinition.EffectType.PORTAL) ? 6 : 4;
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
            case BEAM -> sampleBeam(def, dirX, dirY, dirZ, p, reduced);
            case AURA -> sampleAura(def, p, reduced);
            case FOOTPRINT -> sampleFootprint(def, dirX, dirY, dirZ, p, reduced);
            case PORTAL -> samplePortal(def, dirX, dirY, dirZ, p, reduced);
            case UPGRADE -> sampleUpgrade(def, p, reduced);
            case FLOATING_TEXT -> sampleFloatingText(def, p, reduced);
            case CINEMATIC_CUE -> sampleCinematicCue(def, p, reduced);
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

    public static List<Point3D> sampleBeam(
        EffectDefinition def,
        double dirX, double dirY, double dirZ,
        double progress01,
        boolean reduced
    ) {
        double p = clamp01(progress01);
        int count = effectivePointCount(def, reduced);
        double[] fwd = normalizeOrDefault(dirX, dirY, dirZ, 0.0, 0.0, 1.0);
        // Build an orthonormal basis around fwd for the subtle spiral pulse in normal mode
        double upX = Math.abs(fwd[1]) > 0.9 ? 1.0 : 0.0;
        double upY = Math.abs(fwd[1]) > 0.9 ? 0.0 : 1.0;
        double upZ = 0.0;
        double rightX = fwd[1] * upZ - fwd[2] * upY;
        double rightY = fwd[2] * upX - fwd[0] * upZ;
        double rightZ = fwd[0] * upY - fwd[1] * upX;
        double[] right = normalizeOrDefault(rightX, rightY, rightZ, 1.0, 0.0, 0.0);
        double perpX = right[1] * fwd[2] - right[2] * fwd[1];
        double perpY = right[2] * fwd[0] - right[0] * fwd[2];
        double perpZ = right[0] * fwd[1] - right[1] * fwd[0];

        double amp = reduced ? 0.0 : Math.min(0.25, def.thickness());
        double phase = p * 2.0 * Math.PI;
        List<Point3D> points = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            double t = count == 1 ? 0.0 : (def.length() * i) / (count - 1);
            double swirl = phase + i * 0.65;
            double ox = (right[0] * Math.cos(swirl) + perpX * Math.sin(swirl)) * amp;
            double oy = (right[1] * Math.cos(swirl) + perpY * Math.sin(swirl)) * amp;
            double oz = (right[2] * Math.cos(swirl) + perpZ * Math.sin(swirl)) * amp;
            points.add(new Point3D(fwd[0] * t + ox, fwd[1] * t + oy, fwd[2] * t + oz));
        }
        return points;
    }

    public static List<Point3D> sampleAura(EffectDefinition def, double progress01, boolean reduced) {
        double p = clamp01(progress01);
        int count = effectivePointCount(def, reduced);
        double r = Math.max(0.25, def.radius());
        double rot = p * 2.0 * Math.PI;
        List<Point3D> points = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            double frac = count == 1 ? 0.0 : (double) i / (count - 1);
            double angle = rot + frac * 4.0 * Math.PI;
            double y = 0.15 + frac * 1.70;
            points.add(new Point3D(Math.cos(angle) * r, y, Math.sin(angle) * r));
        }
        return points;
    }

    public static List<Point3D> sampleFootprint(
        EffectDefinition def,
        double dirX, double dirY, double dirZ,
        double progress01,
        boolean reduced
    ) {
        double p = clamp01(progress01);
        int count = effectivePointCount(def, reduced);
        double[] fwd = normalizeOrDefault(dirX, 0.0, dirZ, 0.0, 0.0, 1.0);
        double rightX = -fwd[2];
        double rightZ = fwd[0];
        double travel = def.length() * (0.2 + 0.8 * p);
        List<Point3D> points = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            double frac = count == 1 ? 0.0 : (double) i / (count - 1);
            double dist = travel * frac;
            double side = (i % 2 == 0) ? 0.22 : -0.22;
            points.add(new Point3D(fwd[0] * dist + rightX * side, 0.04, fwd[2] * dist + rightZ * side));
        }
        return points;
    }

    public static List<Point3D> samplePortal(
        EffectDefinition def,
        double dirX, double dirY, double dirZ,
        double progress01,
        boolean reduced
    ) {
        double p = clamp01(progress01);
        int count = effectivePointCount(def, reduced);
        double[] fwd = normalizeOrDefault(dirX, 0.0, dirZ, 0.0, 0.0, 1.0);
        double rightX = -fwd[2];
        double rightZ = fwd[0];
        double r = Math.max(0.4, def.radius());
        double ry = r * 1.35;
        double phase = p * 2.0 * Math.PI;
        List<Point3D> points = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            double angle = phase + (2.0 * Math.PI * i) / count;
            double hx = Math.cos(angle) * r;
            double vy = ry + Math.sin(angle) * ry;
            points.add(new Point3D(rightX * hx, vy, rightZ * hx));
        }
        return points;
    }

    public static List<Point3D> sampleUpgrade(EffectDefinition def, double progress01, boolean reduced) {
        double p = clamp01(progress01);
        int count = effectivePointCount(def, reduced);
        double r = Math.max(0.3, def.radius() * (1.0 - 0.55 * p));
        double baseY = 0.2 + p * 1.9;
        List<Point3D> points = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            double frac = count == 1 ? 0.0 : (double) i / (count - 1);
            double armOffset = (i % 2 == 0) ? 0.0 : Math.PI;
            double angle = armOffset + (p * 3.0 * Math.PI) + (frac * 2.0 * Math.PI);
            double y = baseY + (frac - 0.5) * 0.9;
            points.add(new Point3D(Math.cos(angle) * r, Math.max(0.1, y), Math.sin(angle) * r));
        }
        return points;
    }

    public static List<Point3D> sampleFloatingText(EffectDefinition def, double progress01, boolean reduced) {
        double p = clamp01(progress01);
        int count = reduced ? 4 : Math.max(4, Math.min(12, def.points()));
        double baseY = 1.6 + p * 0.7;
        List<Point3D> points = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            double frac = count == 1 ? 0.0 : (double) i / (count - 1);
            double x = (frac - 0.5) * Math.min(1.6, def.radius());
            points.add(new Point3D(x, baseY + Math.sin(frac * Math.PI) * 0.12, 0.0));
        }
        return points;
    }

    public static List<Point3D> sampleCinematicCue(EffectDefinition def, double progress01, boolean reduced) {
        double p = clamp01(progress01);
        int count = effectivePointCount(def, reduced);
        double r = Math.max(0.6, def.radius() * (0.4 + 0.6 * p));
        int ringCount = Math.max(6, reduced ? count : (int) Math.round(count * 0.65));
        List<Point3D> points = new ArrayList<>(count + 4);
        for (int i = 0; i < ringCount; i++) {
            double angle = (2.0 * Math.PI * i) / ringCount;
            points.add(new Point3D(Math.cos(angle) * r, 0.12, Math.sin(angle) * r));
        }
        if (!reduced) {
            int pillarLevels = Math.max(1, (count - ringCount) / 4);
            for (int c = 0; c < 4; c++) {
                double angle = c * (Math.PI * 0.5);
                double px = Math.cos(angle) * r;
                double pz = Math.sin(angle) * r;
                for (int h = 1; h <= pillarLevels; h++) {
                    points.add(new Point3D(px, 0.25 + h * 0.55, pz));
                }
            }
        }
        return points;
    }

    private static double[] normalizeOrDefault(double x, double y, double z, double dx, double dy, double dz) {
        double len = Math.sqrt(x * x + y * y + z * z);
        if (!Double.isFinite(len) || len < 1e-6) {
            return new double[]{dx, dy, dz};
        }
        return new double[]{x / len, y / len, z / len};
    }

    private static double clamp01(double value) {
        if (!Double.isFinite(value)) {
            return 0.0;
        }
        return Math.max(0.0, Math.min(1.0, value));
    }
}
