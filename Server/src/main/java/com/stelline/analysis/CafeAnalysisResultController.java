package com.stelline.analysis;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

@RestController
@RequestMapping("/api/v1/cafe-analysis/results")
@ConditionalOnProperty(name = "stelline.analysis.receiver-enabled", havingValue = "true")
public class CafeAnalysisResultController {

    private final JdbcTemplate jdbc;
    private final JsonMapper mapper;
    private final byte[] authorization;

    public CafeAnalysisResultController(
            JdbcTemplate jdbc,
            JsonMapper mapper,
            @Value("${stelline.analysis.token}") String token
    ) {
        if (token.isBlank()) {
            throw new IllegalArgumentException("Cafe analysis receiver token is required");
        }
        this.jdbc = jdbc;
        this.mapper = mapper;
        this.authorization = ("Bearer " + token).getBytes(StandardCharsets.UTF_8);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void receive(@RequestHeader(value = HttpHeaders.AUTHORIZATION, defaultValue = "") String header,
                        @RequestBody JsonNode result) {
        authorize(header);
        String hash = result.path("payloadHash").asText();
        if (!hash.matches("[0-9a-fA-F]{64}") || !result.at("/analysis/events").isArray()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid cafe analysis result");
        }
        jdbc.update("""
                INSERT INTO cafe_analysis_result (payload_hash, result_json)
                VALUES (?, ?) ON CONFLICT (payload_hash) DO NOTHING
                """, hash, mapper.writeValueAsString(result));
    }

    @GetMapping("/{hash}")
    public JsonNode find(@RequestHeader(value = HttpHeaders.AUTHORIZATION, defaultValue = "") String header,
                         @PathVariable String hash) {
        authorize(header);
        return jdbc.query("SELECT result_json FROM cafe_analysis_result WHERE payload_hash = ?",
                        (row, index) -> mapper.readTree(row.getString(1)), hash)
                .stream().findFirst().orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
    }

    private void authorize(String header) {
        if (!MessageDigest.isEqual(authorization, header.getBytes(StandardCharsets.UTF_8))) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED);
        }
    }
}
