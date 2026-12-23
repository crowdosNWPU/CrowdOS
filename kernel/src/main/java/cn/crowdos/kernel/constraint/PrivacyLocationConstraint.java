/*
 * Copyright 2019-2025 CrowdOS Group, Northwestern Polytechnical University. <https://github.com/crowdosNWPU/CrowdOS>
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *   https://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * imitations under the License.
 */
package cn.crowdos.kernel.constraint;

import cn.crowdos.kernel.Decomposer;

import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import java.util.Random;

/**
 * Location constraint enforcing planar Laplace Geo-Indistinguishability around a target {@link Coordinate}.
 *
 * <p>Perturbation follows the exact 2D planar Laplace distribution
 * {@code D_epsilon(x0)(x) = (epsilon^2 / (2 * pi)) * exp(-epsilon * d(x0, x))},
 * sampled in polar coordinates with uniform angle {@code theta ~ U[0, 2*pi)} and radial distance
 * {@code r ~ Gamma(2, rate = epsilon)} via {@code r = -(ln(u1) + ln(u2)) / epsilon}.</p>
 */
public class PrivacyLocationConstraint implements Constraint {

    private final Coordinate targetLocation;
    private final double epsilon;
    private final double radius;
    private final Long seed;
    private final Random random;

    /**
     * Creates a geo-indistinguishable spatial constraint using a non-deterministic {@link Random}.
     *
     * @param targetLocation target task coordinate (non-null)
     * @param epsilon        privacy budget parameter ({@code > 0}; larger epsilon adds less noise)
     * @param radius         maximum accepted distance from {@code targetLocation} ({@code > 0})
     */
    public PrivacyLocationConstraint(Coordinate targetLocation, double epsilon, double radius) {
        this(targetLocation, epsilon, radius, null);
    }

    /**
     * Creates a deterministic geo-indistinguishable spatial constraint backed by a seeded {@link Random}.
     *
     * @param targetLocation target task coordinate (non-null)
     * @param epsilon        privacy budget parameter ({@code > 0}; larger epsilon adds less noise)
     * @param radius         maximum accepted distance from {@code targetLocation} ({@code > 0})
     * @param seed           seed for deterministic planar Laplace sampling
     */
    public PrivacyLocationConstraint(Coordinate targetLocation, double epsilon, double radius, long seed) {
        this(targetLocation, epsilon, radius, Long.valueOf(seed));
    }

    private PrivacyLocationConstraint(Coordinate targetLocation, double epsilon, double radius, Long seed) {
        if (targetLocation == null) {
            throw new IllegalArgumentException("Target location must not be null");
        }
        if (Double.isNaN(epsilon) || Double.isInfinite(epsilon) || epsilon <= 0.0) {
            throw new IllegalArgumentException("Epsilon must be finite and > 0, got: " + epsilon);
        }
        if (Double.isNaN(radius) || Double.isInfinite(radius) || radius <= 0.0) {
            throw new IllegalArgumentException("Radius must be finite and > 0, got: " + radius);
        }
        this.targetLocation = targetLocation;
        this.epsilon = epsilon;
        this.radius = radius;
        this.seed = seed;
        this.random = (seed == null) ? new Random() : new Random(seed.longValue());
    }

    public Coordinate getTargetLocation() {
        return targetLocation;
    }

    public double getEpsilon() {
        return epsilon;
    }

    public double getRadius() {
        return radius;
    }

    /**
     * Returns the configured deterministic seed, or {@code null} if constructed without an explicit seed.
     *
     * @return seed or {@code null}
     */
    public Long getSeed() {
        return seed;
    }

    /**
     * Perturbs {@code original} using this constraint's privacy parameter {@code epsilon} and internal {@link Random}.
     *
     * @param original true coordinate to protect
     * @return perturbed coordinate
     */
    public Coordinate perturb(Coordinate original) {
        return perturb(original, this.random);
    }

    /**
     * Perturbs {@code original} using this constraint's privacy parameter {@code epsilon} and the supplied {@link Random}.
     *
     * @param original true coordinate to protect
     * @param rng      random number generator (pass a seeded instance for deterministic perturbation)
     * @return perturbed coordinate
     */
    public Coordinate perturb(Coordinate original, Random rng) {
        return perturb(original, this.epsilon, rng);
    }

    /**
     * Applies planar Laplace Geo-Indistinguishability perturbation to {@code original}.
     *
     * @param original true coordinate to protect
     * @param epsilon  privacy parameter ({@code > 0})
     * @param rng      random number generator
     * @return perturbed coordinate
     */
    public static Coordinate perturb(Coordinate original, double epsilon, Random rng) {
        if (original == null) {
            throw new IllegalArgumentException("Original coordinate must not be null");
        }
        if (Double.isNaN(epsilon) || Double.isInfinite(epsilon) || epsilon <= 0.0) {
            throw new IllegalArgumentException("Epsilon must be finite and > 0, got: " + epsilon);
        }
        if (rng == null) {
            throw new IllegalArgumentException("Random instance must not be null");
        }
        double theta = 2.0 * Math.PI * rng.nextDouble();
        double u1 = 1.0 - rng.nextDouble();
        double u2 = 1.0 - rng.nextDouble();
        double radialDistance = -(Math.log(u1) + Math.log(u2)) / epsilon;

        double perturbedLon = original.getLongitude() + radialDistance * Math.cos(theta);
        double perturbedLat = original.getLatitude() + radialDistance * Math.sin(theta);
        return new Coordinate(perturbedLon, perturbedLat);
    }

    /**
     * Returns the theoretical expected radial perturbation distance {@code E[r] = 2 / epsilon}
     * of the planar Laplace Geo-Indistinguishability mechanism.
     *
     * @param epsilon privacy budget parameter ({@code > 0})
     * @return expected perturbation distance {@code 2.0 / epsilon}
     */
    public static double expectedPerturbationDistance(double epsilon) {
        if (Double.isNaN(epsilon) || Double.isInfinite(epsilon) || epsilon <= 0.0) {
            throw new IllegalArgumentException("Epsilon must be finite and > 0, got: " + epsilon);
        }
        return 2.0 / epsilon;
    }

    /**
     * Applies planar Laplace Geo-Indistinguishability perturbation to {@code original} and clamps
     * the resulting coordinate into the bounding box {@code [minX, maxX] x [minY, maxY]}.
     *
     * @param original true coordinate to protect
     * @param epsilon  privacy parameter ({@code > 0})
     * @param random   random number generator (pass a seeded instance for deterministic perturbation)
     * @param minX     minimum longitude / X bound
     * @param maxX     maximum longitude / X bound ({@code >= minX})
     * @param minY     minimum latitude / Y bound
     * @param maxY     maximum latitude / Y bound ({@code >= minY})
     * @return perturbed coordinate clamped within the specified bounds
     */
    public static Coordinate perturbClamped(
            Coordinate original,
            double epsilon,
            Random random,
            double minX,
            double maxX,
            double minY,
            double maxY) {
        if (Double.isNaN(minX) || Double.isInfinite(minX)
                || Double.isNaN(maxX) || Double.isInfinite(maxX)
                || minX > maxX) {
            throw new IllegalArgumentException(
                    "Invalid X bounds: [" + minX + ", " + maxX + "]");
        }
        if (Double.isNaN(minY) || Double.isInfinite(minY)
                || Double.isNaN(maxY) || Double.isInfinite(maxY)
                || minY > maxY) {
            throw new IllegalArgumentException(
                    "Invalid Y bounds: [" + minY + ", " + maxY + "]");
        }
        Coordinate perturbed = perturb(original, epsilon, random);
        double clampedX = Math.max(minX, Math.min(maxX, perturbed.getLongitude()));
        double clampedY = Math.max(minY, Math.min(maxY, perturbed.getLatitude()));
        return new Coordinate(clampedX, clampedY);
    }

    @Override
    public boolean satisfy(Condition condition) {
        if (!(condition instanceof Coordinate)) {
            return false;
        }
        Coordinate perturbed = perturb((Coordinate) condition);
        return perturbed.distanceTo(targetLocation) <= radius;
    }

    @Override
    public Class<? extends Condition> getConditionClass() {
        return Coordinate.class;
    }

    @Override
    public Decomposer<Constraint> decomposer() {
        if (seed == null) {
            List<Class<?>> argsClass = Arrays.<Class<?>>asList(Coordinate.class, double.class, double.class);
            List<Object> args = Arrays.<Object>asList(targetLocation, epsilon, radius);
            return new IndecomposableDecomposerGenerator(argsClass, args, PrivacyLocationConstraint.class);
        }
        List<Class<?>> argsClass = Arrays.<Class<?>>asList(Coordinate.class, double.class, double.class, long.class);
        List<Object> args = Arrays.<Object>asList(targetLocation, epsilon, radius, seed);
        return new IndecomposableDecomposerGenerator(argsClass, args, PrivacyLocationConstraint.class);
    }

    @Override
    public String description() {
        return "PrivacyLocationConstraint(target=" + targetLocation
                + ", epsilon=" + epsilon
                + ", radius=" + radius
                + (seed != null ? ", seed=" + seed : "")
                + ")";
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (!(o instanceof PrivacyLocationConstraint)) return false;
        PrivacyLocationConstraint that = (PrivacyLocationConstraint) o;
        return Double.compare(that.epsilon, epsilon) == 0
                && Double.compare(that.radius, radius) == 0
                && Objects.equals(targetLocation, that.targetLocation)
                && Objects.equals(seed, that.seed);
    }

    @Override
    public int hashCode() {
        return Objects.hash(targetLocation, epsilon, radius, seed);
    }

    @Override
    public String toString() {
        return description();
    }
}
