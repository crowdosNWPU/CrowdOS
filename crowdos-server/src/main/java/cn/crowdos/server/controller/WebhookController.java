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

import cn.crowdos.server.model.WebhookModels;
import cn.crowdos.server.service.WebhookService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Objects;

/**
 * REST controller for managing v1.4.0 multi-channel Webhooks (Generic JSON, Feishu, DingTalk, WeCom).
 */
@RestController
@RequestMapping("/api/v1/webhooks")
public class WebhookController {

    private final WebhookService webhookService;

    @Autowired
    public WebhookController(WebhookService webhookService) {
        this.webhookService = Objects.requireNonNull(webhookService, "webhookService must not be null");
    }

    @GetMapping
    public List<WebhookModels.WebhookView> listWebhooks() {
        return webhookService.listWebhooks();
    }

    @PostMapping
    public ResponseEntity<WebhookModels.WebhookView> createWebhook(
            @RequestBody WebhookModels.WebhookUpsertRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED).body(webhookService.createWebhook(request));
    }

    @PutMapping("/{webhookId}")
    public WebhookModels.WebhookView updateWebhook(
            @PathVariable("webhookId") String webhookId,
            @RequestBody WebhookModels.WebhookUpsertRequest request) {
        return webhookService.updateWebhook(webhookId, request);
    }

    @DeleteMapping("/{webhookId}")
    public Map<String, Object> deleteWebhook(@PathVariable("webhookId") String webhookId) {
        boolean deleted = webhookService.deleteWebhook(webhookId);
        if (!deleted) {
            throw new NoSuchElementException("Webhook not found: " + webhookId);
        }
        Map<String, Object> resp = new LinkedHashMap<>();
        resp.put("webhookId", webhookId);
        resp.put("deleted", Boolean.TRUE);
        return resp;
    }

    @PostMapping("/{webhookId}/test")
    public WebhookModels.WebhookDeliveryRecord testWebhook(@PathVariable("webhookId") String webhookId) {
        return webhookService.testWebhook(webhookId);
    }

    @GetMapping("/deliveries")
    public List<WebhookModels.WebhookDeliveryRecord> listDeliveries(
            @RequestParam(value = "webhookId", required = false) String webhookId,
            @RequestParam(value = "limit", defaultValue = "30") int limit) {
        return webhookService.listDeliveries(webhookId, limit);
    }
}
