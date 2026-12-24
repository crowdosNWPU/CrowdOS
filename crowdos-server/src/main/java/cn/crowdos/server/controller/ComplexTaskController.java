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

import cn.crowdos.server.model.V15Models;
import cn.crowdos.server.service.ComplexTaskResolutionService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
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
 * REST controller exposing CrowdOS v1.5.0 TRAF spatial task decomposition
 * (polygon grid &amp; polyline route), live task-group coverage tracking, and
 * periodic patrol task schedules.
 */
@RestController
@RequestMapping("/api/v1")
public class ComplexTaskController {

    private final ComplexTaskResolutionService resolutionService;

    @Autowired
    public ComplexTaskController(ComplexTaskResolutionService resolutionService) {
        this.resolutionService = Objects.requireNonNull(resolutionService, "resolutionService must not be null");
    }

    @PostMapping({"/tasks/decompose/polygon", "/tasks/decompose-polygon"})
    public ResponseEntity<V15Models.DecomposeTaskResponse> decomposePolygon(
            @RequestBody V15Models.PolygonDecomposeRequest request) {
        V15Models.DecomposeTaskResponse resp = resolutionService.decomposePolygon(request);
        return ResponseEntity.status(HttpStatus.CREATED).body(resp);
    }

    @PostMapping({"/tasks/decompose/polyline", "/tasks/decompose-polyline"})
    public ResponseEntity<V15Models.DecomposeTaskResponse> decomposePolyline(
            @RequestBody V15Models.PolylineDecomposeRequest request) {
        V15Models.DecomposeTaskResponse resp = resolutionService.decomposePolyline(request);
        return ResponseEntity.status(HttpStatus.CREATED).body(resp);
    }

    @GetMapping("/task-groups")
    public List<V15Models.TaskGroupRecord> listTaskGroups(
            @RequestParam(value = "campaignId", required = false) String campaignId) {
        return resolutionService.listTaskGroups(campaignId);
    }

    @GetMapping("/task-groups/{groupId}")
    public V15Models.TaskGroupRecord getTaskGroup(@PathVariable("groupId") String groupId) {
        return resolutionService.getTaskGroup(groupId);
    }

    @DeleteMapping("/task-groups/{groupId}")
    public Map<String, Object> deleteTaskGroup(@PathVariable("groupId") String groupId) {
        boolean deleted = resolutionService.deleteTaskGroup(groupId);
        if (!deleted) {
            throw new NoSuchElementException("Task group not found: " + groupId);
        }
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("groupId", groupId);
        body.put("deleted", Boolean.TRUE);
        return body;
    }

    @GetMapping("/schedules")
    public List<V15Models.TaskScheduleRecord> listSchedules(
            @RequestParam(value = "campaignId", required = false) String campaignId) {
        return resolutionService.listSchedules(campaignId);
    }

    @PostMapping("/schedules")
    public ResponseEntity<V15Models.TaskScheduleRecord> createSchedule(
            @RequestBody V15Models.CreateScheduleRequest request) {
        V15Models.TaskScheduleRecord created = resolutionService.createSchedule(request);
        return ResponseEntity.status(HttpStatus.CREATED).body(created);
    }

    @PatchMapping("/schedules/{scheduleId}")
    public V15Models.TaskScheduleRecord updateSchedule(
            @PathVariable("scheduleId") String scheduleId,
            @RequestBody V15Models.CreateScheduleRequest request) {
        return resolutionService.updateSchedule(scheduleId, request);
    }

    @DeleteMapping("/schedules/{scheduleId}")
    public Map<String, Object> deleteSchedule(@PathVariable("scheduleId") String scheduleId) {
        boolean deleted = resolutionService.deleteSchedule(scheduleId);
        if (!deleted) {
            throw new NoSuchElementException("Task schedule not found: " + scheduleId);
        }
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("scheduleId", scheduleId);
        body.put("deleted", Boolean.TRUE);
        return body;
    }

    @PostMapping("/schedules/{scheduleId}/trigger")
    public ResponseEntity<V15Models.DecomposeTaskResponse> triggerSchedule(
            @PathVariable("scheduleId") String scheduleId) {
        V15Models.DecomposeTaskResponse resp = resolutionService.triggerSchedule(scheduleId);
        return ResponseEntity.status(HttpStatus.CREATED).body(resp);
    }
}
