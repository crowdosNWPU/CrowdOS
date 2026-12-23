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
 * limitations under the License.
 */
package cn.crowdos.simsys.dataset;

import cn.crowdos.simsys.scenario.ScenarioSpec;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Registry of {@link RealDatasetAdapter} implementations and built-in anonymized research sample datasets.
 */
public class DatasetRegistry {

    public static final String GEOLIFE_SAMPLE_ID = "geolife_sample";
    public static final String FOURSQUARE_SAMPLE_ID = "foursquare_sample";

    private static final class BuiltInSampleEntry {
        final String id;
        final String name;
        final DatasetFormat format;
        final String description;
        final String resourcePath;

        BuiltInSampleEntry(String id, String name, DatasetFormat format, String description, String resourcePath) {
            this.id = id;
            this.name = name;
            this.format = format;
            this.description = description;
            this.resourcePath = resourcePath;
        }
    }

    private final Map<DatasetFormat, RealDatasetAdapter> adapters = new EnumMap<>(DatasetFormat.class);
    private final Map<String, BuiltInSampleEntry> builtInSamples = new LinkedHashMap<>();

    /**
     * Constructs a registry pre-populated with {@link GeoLifeDatasetAdapter},
     * {@link FoursquareDatasetAdapter}, {@link TaxiTraceDatasetAdapter}, and the two built-in
     * anonymized samples ({@code geolife_sample} and {@code foursquare_sample}).
     */
    public DatasetRegistry() {
        registerAdapter(new GeoLifeDatasetAdapter());
        registerAdapter(new FoursquareDatasetAdapter());
        registerAdapter(new TaxiTraceDatasetAdapter());

        builtInSamples.put(GEOLIFE_SAMPLE_ID, new BuiltInSampleEntry(
                GEOLIFE_SAMPLE_ID,
                "GeoLife Beijing Haidian Sample",
                DatasetFormat.GEOLIFE,
                "Anonymized multi-user GeoLife .plt GPS trajectories around Beijing Haidian university district",
                "/datasets/geolife_sample.plt"
        ));
        builtInSamples.put(FOURSQUARE_SAMPLE_ID, new BuiltInSampleEntry(
                FOURSQUARE_SAMPLE_ID,
                "Foursquare Urban POI Check-in Sample",
                DatasetFormat.FOURSQUARE,
                "Anonymized urban multi-category POI check-in TSV trace spanning campus, transit, park, and landmark venues",
                "/datasets/foursquare_sample.tsv"
        ));
    }

    /**
     * Registers or replaces a {@link RealDatasetAdapter} for its {@link RealDatasetAdapter#getFormat()}.
     *
     * @param adapter dataset adapter instance
     */
    public void registerAdapter(RealDatasetAdapter adapter) {
        if (adapter == null || adapter.getFormat() == null) {
            throw new IllegalArgumentException("Dataset adapter and format must not be null");
        }
        adapters.put(adapter.getFormat(), adapter);
    }

    /**
     * Returns the registered {@link RealDatasetAdapter} for the given {@link DatasetFormat}.
     *
     * @param format dataset format
     * @return matching adapter
     * @throws IllegalArgumentException if format is null or unregistered
     */
    public RealDatasetAdapter getAdapter(DatasetFormat format) {
        if (format == null) {
            throw new IllegalArgumentException("DatasetFormat must not be null");
        }
        RealDatasetAdapter adapter = adapters.get(format);
        if (adapter == null) {
            throw new IllegalArgumentException("No RealDatasetAdapter registered for format: " + format);
        }
        return adapter;
    }

    /**
     * Returns summaries of all built-in anonymized sample datasets bundled on the classpath.
     *
     * @return immutable list of {@link DatasetSummary}
     */
    public List<DatasetSummary> listBuiltInSamples() {
        List<DatasetSummary> summaries = new ArrayList<>(builtInSamples.size());
        for (BuiltInSampleEntry entry : builtInSamples.values()) {
            ScenarioSpec spec = loadBuiltInSample(entry.id, DatasetImportOptions.defaultOptions());
            int recordCount = 0;
            Object rc = spec.getMetadata().get("recordCount");
            if (rc instanceof Number) {
                recordCount = ((Number) rc).intValue();
            }
            summaries.add(new DatasetSummary(
                    entry.id,
                    entry.name,
                    entry.format,
                    entry.description,
                    entry.resourcePath,
                    spec.getParticipants().size(),
                    spec.getTasks().size(),
                    spec.getTimeSlots(),
                    recordCount
            ));
        }
        return Collections.unmodifiableList(summaries);
    }

    /**
     * Checks whether a built-in sample identifier (or alias) is registered.
     *
     * @param sampleId sample identifier or alias
     * @return {@code true} if resolvable
     */
    public boolean hasBuiltInSample(String sampleId) {
        return resolveSampleEntry(sampleId) != null;
    }

    /**
     * Loads a built-in sample dataset using default import options.
     *
     * @param sampleId sample identifier (e.g., {@code geolife_sample}, {@code foursquare_sample})
     * @return validated {@link ScenarioSpec}
     */
    public ScenarioSpec loadBuiltInSample(String sampleId) {
        return loadBuiltInSample(sampleId, DatasetImportOptions.defaultOptions());
    }

    /**
     * Loads a built-in sample dataset using custom {@link DatasetImportOptions}.
     *
     * @param sampleId sample identifier (e.g., {@code geolife_sample}, {@code geolife},
     *                 {@code foursquare_sample}, {@code foursquare})
     * @param options  import options (uses defaults if {@code null})
     * @return validated {@link ScenarioSpec}
     */
    public ScenarioSpec loadBuiltInSample(String sampleId, DatasetImportOptions options) {
        BuiltInSampleEntry entry = resolveSampleEntry(sampleId);
        if (entry == null) {
            throw new IllegalArgumentException("Unknown built-in dataset sample: " + sampleId);
        }
        DatasetImportOptions effectiveOptions = copyWithDefaultName(options, entry.id);
        String raw = readClasspathResource(entry.resourcePath);
        return importFromText(entry.format, raw, effectiveOptions);
    }

    /**
     * Imports a real-world dataset from a local file or directory path.
     *
     * @param format    dataset format
     * @param inputPath file or directory path
     * @param options   import options (uses defaults if {@code null})
     * @return validated {@link ScenarioSpec}
     * @throws IOException if file reading fails
     */
    public ScenarioSpec importFromFile(DatasetFormat format, Path inputPath, DatasetImportOptions options) throws IOException {
        return getAdapter(format).load(inputPath, options);
    }

    /**
     * Imports a real-world dataset from raw UTF-8 text content.
     *
     * @param format     dataset format
     * @param rawContent raw dataset content
     * @param options    import options (uses defaults if {@code null})
     * @return validated {@link ScenarioSpec}
     */
    public ScenarioSpec importFromText(DatasetFormat format, String rawContent, DatasetImportOptions options) {
        return getAdapter(format).parse(rawContent, options);
    }

    private BuiltInSampleEntry resolveSampleEntry(String sampleId) {
        if (sampleId == null || sampleId.trim().isEmpty()) {
            return null;
        }
        String normalized = sampleId.trim().toLowerCase(Locale.ROOT).replace('-', '_');
        BuiltInSampleEntry direct = builtInSamples.get(normalized);
        if (direct != null) {
            return direct;
        }
        if ("geolife".equals(normalized) || "geolife_sample.plt".equals(normalized)) {
            return builtInSamples.get(GEOLIFE_SAMPLE_ID);
        }
        if ("foursquare".equals(normalized) || "gowalla".equals(normalized) || "foursquare_sample.tsv".equals(normalized)) {
            return builtInSamples.get(FOURSQUARE_SAMPLE_ID);
        }
        return null;
    }

    private static DatasetImportOptions copyWithDefaultName(DatasetImportOptions options, String fallbackName) {
        DatasetImportOptions base = DatasetAdapterSupport.resolveOptions(options);
        String name = (base.getScenarioName() == null || base.getScenarioName().trim().isEmpty())
                ? fallbackName
                : base.getScenarioName();
        return new DatasetImportOptions(
                name,
                base.getMaxTasks(),
                base.getMaxParticipants(),
                base.getTimeSlots(),
                base.getTaskRadius(),
                base.getSeed(),
                base.getAreaWidth(),
                base.getAreaHeight()
        );
    }

    private static String readClasspathResource(String resourcePath) {
        try (InputStream in = DatasetRegistry.class.getResourceAsStream(resourcePath)) {
            if (in == null) {
                throw new IllegalStateException("Missing built-in dataset resource on classpath: " + resourcePath);
            }
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[4096];
            int read;
            while ((read = in.read(buf)) != -1) {
                out.write(buf, 0, read);
            }
            return new String(out.toByteArray(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new IllegalStateException("Failed to read built-in dataset resource: " + resourcePath, e);
        }
    }
}
