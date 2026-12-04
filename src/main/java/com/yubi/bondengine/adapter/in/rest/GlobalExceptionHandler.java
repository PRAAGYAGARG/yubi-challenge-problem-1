package com.yubi.bondengine.adapter.in.rest;

import com.yubi.bondengine.domain.error.DomainException;
import com.yubi.bondengine.domain.error.ErrorCode;
import com.yubi.bondengine.domain.model.EngineVersion;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ReadListener;
import jakarta.servlet.ServletException;
import jakarta.servlet.ServletInputStream;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletRequestWrapper;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.stereotype.Component;
import org.springframework.web.HttpMediaTypeNotSupportedException;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.filter.OncePerRequestFilter;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.servlet.resource.NoResourceFoundException;

/**
 * RFC 9457 Problem Details exception mapper and request-size / version-header filter (Section 9.5, 9.6).
 */
@RestControllerAdvice
public class GlobalExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(GlobalExceptionHandler.class);
    private static final MediaType PROBLEM_JSON = MediaType.APPLICATION_PROBLEM_JSON;
    public static final int MAX_BODY_BYTES = 5 * 1024 * 1024;

    @ExceptionHandler(DomainException.class)
    public ResponseEntity<Map<String, Object>> handleDomain(DomainException ex, HttpServletRequest request) {
        ErrorCode code = ex.code();
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(PROBLEM_JSON);
        if (code == ErrorCode.TOO_MANY_REQUESTS) {
            headers.set("Retry-After", "1");
        }
        return ResponseEntity.status(code.httpStatus())
                .headers(headers)
                .body(problemBody(ex, request.getRequestURI()));
    }

    @ExceptionHandler({
            HttpMessageNotReadableException.class,
            MethodArgumentNotValidException.class,
            MissingServletRequestParameterException.class,
            MethodArgumentTypeMismatchException.class
    })
    public ResponseEntity<Map<String, Object>> handleBadRequest(Exception ex, HttpServletRequest request) {
        Map<String, Object> body = problemMap(
                ErrorCode.VALIDATION_ERROR,
                "Malformed or invalid request input",
                request.getRequestURI(),
                null);
        return ResponseEntity.status(HttpStatus.BAD_REQUEST)
                .contentType(PROBLEM_JSON)
                .body(body);
    }

    @ExceptionHandler(HttpMediaTypeNotSupportedException.class)
    public ResponseEntity<Map<String, Object>> handleUnsupportedMedia(
            HttpMediaTypeNotSupportedException ex, HttpServletRequest request) {
        Map<String, Object> body = problemMap(
                ErrorCode.VALIDATION_ERROR,
                "Unsupported media type; application/json required",
                request.getRequestURI(),
                null);
        body.put("status", HttpStatus.UNSUPPORTED_MEDIA_TYPE.value());
        return ResponseEntity.status(HttpStatus.UNSUPPORTED_MEDIA_TYPE)
                .contentType(PROBLEM_JSON)
                .body(body);
    }

    @ExceptionHandler(HttpRequestMethodNotSupportedException.class)
    public ResponseEntity<Map<String, Object>> handleMethodNotSupported(
            HttpRequestMethodNotSupportedException ex, HttpServletRequest request) {
        Map<String, Object> body = problemMap(
                ErrorCode.VALIDATION_ERROR,
                "HTTP method not supported",
                request.getRequestURI(),
                null);
        body.put("status", HttpStatus.METHOD_NOT_ALLOWED.value());
        return ResponseEntity.status(HttpStatus.METHOD_NOT_ALLOWED)
                .contentType(PROBLEM_JSON)
                .body(body);
    }

    @ExceptionHandler(NoResourceFoundException.class)
    public ResponseEntity<Map<String, Object>> handleNotFound(
            NoResourceFoundException ex, HttpServletRequest request) {
        Map<String, Object> body = problemMap(
                ErrorCode.VALIDATION_ERROR,
                "Resource not found",
                request.getRequestURI(),
                null);
        body.put("status", HttpStatus.NOT_FOUND.value());
        return ResponseEntity.status(HttpStatus.NOT_FOUND)
                .contentType(PROBLEM_JSON)
                .body(body);
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<Map<String, Object>> handleUnexpected(Exception ex, HttpServletRequest request) {
        String correlationId = UUID.randomUUID().toString();
        log.error("Unhandled internal error correlationId={} path={}", correlationId, request.getRequestURI(), ex);
        Map<String, Object> body = problemMap(
                ErrorCode.INTERNAL_ERROR,
                "Internal server error (correlationId=" + correlationId + ")",
                request.getRequestURI(),
                null);
        body.put("correlationId", correlationId);
        return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                .contentType(PROBLEM_JSON)
                .body(body);
    }

    public static Map<String, Object> problemBody(DomainException ex, String instancePath) {
        return problemMap(ex.code(), ex.getMessage(), instancePath, ex.field());
    }

    private static Map<String, Object> problemMap(
            ErrorCode code, String detail, String instancePath, String field) {
        Map<String, Object> map = new LinkedHashMap<>();
        String slug = code.name().toLowerCase(Locale.ROOT).replace('_', '-');
        map.put("type", "https://bond-engine/errors/" + slug);
        map.put("title", code.defaultTitle());
        map.put("status", code.httpStatus());
        map.put("code", code.name());
        map.put("detail", detail);
        map.put("instance", instancePath);
        if (field != null && !field.isBlank()) {
            map.put("errors", List.of(Map.of("field", field, "message", detail)));
        }
        return map;
    }

    /**
     * Adds {@code X-Engine-Version} to every HTTP response and enforces the 5 MB body limit (Section 9, 9.6).
     */
    @Component
    public static class RequestGuardFilter extends OncePerRequestFilter {

        @Override
        protected void doFilterInternal(
                HttpServletRequest request, HttpServletResponse response, FilterChain filterChain)
                throws ServletException, IOException {
            response.setHeader("X-Engine-Version", EngineVersion.ENGINE_NUMERIC_VERSION);
            long contentLength = request.getContentLengthLong();
            if (contentLength > MAX_BODY_BYTES) {
                writePayloadTooLarge(request, response);
                return;
            }
            try {
                filterChain.doFilter(new BoundedBodyRequestWrapper(request, MAX_BODY_BYTES), response);
            } catch (PayloadTooLargeException ex) {
                if (!response.isCommitted()) {
                    response.resetBuffer();
                    writePayloadTooLarge(request, response);
                }
            }
        }

        private static void writePayloadTooLarge(HttpServletRequest request, HttpServletResponse response)
                throws IOException {
            response.setHeader("X-Engine-Version", EngineVersion.ENGINE_NUMERIC_VERSION);
            response.setStatus(HttpStatus.PAYLOAD_TOO_LARGE.value());
            response.setContentType(MediaType.APPLICATION_PROBLEM_JSON_VALUE);
            String instance = escapeJson(request.getRequestURI());
            String json = "{\"type\":\"https://bond-engine/errors/payload-too-large\","
                    + "\"title\":\"Payload too large\",\"status\":413,\"code\":\"VALIDATION_ERROR\","
                    + "\"detail\":\"Request body exceeds 5 MB limit\",\"instance\":\""
                    + instance + "\"}";
            response.getOutputStream().write(json.getBytes(StandardCharsets.UTF_8));
        }

        private static String escapeJson(String raw) {
            if (raw == null) {
                return "";
            }
            StringBuilder sb = new StringBuilder(raw.length());
            for (int i = 0; i < raw.length(); i++) {
                char c = raw.charAt(i);
                if (c == '"' || c == '\\') {
                    sb.append('\\').append(c);
                } else if (c >= 0x20) {
                    sb.append(c);
                }
            }
            return sb.toString();
        }
    }

    private static final class PayloadTooLargeException extends RuntimeException {
        private static final long serialVersionUID = 1L;

        private PayloadTooLargeException() {
            super("Request body exceeds 5 MB limit");
        }
    }

    private static final class BoundedBodyRequestWrapper extends HttpServletRequestWrapper {
        private final int maxBytes;

        private BoundedBodyRequestWrapper(HttpServletRequest request, int maxBytes) {
            super(request);
            this.maxBytes = maxBytes;
        }

        @Override
        public ServletInputStream getInputStream() throws IOException {
            ServletInputStream delegate = super.getInputStream();
            return new ServletInputStream() {
                private long readCount = 0L;

                @Override
                public int read() throws IOException {
                    int b = delegate.read();
                    if (b != -1 && ++readCount > maxBytes) {
                        throw new PayloadTooLargeException();
                    }
                    return b;
                }

                @Override
                public int read(byte[] b, int off, int len) throws IOException {
                    int n = delegate.read(b, off, len);
                    if (n > 0) {
                        readCount += n;
                        if (readCount > maxBytes) {
                            throw new PayloadTooLargeException();
                        }
                    }
                    return n;
                }

                @Override
                public boolean isFinished() {
                    return delegate.isFinished();
                }

                @Override
                public boolean isReady() {
                    return delegate.isReady();
                }

                @Override
                public void setReadListener(ReadListener readListener) {
                    delegate.setReadListener(readListener);
                }
            };
        }
    }
}
