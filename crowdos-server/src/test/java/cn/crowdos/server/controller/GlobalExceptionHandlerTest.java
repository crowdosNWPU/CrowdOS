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
package cn.crowdos.server.controller;

import cn.crowdos.server.controller.StubServerServices.StubAgentChatService;
import cn.crowdos.server.controller.StubServerServices.StubHybridCrowdService;
import cn.crowdos.server.controller.StubServerServices.StubLiveCrowdService;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.HttpMediaTypeNotSupportedException;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.context.request.async.AsyncRequestTimeoutException;

import java.util.Map;
import java.util.NoSuchElementException;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Direct unit tests for {@link GlobalExceptionHandler} and controller null-request guards.
 */
class GlobalExceptionHandlerTest {

    private final GlobalExceptionHandler handler = new GlobalExceptionHandler();

    @Test
    void handlesAllMappedExceptionsWithFallbackMessages() {
        ResponseEntity<Map<String, Object>> badArg = handler.handleBadRequest(new IllegalArgumentException());
        assertEquals(HttpStatus.BAD_REQUEST, badArg.getStatusCode());
        assertPayload(badArg.getBody(), 400, "Bad Request");

        ResponseEntity<Map<String, Object>> missingParam = handler.handleBadRequest(
                new MissingServletRequestParameterException("sensorType", "String")
        );
        assertEquals(HttpStatus.BAD_REQUEST, missingParam.getStatusCode());
        assertTrue(String.valueOf(missingParam.getBody().get("message")).contains("sensorType"));

        ResponseEntity<Map<String, Object>> unreadable = handler.handleBadRequest(
                new HttpMessageNotReadableException("bad body", new RuntimeException("Unexpected character"), null)
        );
        assertEquals(HttpStatus.BAD_REQUEST, unreadable.getStatusCode());
        assertTrue(String.valueOf(unreadable.getBody().get("message")).contains("Unexpected character"));

        ResponseEntity<Map<String, Object>> notFound = handler.handleNotFound(new NoSuchElementException());
        assertEquals(HttpStatus.NOT_FOUND, notFound.getStatusCode());
        assertPayload(notFound.getBody(), 404, "Not Found");

        ResponseEntity<Map<String, Object>> conflict = handler.handleConflict(new IllegalStateException());
        assertEquals(HttpStatus.CONFLICT, conflict.getStatusCode());
        assertPayload(conflict.getBody(), 409, "Conflict");

        ResponseEntity<Map<String, Object>> methodNotAllowed = handler.handleMethodNotAllowed(
                new HttpRequestMethodNotSupportedException("PATCH")
        );
        assertEquals(HttpStatus.METHOD_NOT_ALLOWED, methodNotAllowed.getStatusCode());
        assertPayload(methodNotAllowed.getBody(), 405, "Method Not Allowed");

        ResponseEntity<Map<String, Object>> mediaType = handler.handleUnsupportedMediaType(
                new HttpMediaTypeNotSupportedException(MediaType.TEXT_PLAIN, java.util.Collections.singletonList(MediaType.APPLICATION_JSON))
        );
        assertEquals(HttpStatus.UNSUPPORTED_MEDIA_TYPE, mediaType.getStatusCode());
        assertPayload(mediaType.getBody(), 415, "Unsupported Media Type");

        ResponseEntity<Void> asyncTimeout = handler.handleAsyncTimeout(new AsyncRequestTimeoutException());
        assertEquals(HttpStatus.NO_CONTENT, asyncTimeout.getStatusCode());

        ResponseEntity<Map<String, Object>> internal = handler.handleInternalError(new Exception());
        assertEquals(HttpStatus.INTERNAL_SERVER_ERROR, internal.getStatusCode());
        assertPayload(internal.getBody(), 500, "Internal Server Error");
    }

    @Test
    void controllersRejectNullRequiredRequestBodies() {
        StubLiveCrowdService live = new StubLiveCrowdService();
        StubHybridCrowdService hybrid = new StubHybridCrowdService();
        StubAgentChatService agent = new StubAgentChatService();

        TaskController taskController = new TaskController(live);
        assertThrows(IllegalArgumentException.class, () -> taskController.createTask(null));
        assertThrows(IllegalArgumentException.class, () -> taskController.submitData("t-1", null));

        ParticipantController participantController = new ParticipantController(live);
        assertThrows(IllegalArgumentException.class, () -> participantController.registerParticipant(null));
        assertThrows(IllegalArgumentException.class, () -> participantController.updateParticipant("w-1", null));
        assertThrows(IllegalArgumentException.class, () -> participantController.ingestSensor(null));
        assertThrows(IllegalArgumentException.class,
                () -> participantController.getSensorSummary("dev-1", "  ", null, null));

        ActiveAlgorithmController activeAlgoController = new ActiveAlgorithmController(live);
        assertThrows(IllegalArgumentException.class, () -> activeAlgoController.setActiveAlgorithm(null));

        HybridAndBenchmarkController hybridController = new HybridAndBenchmarkController(hybrid, live, agent);
        assertThrows(IllegalArgumentException.class, () -> hybridController.chat(null));
    }

    private void assertPayload(Map<String, Object> body, int status, String error) {
        assertNotNull(body);
        assertTrue(((Long) body.get("timestamp")).longValue() > 0L);
        assertEquals(Integer.valueOf(status), body.get("status"));
        assertEquals(error, body.get("error"));
        assertNotNull(body.get("message"));
        assertFalse(String.valueOf(body.get("message")).trim().isEmpty());
    }
}
