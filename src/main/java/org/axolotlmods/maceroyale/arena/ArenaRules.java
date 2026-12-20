package org.axolotlmods.maceroyale.arena;

import java.util.List;

public final class ArenaRules {
    private ArenaRules() {
    }

    public record Bounds(double minX, double minZ, double maxX, double maxZ) {
        public Bounds {
            if (!Double.isFinite(minX) || !Double.isFinite(minZ) || !Double.isFinite(maxX)
                    || !Double.isFinite(maxZ) || minX >= maxX || minZ >= maxZ) {
                throw new IllegalArgumentException("Invalid arena bounds.");
            }
        }

        public boolean contains(double x, double z) {
            return x >= minX && x < maxX && z >= minZ && z < maxZ;
        }

        public Bounds scaleToward(double centerX, double centerZ, double scale) {
            return new Bounds(centerX + (minX - centerX) * scale, centerZ + (minZ - centerZ) * scale,
                    centerX + (maxX - centerX) * scale, centerZ + (maxZ - centerZ) * scale);
        }

        public double distance(double centerX, double centerZ, double x, double z) {
            double xRadius = x < centerX ? centerX - minX : maxX - centerX;
            double zRadius = z < centerZ ? centerZ - minZ : maxZ - centerZ;
            return Math.max(Math.abs(x - centerX) / xRadius, Math.abs(z - centerZ) / zRadius);
        }
    }

    public record Settings(int initialSeconds, int shrinkSeconds, int holdSeconds,
                           List<Double> scales, int damageIntervalSeconds, float damage,
                           double coreThreshold, double middleThreshold, int airdropHeight) {
        public Settings {
            if (initialSeconds < 0 || initialSeconds > 86400 || shrinkSeconds < 1 || shrinkSeconds > 86400
                    || holdSeconds < 0 || holdSeconds > 86400 || damageIntervalSeconds < 1
                    || damageIntervalSeconds > 60 || !(damage > 0 && damage <= 40)
                    || !(coreThreshold > 0 && coreThreshold < middleThreshold && middleThreshold < 1)
                    || airdropHeight < 16 || airdropHeight > 256 || scales == null || scales.isEmpty()
                    || scales.size() > 24) {
                throw new IllegalArgumentException("Invalid arena settings.");
            }
            double previous = 1;
            for (Double scale : scales) {
                if (scale == null || !(scale >= 0.01 && scale < previous)) {
                    throw new IllegalArgumentException("Shrink scales must decrease and stay between 0.01 and 1.");
                }
                previous = scale;
            }
            scales = List.copyOf(scales);
        }

        public static Settings defaults() {
            return new Settings(120, 45, 45, List.of(0.78, 0.56, 0.36, 0.20, 0.09, 0.03),
                    1, 2, 0.28, 0.62, 55);
        }

        public int chestTier(double distance) {
            return distance <= coreThreshold ? 2 : distance <= middleThreshold ? 1 : 0;
        }

        public Zone zoneAt(long elapsedTicks) {
            long remaining = Math.max(0, elapsedTicks);
            long initialTicks = 20L * initialSeconds;
            if (remaining < initialTicks) {
                return new Zone(1, 0, Mode.HOLDING, initialTicks - remaining);
            }
            remaining -= initialTicks;
            long shrinkTicks = 20L * shrinkSeconds;
            long holdTicks = 20L * holdSeconds;
            double previous = 1;
            for (int index = 0; index < scales.size(); index++) {
                double next = scales.get(index);
                if (remaining < shrinkTicks) {
                    return new Zone(previous + (next - previous) * remaining / shrinkTicks,
                            index + 1, Mode.SHRINKING, shrinkTicks - remaining);
                }
                remaining -= shrinkTicks;
                if (index == scales.size() - 1) {
                    return new Zone(next, index + 1, Mode.FINAL, 0);
                }
                if (remaining < holdTicks) {
                    return new Zone(next, index + 1, Mode.HOLDING, holdTicks - remaining);
                }
                remaining -= holdTicks;
                previous = next;
            }
            throw new IllegalStateException("Missing final shrink stage.");
        }
    }

    public record Zone(double scale, int phase, Mode mode, long ticksRemaining) {
        public long secondsRemaining() {
            return (ticksRemaining + 19) / 20;
        }
    }

    public enum Mode {
        HOLDING,
        SHRINKING,
        FINAL
    }
}
