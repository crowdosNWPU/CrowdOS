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

import cn.crowdos.server.model.V183GovernanceModels;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.HttpMediaTypeNotSupportedException;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.context.request.async.AsyncRequestTimeoutException;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.NoSuchElementException;

/**
 * Global REST exception handler translating domain and Spring MVC exceptions into
 * structured JSON error responses {@code {timestamp, status, error, message}}.
 */
@RestControllerAdvice
public class GlobalExceptionHandler {

    private static final Logger LOGGER = LoggerFactory.getLogger(GlobalExceptionHandler.class);

    @ExceptionHandler({
            IllegalArgumentException.class,
            HttpMessageNotReadableException.class,
            MissingServletRequestParameterException.class,
            MethodArgumentTypeMismatchException.class
    })
    public ResponseEntity<Map<String, Object>> handleBadRequest(Exception ex) {
        String message = resolveBadRequestMessage(ex);
        LOGGER.debug("Bad request: {}", message);
        return buildErrorResponse(HttpStatus.BAD_REQUEST, message);
    }

    @ExceptionHandler(NoSuchElementException.class)
    public ResponseEntity<Map<String, Object>> handleNotFound(NoSuchElementException ex) {
        String message = resolveMessage(ex, "Requested resource was not found");
        LOGGER.debug("Resource not found: {}", message);
        return buildErrorResponse(HttpStatus.NOT_FOUND, message);
    }

    @ExceptionHandler(V183GovernanceModels.ApiStatusException.class)
    public ResponseEntity<Map<String, Object>> handleApiStatusException(
            V183GovernanceModels.ApiStatusException ex) {
        HttpStatus status = HttpStatus.resolve(ex.getStatus());
        if (status == null) {
            status = HttpStatus.BAD_REQUEST;
        }
        String message = resolveMessage(ex, status.getReasonPhrase());
        LOGGER.debug("API domain error ({} {}): {}", status.value(), ex.getCode(), message);
        return buildErrorResponse(status, ex.getCode(), message);
    }

    @ExceptionHandler(SecurityException.class)
    public ResponseEntity<Map<String, Object>> handleForbidden(SecurityException ex) {
        String message = resolveMessage(ex, "Access forbidden");
        LOGGER.debug("Forbidden: {}", message);
        return buildErrorResponse(HttpStatus.FORBIDDEN, null, message);
    }

    @ExceptionHandler(IllegalStateException.class)
    public ResponseEntity<Map<String, Object>> handleConflict(IllegalStateException ex) {
        String message = resolveMessage(ex, "Request conflicts with current resource state");
        LOGGER.debug("State conflict: {}", message);
        return buildErrorResponse(HttpStatus.CONFLICT, message);
    }

    @ExceptionHandler(HttpRequestMethodNotSupportedException.class)
    public ResponseEntity<Map<String, Object>> handleMethodNotAllowed(HttpRequestMethodNotSupportedException ex) {
        String message = resolveMessage(ex, "HTTP method not allowed");
        LOGGER.debug("Method not allowed: {}", message);
        return buildErrorResponse(HttpStatus.METHOD_NOT_ALLOWED, message);
    }

    @ExceptionHandler(HttpMediaTypeNotSupportedException.class)
    public ResponseEntity<Map<String, Object>> handleUnsupportedMediaType(HttpMediaTypeNotSupportedException ex) {
        String message = resolveMessage(ex, "Unsupported media type");
        LOGGER.debug("Unsupported media type: {}", message);
        return buildErrorResponse(HttpStatus.UNSUPPORTED_MEDIA_TYPE, message);
    }

    @ExceptionHandler(AsyncRequestTimeoutException.class)
    public ResponseEntity<Void> handleAsyncTimeout(AsyncRequestTimeoutException ex) {
        LOGGER.debug("Async request timed out: {}", ex.getMessage());
        return ResponseEntity.status(HttpStatus.NO_CONTENT).build();
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<Map<String, Object>> handleInternalError(Exception ex) {
        String message = resolveMessage(ex, "Internal server error");
        LOGGER.error("Unhandled server exception", ex);
        return buildErrorResponse(HttpStatus.INTERNAL_SERVER_ERROR, message);
    }

    private ResponseEntity<Map<String, Object>> buildErrorResponse(HttpStatus status, String message) {
        return buildErrorResponse(status, null, message);
    }

    private ResponseEntity<Map<String, Object>> buildErrorResponse(
            HttpStatus status, String code, String message) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("timestamp", Long.valueOf(System.currentTimeMillis()));
        body.put("status", Integer.valueOf(status.value()));
        body.put("error", status.getReasonPhrase());
        if (code != null && !code.trim().isEmpty()) {
            body.put("code", code.trim());
        }
        body.put("message", message);
        return ResponseEntity.status(status).body(body);
    }

    private String resolveBadRequestMessage(Exception ex) {
        if (ex instanceof MethodArgumentTypeMismatchException) {
            MethodArgumentTypeMismatchException mismatch = (MethodArgumentTypeMismatchException) ex;
            String name = mismatch.getName();
            Object value = mismatch.getValue();
            return "Invalid value '" + value + "' for parameter '" + name + "'";
        }
        if (ex instanceof HttpMessageNotReadableException) {
            Throwable cause = ((HttpMessageNotReadableException) ex).getMostSpecificCause();
            if (cause != null && cause.getMessage() != null && !cause.getMessage().trim().isEmpty()) {
                return cause.getMessage();
            }
            return resolveMessage(ex, "Malformed or unreadable JSON request body");
        }
        return resolveMessage(ex, "Invalid request parameters");
    }

    private String resolveMessage(Throwable ex, String fallback) {
        if (ex != null && ex.getMessage() != null && !ex.getMessage().trim().isEmpty()) {
            return ex.getMessage();
        }
        return fallback;
    }
}
