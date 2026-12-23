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
package cn.crowdos.server.model;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

/**
 * Verified paper citation metadata sourced strictly from runtime {@code @PaperReference}
 * entries in {@code AlgorithmCatalog}, matching {@code BibTexExporter} cite keys.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public class CitedPaperInfo {

    private String algorithmName;
    private String citeKey;
    private String paperTitle;
    private String authors;
    private String venue;
    private int year;

    public CitedPaperInfo() {
    }

    public CitedPaperInfo(
            String algorithmName,
            String citeKey,
            String paperTitle,
            String authors,
            String venue,
            int year) {
        this.algorithmName = algorithmName;
        this.citeKey = citeKey;
        this.paperTitle = paperTitle;
        this.authors = authors;
        this.venue = venue;
        this.year = year;
    }

    public String getAlgorithmName() {
        return algorithmName;
    }

    public void setAlgorithmName(String algorithmName) {
        this.algorithmName = algorithmName;
    }

    public String getCiteKey() {
        return citeKey;
    }

    public void setCiteKey(String citeKey) {
        this.citeKey = citeKey;
    }

    public String getPaperTitle() {
        return paperTitle;
    }

    public void setPaperTitle(String paperTitle) {
        this.paperTitle = paperTitle;
    }

    public String getAuthors() {
        return authors;
    }

    public void setAuthors(String authors) {
        this.authors = authors;
    }

    public String getVenue() {
        return venue;
    }

    public void setVenue(String venue) {
        this.venue = venue;
    }

    public int getYear() {
        return year;
    }

    public void setYear(int year) {
        this.year = year;
    }
}
