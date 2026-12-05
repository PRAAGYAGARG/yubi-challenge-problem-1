package com.yubi.bondengine.adapter.in.rest;

import com.yubi.bondengine.domain.model.EngineVersion;
import io.swagger.v3.oas.annotations.Hidden;
import jakarta.servlet.RequestDispatcher;
import jakarta.servlet.http.HttpServletRequest;
import java.io.IOException;
import java.io.Writer;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import org.apache.catalina.Valve;
import org.apache.catalina.connector.Request;
import org.apache.catalina.connector.Response;
import org.apache.catalina.core.StandardHost;
import org.apache.catalina.valves.ErrorReportValve;
import org.springframework.boot.web.embedded.tomcat.TomcatServletWebServerFactory;
import org.springframework.boot.web.server.WebServerFactoryCustomizer;
import org.springframework.boot.web.servlet.error.ErrorController;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Ensures connector-level (Tomcat) and container-level HTTP errors emit RFC 9457 Problem Details
 * with no HTML body or server version text.
 */
@Configuration
public class TomcatProblemErrorConfig {

    @Bean
    public WebServerFactoryCustomizer<TomcatServletWebServerFactory> problemErrorValveCustomizer() {
        return factory -> factory.addContextCustomizers(context -> {
            if (context.getParent() instanceof StandardHost host) {
                host.setErrorReportValveClass(ProblemErrorReportValve.class.getName());
                for (Valve valve : host.getPipeline().getValves()) {
                    if (valve instanceof ErrorReportValve && !(valve instanceof ProblemErrorReportValve)) {
                        host.getPipeline().removeValve(valve);
                    }
                }
                boolean present = false;
                for (Valve valve : host.getPipeline().getValves()) {
                    if (valve instanceof ProblemErrorReportValve) {
                        present = true;
                        break;
                    }
                }
                if (!present) {
                    host.getPipeline().addValve(new ProblemErrorReportValve());
                }
            }
        });
    }

    /**
     * Replaces Tomcat's default HTML {@link ErrorReportValve} with RFC 9457 Problem Details JSON.
     */
    public static final class ProblemErrorReportValve extends ErrorReportValve {

        public ProblemErrorReportValve() {
        }

        @Override
        protected void report(Request request, Response response, Throwable throwable) {
            int status = response.getStatus();
            if (status < 400 || response.isCommitted()) {
                return;
            }
            String existingContentType = response.getContentType();
            if (existingContentType != null
                    && existingContentType.toLowerCase(Locale.ROOT).contains("application/problem+json")) {
                return;
            }
            try {
                response.resetBuffer();
            } catch (IllegalStateException ignored) {
                return;
            }
            HttpStatus httpStatus = HttpStatus.resolve(status);
            String title = status == 400 ? "Validation error"
                    : (httpStatus != null ? httpStatus.getReasonPhrase() : "HTTP Error");
            String code = status == 400 ? "VALIDATION_ERROR"
                    : (status == 404 ? "NOT_FOUND" : "HTTP_" + status);
            String detail = status == 400
                    ? "Malformed or disallowed request URL or input"
                    : title;
            String rawUri = request != null ? request.getRequestURI() : "/";
            String instance = escapeJson(rawUri != null && rawUri.length() > 128 ? rawUri.substring(0, 128) : rawUri);
            String json = "{\"type\":\"https://bond-engine/errors/"
                    + (status == 400 ? "validation-error" : "http-" + status)
                    + "\",\"title\":\"" + escapeJson(title) + "\""
                    + ",\"status\":" + status
                    + ",\"code\":\"" + code + "\""
                    + ",\"detail\":\"" + escapeJson(detail) + "\""
                    + ",\"instance\":\"" + instance + "\"}";
            response.setHeader("X-Engine-Version", EngineVersion.ENGINE_NUMERIC_VERSION);
            response.setContentType("application/problem+json");
            response.setCharacterEncoding("UTF-8");
            try {
                Writer writer = response.getReporter();
                if (writer != null) {
                    writer.write(json);
                    response.finishResponse();
                }
            } catch (IOException ignored) {
                // Best-effort container error report
            }
        }
    }

    @Hidden
    @RestController
    public static class ProblemErrorController implements ErrorController {

        @RequestMapping("${server.error.path:/error}")
        public ResponseEntity<Map<String, Object>> error(HttpServletRequest request) {
            Object statusObj = request.getAttribute(RequestDispatcher.ERROR_STATUS_CODE);
            int status = statusObj instanceof Integer code ? code : 400;
            HttpStatus httpStatus = HttpStatus.resolve(status);
            String rawUri = (String) request.getAttribute(RequestDispatcher.ERROR_REQUEST_URI);
            if (rawUri == null) {
                rawUri = request.getRequestURI();
            }
            String instance = rawUri != null && rawUri.length() > 128 ? rawUri.substring(0, 128) : rawUri;
            Map<String, Object> body = new LinkedHashMap<>();
            body.put("type", "https://bond-engine/errors/" + (status == 400 ? "validation-error" : "http-" + status));
            body.put("title", status == 400 ? "Validation error"
                    : (httpStatus != null ? httpStatus.getReasonPhrase() : "HTTP Error"));
            body.put("status", status);
            body.put("code", status == 400 ? "VALIDATION_ERROR" : "HTTP_" + status);
            body.put("detail", status == 400 ? "Malformed or invalid request" : "Request could not be processed");
            body.put("instance", instance);
            return ResponseEntity.status(status)
                    .contentType(MediaType.APPLICATION_PROBLEM_JSON)
                    .body(body);
        }
    }

    private static String escapeJson(String s) {
        if (s == null) {
            return "";
        }
        StringBuilder sb = new StringBuilder(s.length());
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '"' || c == '\\') {
                sb.append('\\').append(c);
            } else if (c >= 0x20) {
                sb.append(c);
            }
        }
        return sb.toString();
    }
}
