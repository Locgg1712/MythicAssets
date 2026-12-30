package dev.mythicassets.core.bbmodel;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Pure Java hierarchical bone animation evaluator supporting {@code LOOP} (seamless modulo wrap),
 * {@code HOLD} (clamp at end), {@code ONCE} (return to rest pose), and {@code linear}, {@code step},
 * and {@code catmullrom} keyframe interpolation.
 */
public final class BbAnimationEvaluator {

    public record BonePose(
        String boneName,
        double[] translationBlocks,
        double[] rotationDegrees,
        double[] scale,
        boolean visible,
        boolean emissive
    ) {
        public BonePose(
            String boneName,
            double[] translationBlocks,
            double[] rotationDegrees,
            double[] scale
        ) {
            this(boneName, translationBlocks, rotationDegrees, scale, true, false);
        }

        public BonePose {
            translationBlocks = BbModelDocument.vec3(translationBlocks, 0.0);
            rotationDegrees = BbModelDocument.vec3(rotationDegrees, 0.0);
            scale = BbModelDocument.vec3(scale, 1.0);
        }

        @Override
        public double[] translationBlocks() {
            return translationBlocks.clone();
        }

        @Override
        public double[] rotationDegrees() {
            return rotationDegrees.clone();
        }

        @Override
        public double[] scale() {
            return scale.clone();
        }
    }

    public enum AnimationPriority {
        IDLE(0),
        WALK(1),
        ACTION(2),
        HIT(3),
        DEATH(4);

        private final int rank;

        AnimationPriority(int rank) {
            this.rank = rank;
        }

        public int rank() {
            return rank;
        }

        public boolean canOverride(AnimationPriority current) {
            return current == null || this.rank >= current.rank;
        }
    }

    public static double lerpAngleDegrees(double fromDeg, double toDeg, double alpha) {
        double t = Math.max(0.0, Math.min(1.0, Double.isFinite(alpha) ? alpha : 1.0));
        double diff = ((toDeg - fromDeg + 540.0) % 360.0) - 180.0;
        if (diff < -180.0) {
            diff += 360.0;
        }
        return fromDeg + diff * t;
    }

    public static Map<String, BonePose> blendPoses(
        Map<String, BonePose> from,
        Map<String, BonePose> to,
        double alpha
    ) {
        if (to == null || to.isEmpty()) {
            return Map.of();
        }
        if (from == null || from.isEmpty() || alpha >= 1.0) {
            return to;
        }
        double t = Math.max(0.0, Math.min(1.0, Double.isFinite(alpha) ? alpha : 1.0));
        Map<String, BonePose> out = new LinkedHashMap<>();
        for (Map.Entry<String, BonePose> e : to.entrySet()) {
            BonePose target = e.getValue();
            BonePose start = from.get(e.getKey());
            if (start == null) {
                out.put(e.getKey(), target);
                continue;
            }
            double[] st = start.translationBlocks();
            double[] tt = target.translationBlocks();
            double[] sr = start.rotationDegrees();
            double[] tr = target.rotationDegrees();
            double[] ss = start.scale();
            double[] ts = target.scale();
            double[] bt = {st[0] + (tt[0] - st[0]) * t, st[1] + (tt[1] - st[1]) * t, st[2] + (tt[2] - st[2]) * t};
            double[] br = {lerpAngleDegrees(sr[0], tr[0], t), lerpAngleDegrees(sr[1], tr[1], t), lerpAngleDegrees(sr[2], tr[2], t)};
            double[] bs = {ss[0] + (ts[0] - ss[0]) * t, ss[1] + (ts[1] - ss[1]) * t, ss[2] + (ts[2] - ss[2]) * t};
            out.put(e.getKey(), new BonePose(e.getKey(), bt, br, bs, target.visible(), target.emissive()));
        }
        return Collections.unmodifiableMap(out);
    }

    private BbAnimationEvaluator() {
    }

    public static Map<String, BonePose> evaluatePose(BbModelDocument doc, String animationName, double timeSeconds) {
        if (doc == null) {
            return Map.of();
        }
        BbModelDocument.BbAnimation anim = (animationName == null || animationName.isBlank())
            ? null
            : findAnimationIgnoreCase(doc, animationName);
        double evalTime = resolveEvalTime(anim, timeSeconds);
        boolean active = anim != null && evalTime >= 0.0;

        Map<String, BonePose> poses = new LinkedHashMap<>();
        double[] zeroPos = {0.0, 0.0, 0.0};
        double[] zeroRot = {0.0, 0.0, 0.0};
        double[] oneScale = {1.0, 1.0, 1.0};
        for (BbModelDocument.BbBone root : doc.rootBones()) {
            evaluateBone(root, zeroPos, zeroRot, oneScale, active ? anim : null, evalTime, poses);
        }
        return Collections.unmodifiableMap(poses);
    }

    public static Optional<double[]> evaluateAnchor(
        BbModelDocument doc,
        Map<String, String> anchors,
        String anchorName,
        String animationName,
        double timeSeconds
    ) {
        if (doc == null || anchors == null || anchorName == null || anchorName.isBlank()) {
            return Optional.empty();
        }
        String boneName = anchors.get(anchorName.trim());
        if (boneName == null || boneName.isBlank()) {
            return Optional.empty();
        }
        Map<String, BonePose> poses = evaluatePose(doc, animationName, timeSeconds);
        BonePose pose = poses.get(boneName);
        return pose == null ? Optional.empty() : Optional.of(pose.translationBlocks());
    }

    private static BbModelDocument.BbAnimation findAnimationIgnoreCase(BbModelDocument doc, String name) {
        BbModelDocument.BbAnimation exact = doc.animations().get(name);
        if (exact != null) {
            return exact;
        }
        for (Map.Entry<String, BbModelDocument.BbAnimation> e : doc.animations().entrySet()) {
            if (e.getKey().equalsIgnoreCase(name.trim())) {
                return e.getValue();
            }
        }
        return null;
    }

    private static double resolveEvalTime(BbModelDocument.BbAnimation anim, double rawTime) {
        if (anim == null || !Double.isFinite(rawTime)) {
            return -1.0;
        }
        double t = Math.max(0.0, rawTime);
        double len = anim.lengthSeconds();
        if (len <= 0.0) {
            return 0.0;
        }
        return switch (anim.loopMode()) {
            case LOOP -> {
                double wrapped = t % len;
                yield wrapped < 0.0 ? wrapped + len : wrapped;
            }
            case HOLD -> Math.min(t, len);
            case ONCE -> t > len ? -1.0 : t;
        };
    }

    private static void evaluateBone(
        BbModelDocument.BbBone bone,
        double[] parentWorldPos,
        double[] parentWorldRot,
        double[] parentWorldScale,
        BbModelDocument.BbAnimation anim,
        double evalTime,
        Map<String, BonePose> out
    ) {
        double[] localPosPx = {0.0, 0.0, 0.0};
        double[] localRotDeg = bone.rotation();
        double[] localScale = {1.0, 1.0, 1.0};
        boolean visible = true;
        boolean emissive = false;

        if (anim != null) {
            List<BbModelDocument.BbKeyframe> kfs = anim.boneKeyframes().get(bone.name());
            if (kfs != null && !kfs.isEmpty()) {
                double[] animPos = sampleChannel(kfs, "position", evalTime, new double[] {0.0, 0.0, 0.0});
                double[] animRot = sampleChannel(kfs, "rotation", evalTime, new double[] {0.0, 0.0, 0.0});
                double[] animScale = sampleChannel(kfs, "scale", evalTime, new double[] {1.0, 1.0, 1.0});
                double[] animVis = sampleChannel(kfs, "visibility", evalTime, new double[] {1.0, 1.0, 1.0});
                double[] animEmissive = sampleChannel(kfs, "emissive", evalTime, new double[] {0.0, 0.0, 0.0});
                for (int i = 0; i < 3; i++) {
                    localPosPx[i] += animPos[i];
                    localRotDeg[i] += animRot[i];
                    localScale[i] *= animScale[i];
                }
                visible = animVis[0] > 0.0;
                emissive = animEmissive[0] > 0.0;
            }
        }

        double[] pivotBlocks = bone.origin();
        double[] offsetBlocks = new double[] {
            (pivotBlocks[0] + localPosPx[0]) / 16.0,
            (pivotBlocks[1] + localPosPx[1]) / 16.0,
            (pivotBlocks[2] + localPosPx[2]) / 16.0
        };
        double[] scaledOffset = new double[] {
            offsetBlocks[0] * parentWorldScale[0],
            offsetBlocks[1] * parentWorldScale[1],
            offsetBlocks[2] * parentWorldScale[2]
        };
        double[] rotatedOffset = rotateEuler(scaledOffset, parentWorldRot);

        double[] worldPos = new double[] {
            parentWorldPos[0] + rotatedOffset[0],
            parentWorldPos[1] + rotatedOffset[1],
            parentWorldPos[2] + rotatedOffset[2]
        };
        double[] worldRot = new double[] {
            parentWorldRot[0] + localRotDeg[0],
            parentWorldRot[1] + localRotDeg[1],
            parentWorldRot[2] + localRotDeg[2]
        };
        double[] worldScale = new double[] {
            parentWorldScale[0] * localScale[0],
            parentWorldScale[1] * localScale[1],
            parentWorldScale[2] * localScale[2]
        };

        out.put(bone.name(), new BonePose(bone.name(), worldPos, worldRot, worldScale, visible, emissive));

        for (BbModelDocument.BbBone child : bone.children()) {
            double[] childRelOrigin = {
                child.origin()[0] - bone.origin()[0],
                child.origin()[1] - bone.origin()[1],
                child.origin()[2] - bone.origin()[2]
            };
            BbModelDocument.BbBone relativeChild = new BbModelDocument.BbBone(
                child.uuid(), child.name(), childRelOrigin, child.rotation(), child.cubeUuids(), child.children()
            );
            evaluateBone(relativeChild, worldPos, worldRot, worldScale, anim, evalTime, out);
        }
    }

    private static double[] sampleChannel(
        List<BbModelDocument.BbKeyframe> allKeyframes,
        String channel,
        double time,
        double[] fallback
    ) {
        List<BbModelDocument.BbKeyframe> ch = new ArrayList<>();
        for (BbModelDocument.BbKeyframe kf : allKeyframes) {
            if (kf.channel().equals(channel)) {
                ch.add(kf);
            }
        }
        if (ch.isEmpty()) {
            return fallback.clone();
        }
        if (ch.size() == 1 || time <= ch.get(0).timeSeconds()) {
            return ch.get(0).value();
        }
        BbModelDocument.BbKeyframe last = ch.get(ch.size() - 1);
        if (time >= last.timeSeconds()) {
            return last.value();
        }
        for (int i = 0; i < ch.size() - 1; i++) {
            BbModelDocument.BbKeyframe a = ch.get(i);
            BbModelDocument.BbKeyframe b = ch.get(i + 1);
            if (time >= a.timeSeconds() && time <= b.timeSeconds()) {
                double span = b.timeSeconds() - a.timeSeconds();
                if (span <= 0.0 || "step".equals(a.interpolation())) {
                    return a.value();
                }
                double t = (time - a.timeSeconds()) / span;
                if ("catmullrom".equals(a.interpolation()) || "catmullrom".equals(b.interpolation())) {
                    BbModelDocument.BbKeyframe p0 = ch.get(Math.max(0, i - 1));
                    BbModelDocument.BbKeyframe p3 = ch.get(Math.min(ch.size() - 1, i + 2));
                    return catmullRom(p0.value(), a.value(), b.value(), p3.value(), t);
                }
                return lerp(a.value(), b.value(), t);
            }
        }
        return last.value();
    }

    private static double[] lerp(double[] a, double[] b, double t) {
        return new double[] {
            a[0] + (b[0] - a[0]) * t,
            a[1] + (b[1] - a[1]) * t,
            a[2] + (b[2] - a[2]) * t
        };
    }

    private static double[] catmullRom(double[] p0, double[] p1, double[] p2, double[] p3, double t) {
        double t2 = t * t;
        double t3 = t2 * t;
        double[] out = new double[3];
        for (int i = 0; i < 3; i++) {
            out[i] = 0.5 * (
                (2.0 * p1[i])
                    + (-p0[i] + p2[i]) * t
                    + (2.0 * p0[i] - 5.0 * p1[i] + 4.0 * p2[i] - p3[i]) * t2
                    + (-p0[i] + 3.0 * p1[i] - 3.0 * p2[i] + p3[i]) * t3
            );
        }
        return out;
    }

    static double[] rotateEuler(double[] v, double[] deg) {
        double x = v[0];
        double y = v[1];
        double z = v[2];

        double rx = Math.toRadians(deg[0]);
        double cx = Math.cos(rx);
        double sx = Math.sin(rx);
        double y1 = y * cx - z * sx;
        double z1 = y * sx + z * cx;
        y = y1;
        z = z1;

        double ry = Math.toRadians(deg[1]);
        double cy = Math.cos(ry);
        double sy = Math.sin(ry);
        double x2 = x * cy + z * sy;
        double z2 = -x * sy + z * cy;
        x = x2;
        z = z2;

        double rz = Math.toRadians(deg[2]);
        double cz = Math.cos(rz);
        double sz = Math.sin(rz);
        double x3 = x * cz - y * sz;
        double y3 = x * sz + y * cz;
        return new double[] {x3, y3, z};
    }
}
