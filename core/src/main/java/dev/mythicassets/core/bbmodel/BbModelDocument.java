package dev.mythicassets.core.bbmodel;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Immutable representation of the supported Blockbench {@code .bbmodel} JSON subset.
 */
public record BbModelDocument(
    String name,
    BbResolution resolution,
    Map<String, BbCube> cubes,
    List<BbBone> rootBones,
    List<BbTexture> textures,
    Map<String, BbAnimation> animations,
    List<String> unsupportedFeatures
) {
    public enum LoopMode {
        LOOP,
        HOLD,
        ONCE
    }

    public record BbResolution(int width, int height) {
        public BbResolution {
            if (width <= 0 || height <= 0) {
                throw new IllegalArgumentException("Resolution must be positive: " + width + "x" + height);
            }
        }
    }

    public record BbFace(double[] uv, int textureIndex) {
        public BbFace {
            uv = uv == null ? new double[] {0, 0, 16, 16} : uv.clone();
        }

        @Override
        public double[] uv() {
            return uv.clone();
        }
    }

    public record BbCube(
        String uuid,
        String name,
        double[] from,
        double[] to,
        double[] origin,
        double[] rotation,
        Map<String, BbFace> faces
    ) {
        public BbCube {
            Objects.requireNonNull(uuid, "uuid");
            name = (name == null || name.isBlank()) ? "cube" : name.trim();
            from = vec3(from, 0.0);
            to = vec3(to, 1.0);
            origin = vec3(origin, 0.0);
            rotation = vec3(rotation, 0.0);
            faces = faces == null ? Map.of() : Collections.unmodifiableMap(new LinkedHashMap<>(faces));
        }

        @Override
        public double[] from() {
            return from.clone();
        }

        @Override
        public double[] to() {
            return to.clone();
        }

        @Override
        public double[] origin() {
            return origin.clone();
        }

        @Override
        public double[] rotation() {
            return rotation.clone();
        }
    }

    public record BbBone(
        String uuid,
        String name,
        double[] origin,
        double[] rotation,
        List<String> cubeUuids,
        List<BbBone> children
    ) {
        public BbBone {
            Objects.requireNonNull(uuid, "uuid");
            name = (name == null || name.isBlank()) ? "bone" : name.trim();
            origin = vec3(origin, 0.0);
            rotation = vec3(rotation, 0.0);
            cubeUuids = cubeUuids == null ? List.of() : List.copyOf(cubeUuids);
            children = children == null ? List.of() : List.copyOf(children);
        }

        @Override
        public double[] origin() {
            return origin.clone();
        }

        @Override
        public double[] rotation() {
            return rotation.clone();
        }
    }

    public record BbTexture(int index, String name, byte[] pngBytes, String sourcePath) {
        public BbTexture {
            name = (name == null || name.isBlank()) ? "tex_" + index : name.trim();
            pngBytes = pngBytes == null ? new byte[0] : pngBytes.clone();
            sourcePath = sourcePath == null ? "" : sourcePath;
        }

        @Override
        public byte[] pngBytes() {
            return pngBytes.clone();
        }
    }

    public record BbKeyframe(double timeSeconds, String channel, double[] value, String interpolation) {
        public BbKeyframe {
            channel = channel == null ? "rotation" : channel.trim().toLowerCase(java.util.Locale.ROOT);
            value = vec3(value, "scale".equals(channel) ? 1.0 : 0.0);
            interpolation = (interpolation == null || interpolation.isBlank())
                ? "linear"
                : interpolation.trim().toLowerCase(java.util.Locale.ROOT);
        }

        @Override
        public double[] value() {
            return value.clone();
        }
    }

    public record BbAnimation(
        String name,
        LoopMode loopMode,
        double lengthSeconds,
        Map<String, List<BbKeyframe>> boneKeyframes
    ) {
        public BbAnimation {
            name = (name == null || name.isBlank()) ? "unnamed" : name.trim();
            loopMode = loopMode == null ? LoopMode.ONCE : loopMode;
            lengthSeconds = Math.max(0.0, lengthSeconds);
            if (boneKeyframes == null || boneKeyframes.isEmpty()) {
                boneKeyframes = Map.of();
            } else {
                Map<String, List<BbKeyframe>> copy = new LinkedHashMap<>();
                for (Map.Entry<String, List<BbKeyframe>> e : boneKeyframes.entrySet()) {
                    copy.put(e.getKey(), e.getValue() == null ? List.of() : List.copyOf(e.getValue()));
                }
                boneKeyframes = Collections.unmodifiableMap(copy);
            }
        }
    }

    public BbModelDocument {
        name = (name == null || name.isBlank()) ? "model" : name.trim();
        resolution = resolution == null ? new BbResolution(16, 16) : resolution;
        cubes = cubes == null ? Map.of() : Collections.unmodifiableMap(new LinkedHashMap<>(cubes));
        rootBones = rootBones == null ? List.of() : List.copyOf(rootBones);
        textures = textures == null ? List.of() : List.copyOf(textures);
        animations = animations == null ? Map.of() : Collections.unmodifiableMap(new LinkedHashMap<>(animations));
        unsupportedFeatures = unsupportedFeatures == null ? List.of() : List.copyOf(unsupportedFeatures);
    }

    public List<String> allBoneNames() {
        List<String> out = new ArrayList<>();
        for (BbBone b : rootBones) {
            collectBoneNames(b, out);
        }
        return Collections.unmodifiableList(out);
    }

    private static void collectBoneNames(BbBone bone, List<String> out) {
        out.add(bone.name());
        for (BbBone child : bone.children()) {
            collectBoneNames(child, out);
        }
    }

    static double[] vec3(double[] raw, double fill) {
        double[] out = new double[3];
        Arrays.fill(out, fill);
        if (raw != null) {
            for (int i = 0; i < Math.min(3, raw.length); i++) {
                out[i] = Double.isFinite(raw[i]) ? raw[i] : fill;
            }
        }
        return out;
    }
}
