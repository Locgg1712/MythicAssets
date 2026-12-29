package dev.mythicassets.core.boss;

import dev.mythicassets.core.effect.EffectSamplePlanner.Point3D;
import dev.mythicassets.core.model.BossDefinition;

import java.util.ArrayList;
import java.util.List;

/**
 * Pure Java geometry planner and hitbox matcher for boss telegraphs.
 * Both {@link #samplePoints} and {@link #isPointInside} share the exact same Minecraft yaw
 * basis and shape dimensions so visual danger zones always match actual damage hitboxes.
 */
public final class TelegraphGeometry {

    private static final double EPS = 1e-9;

    private TelegraphGeometry() {
    }

    /**
     * Minecraft yaw convention: 0° = +Z (south), 90° = -X (west), 180° = -Z (north), 270° = +X (east).
     */
    public static double[] basisVectors(double facingYawDeg) {
        double rad = Math.toRadians(facingYawDeg);
        double fx = -Math.sin(rad);
        double fz = Math.cos(rad);
        double rx = -fz;
        double rz = fx;
        return new double[] {fx, fz, rx, rz};
    }

    public static List<Point3D> samplePoints(
        BossDefinition.TelegraphAttackSpec attack,
        double facingYawDeg,
        double progress01,
        boolean reduced
    ) {
        double p = clamp01(progress01);
        double[] b = basisVectors(facingYawDeg);
        double fx = b[0], fz = b[1], rx = b[2], rz = b[3];
        double y = 0.08;
        return switch (attack.shape()) {
            case CIRCLE -> sampleCircle(attack.radius(), p, reduced, y);
            case ARC -> sampleArc(attack.radius(), attack.angleDegrees(), fx, fz, rx, rz, p, reduced, y);
            case LINE -> sampleLine(attack.radius(), attack.width(), fx, fz, rx, rz, p, reduced, y);
        };
    }

    public static boolean isPointInside(
        BossDefinition.TelegraphAttackSpec attack,
        double originX, double originZ,
        double facingYawDeg,
        double targetX, double targetZ
    ) {
        double dx = targetX - originX;
        double dz = targetZ - originZ;
        double distSq = dx * dx + dz * dz;
        double r = attack.radius();
        double[] b = basisVectors(facingYawDeg);
        double fx = b[0], fz = b[1], rx = b[2], rz = b[3];

        return switch (attack.shape()) {
            case CIRCLE -> distSq <= (r * r) + EPS;
            case ARC -> {
                if (distSq > (r * r) + EPS) {
                    yield false;
                }
                if (distSq < EPS) {
                    yield true;
                }
                double dist = Math.sqrt(distSq);
                double dot = (dx * fx + dz * fz) / dist;
                double clamped = Math.max(-1.0, Math.min(1.0, dot));
                double angleDeg = Math.toDegrees(Math.acos(clamped));
                yield angleDeg <= (attack.angleDegrees() * 0.5) + 1e-6;
            }
            case LINE -> {
                double forward = dx * fx + dz * fz;
                double lateral = dx * rx + dz * rz;
                yield forward >= -EPS && forward <= r + EPS && Math.abs(lateral) <= (attack.width() * 0.5) + EPS;
            }
        };
    }

    private static List<Point3D> sampleCircle(double radius, double p, boolean reduced, double y) {
        int rimCount = reduced ? 10 : 24;
        List<Point3D> points = new ArrayList<>(rimCount + (reduced ? 0 : 12));
        for (int i = 0; i < rimCount; i++) {
            double angle = (2.0 * Math.PI * i) / rimCount;
            points.add(new Point3D(Math.cos(angle) * radius, y, Math.sin(angle) * radius));
        }
        if (!reduced) {
            double fillR = Math.max(0.15, radius * (0.2 + 0.8 * p));
            int fillCount = 12;
            for (int i = 0; i < fillCount; i++) {
                double angle = (2.0 * Math.PI * i) / fillCount;
                points.add(new Point3D(Math.cos(angle) * fillR, y, Math.sin(angle) * fillR));
            }
        }
        return points;
    }

    private static List<Point3D> sampleArc(
        double radius, double angleDegrees,
        double fx, double fz, double rx, double rz,
        double p, boolean reduced, double y
    ) {
        double halfRad = Math.toRadians(angleDegrees * 0.5);
        int arcSteps = reduced ? 7 : 16;
        int edgeSteps = reduced ? 3 : 6;
        List<Point3D> points = new ArrayList<>(arcSteps + edgeSteps * 2 + (reduced ? 0 : arcSteps));

        // Left and right boundary rays so dodge direction stays crisp even in reduced mode
        double[] signs = {-1.0, 1.0};
        for (double s : signs) {
            double ang = s * halfRad;
            double dx = fx * Math.cos(ang) + rx * Math.sin(ang);
            double dz = fz * Math.cos(ang) + rz * Math.sin(ang);
            for (int i = 1; i <= edgeSteps; i++) {
                double d = (radius * i) / edgeSteps;
                points.add(new Point3D(dx * d, y, dz * d));
            }
        }

        // Outer arc rim at exact attack radius
        for (int i = 0; i < arcSteps; i++) {
            double frac = arcSteps == 1 ? 0.5 : (double) i / (arcSteps - 1);
            double ang = -halfRad + (2.0 * halfRad * frac);
            double dx = fx * Math.cos(ang) + rx * Math.sin(ang);
            double dz = fz * Math.cos(ang) + rz * Math.sin(ang);
            points.add(new Point3D(dx * radius, y, dz * radius));
        }

        // Sweeping timing ring in normal mode
        if (!reduced) {
            double fillR = Math.max(0.2, radius * (0.25 + 0.75 * p));
            for (int i = 0; i < arcSteps; i++) {
                double frac = arcSteps == 1 ? 0.5 : (double) i / (arcSteps - 1);
                double ang = -halfRad + (2.0 * halfRad * frac);
                double dx = fx * Math.cos(ang) + rx * Math.sin(ang);
                double dz = fz * Math.cos(ang) + rz * Math.sin(ang);
                points.add(new Point3D(dx * fillR, y, dz * fillR));
            }
        }
        return points;
    }

    private static List<Point3D> sampleLine(
        double length, double width,
        double fx, double fz, double rx, double rz,
        double p, boolean reduced, double y
    ) {
        double halfW = width * 0.5;
        int lenSteps = reduced ? 5 : 10;
        int capSteps = reduced ? 3 : 6;
        List<Point3D> points = new ArrayList<>(lenSteps * 2 + capSteps + (reduced ? 0 : capSteps));

        // Left & right corridor edges
        for (int i = 0; i <= lenSteps; i++) {
            double f = (length * i) / lenSteps;
            points.add(new Point3D(fx * f - rx * halfW, y, fz * f - rz * halfW));
            points.add(new Point3D(fx * f + rx * halfW, y, fz * f + rz * halfW));
        }
        // Front cap at exact length
        for (int i = 0; i < capSteps; i++) {
            double frac = capSteps == 1 ? 0.5 : (double) i / (capSteps - 1);
            double lat = -halfW + width * frac;
            points.add(new Point3D(fx * length + rx * lat, y, fz * length + rz * lat));
        }
        // Advancing timing bar in normal mode
        if (!reduced) {
            double f = Math.max(0.1, length * p);
            for (int i = 0; i < capSteps; i++) {
                double frac = capSteps == 1 ? 0.5 : (double) i / (capSteps - 1);
                double lat = -halfW + width * frac;
                points.add(new Point3D(fx * f + rx * lat, y, fz * f + rz * lat));
            }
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
