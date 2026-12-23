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
package cn.crowdos.kernel.algorithms;

import java.util.Objects;

/**
 * Immutable metadata descriptor for a registered CrowdOS algorithm,
 * optionally enriched with {@link PaperReference} academic citation information.
 */
public final class AlgorithmMetadata {

    private final String name;
    private final String paperTitle;
    private final String authors;
    private final String venue;
    private final int year;
    private final String category;
    private final String summary;
    private final boolean hasPaperReference;

    public AlgorithmMetadata(
            String name,
            String paperTitle,
            String authors,
            String venue,
            int year,
            String category,
            String summary,
            boolean hasPaperReference) {
        if (name == null || name.trim().isEmpty()) {
            throw new IllegalArgumentException("Algorithm name must not be null or blank");
        }
        this.name = name.trim();
        this.paperTitle = safeString(paperTitle);
        this.authors = safeString(authors);
        this.venue = safeString(venue);
        this.year = year;
        this.category = safeString(category);
        this.summary = safeString(summary);
        this.hasPaperReference = hasPaperReference;
    }

    /**
     * Creates metadata for an algorithm without an associated {@link PaperReference}.
     *
     * @param name registered algorithm name
     * @return algorithm metadata with {@code hasPaperReference == false}
     */
    public static AlgorithmMetadata withoutPaperReference(String name) {
        return new AlgorithmMetadata(name, "", "", "", 0, "", "", false);
    }

    /**
     * Creates metadata from a {@link PaperReference} annotation.
     *
     * @param name registered algorithm name
     * @param ref  paper reference annotation, or {@code null}
     * @return algorithm metadata instance
     */
    public static AlgorithmMetadata fromPaperReference(String name, PaperReference ref) {
        if (ref == null) {
            return withoutPaperReference(name);
        }
        return new AlgorithmMetadata(
                name,
                ref.title(),
                ref.authors(),
                ref.venue(),
                ref.year(),
                ref.category(),
                ref.summary(),
                true
        );
    }

    /**
     * Resolves {@link AlgorithmMetadata} by searching the supplied classes (including their
     * superclass and interface hierarchies) for a {@link PaperReference} annotation.
     *
     * @param name           registered algorithm name
     * @param annotatedTypes candidate classes (e.g., {@link AlgoFactory} and/or {@link AlgoFactoryProvider})
     * @return resolved algorithm metadata
     */
    public static AlgorithmMetadata resolve(String name, Class<?>... annotatedTypes) {
        if (annotatedTypes != null) {
            for (Class<?> type : annotatedTypes) {
                PaperReference ref = findPaperReference(type);
                if (ref != null) {
                    return fromPaperReference(name, ref);
                }
            }
        }
        return withoutPaperReference(name);
    }

    /**
     * Finds {@link PaperReference} on the given class, its superclasses, or its implemented interfaces.
     *
     * @param type class to inspect
     * @return matching {@link PaperReference}, or {@code null} if absent
     */
    public static PaperReference findPaperReference(Class<?> type) {
        Class<?> current = type;
        while (current != null && current != Object.class) {
            PaperReference direct = current.getAnnotation(PaperReference.class);
            if (direct != null) {
                return direct;
            }
            for (Class<?> iface : current.getInterfaces()) {
                PaperReference fromIface = findPaperReferenceOnInterface(iface);
                if (fromIface != null) {
                    return fromIface;
                }
            }
            current = current.getSuperclass();
        }
        return null;
    }

    private static PaperReference findPaperReferenceOnInterface(Class<?> iface) {
        if (iface == null) {
            return null;
        }
        PaperReference direct = iface.getAnnotation(PaperReference.class);
        if (direct != null) {
            return direct;
        }
        for (Class<?> superIface : iface.getInterfaces()) {
            PaperReference found = findPaperReferenceOnInterface(superIface);
            if (found != null) {
                return found;
            }
        }
        return null;
    }

    private static String safeString(String value) {
        return value == null ? "" : value;
    }

    public String getName() {
        return name;
    }

    public String getPaperTitle() {
        return paperTitle;
    }

    public String getAuthors() {
        return authors;
    }

    public String getVenue() {
        return venue;
    }

    public int getYear() {
        return year;
    }

    public String getCategory() {
        return category;
    }

    public String getSummary() {
        return summary;
    }

    public boolean hasPaperReference() {
        return hasPaperReference;
    }

    /**
     * JavaBean-compatible getter for JSON serializers such as Jackson.
     *
     * @return {@code true} if backed by a {@link PaperReference}
     */
    public boolean isHasPaperReference() {
        return hasPaperReference;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (!(o instanceof AlgorithmMetadata)) return false;
        AlgorithmMetadata that = (AlgorithmMetadata) o;
        return year == that.year
                && hasPaperReference == that.hasPaperReference
                && Objects.equals(name, that.name)
                && Objects.equals(paperTitle, that.paperTitle)
                && Objects.equals(authors, that.authors)
                && Objects.equals(venue, that.venue)
                && Objects.equals(category, that.category)
                && Objects.equals(summary, that.summary);
    }

    @Override
    public int hashCode() {
        return Objects.hash(name, paperTitle, authors, venue, year, category, summary, hasPaperReference);
    }

    @Override
    public String toString() {
        return "AlgorithmMetadata{"
                + "name='" + name + '\''
                + ", paperTitle='" + paperTitle + '\''
                + ", authors='" + authors + '\''
                + ", venue='" + venue + '\''
                + ", year=" + year
                + ", category='" + category + '\''
                + ", summary='" + summary + '\''
                + ", hasPaperReference=" + hasPaperReference
                + '}';
    }
}
