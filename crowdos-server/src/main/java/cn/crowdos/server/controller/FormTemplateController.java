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
package cn.crowdos.server.controller;

import cn.crowdos.server.model.FormTemplate;
import cn.crowdos.server.service.FormTemplateService;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Objects;

/**
 * REST controller managing reusable field-collection form templates ({@code /api/v1/form-templates}).
 */
@RestController
@RequestMapping("/api/v1/form-templates")
public class FormTemplateController {

    private final FormTemplateService formTemplateService;

    public FormTemplateController(FormTemplateService formTemplateService) {
        this.formTemplateService = Objects.requireNonNull(formTemplateService, "formTemplateService must not be null");
    }

    @GetMapping
    public List<FormTemplate> listTemplates() {
        return formTemplateService.listTemplates();
    }

    @GetMapping("/{templateId}")
    public FormTemplate getTemplate(@PathVariable("templateId") String templateId) {
        return formTemplateService.getTemplate(templateId);
    }

    @PostMapping
    public ResponseEntity<FormTemplate> createTemplate(@RequestBody FormTemplate request) {
        FormTemplate created = formTemplateService.createTemplate(request);
        return ResponseEntity.status(HttpStatus.CREATED).body(created);
    }

    @PutMapping("/{templateId}")
    public FormTemplate updateTemplate(
            @PathVariable("templateId") String templateId,
            @RequestBody FormTemplate request) {
        return formTemplateService.updateTemplate(templateId, request);
    }

    @PostMapping("/{templateId}/clone")
    public ResponseEntity<FormTemplate> cloneTemplate(
            @PathVariable("templateId") String templateId,
            @RequestBody(required = false) Map<String, Object> body) {
        String customName = body != null && body.get("name") != null ? String.valueOf(body.get("name")) : null;
        FormTemplate cloned = formTemplateService.cloneTemplate(templateId, customName);
        return ResponseEntity.status(HttpStatus.CREATED).body(cloned);
    }

    @DeleteMapping("/{templateId}")
    public Map<String, Object> deleteTemplate(@PathVariable("templateId") String templateId) {
        boolean deleted = formTemplateService.deleteTemplate(templateId);
        if (!deleted) {
            throw new NoSuchElementException("Form template not found: " + templateId);
        }
        Map<String, Object> resp = new LinkedHashMap<>();
        resp.put("templateId", templateId);
        resp.put("deleted", Boolean.TRUE);
        return resp;
    }
}
