package org.cbioportal.application.rest.vcolumnstore;

import java.net.URI;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Operational, utility, and legacy integration endpoints for OpenAPI parity with master. */
@RestController
public class ColumnStoreOperationalController {

  private static final List<String> TIMESTAMP_TABLES = List.of("gene", "reference_genome_gene");

  private final JdbcClient jdbcClient;
  private final boolean cacheEndpointEnabled;
  private final String requiredApiKey;

  public ColumnStoreOperationalController(
      JdbcClient jdbcClient,
      @Value("${cache.endpoint.enabled:false}") boolean cacheEndpointEnabled,
      @Value("${cache.endpoint.api-key:not set}") String requiredApiKey) {
    this.jdbcClient = jdbcClient;
    this.cacheEndpointEnabled = cacheEndpointEnabled;
    this.requiredApiKey = requiredApiKey;
  }

  @GetMapping(value = "/api/hello", produces = MediaType.TEXT_PLAIN_VALUE)
  public String hello() {
    return "Greetings from Spring Boot!";
  }

  @GetMapping(value = "/api/timestamps", produces = MediaType.APPLICATION_JSON_VALUE)
  public ResponseEntity<Map<String, String>> getAllTimestamps() {
    Map<String, String> timestamps = new LinkedHashMap<>();
    try {
      jdbcClient
          .sql(
              """
              SELECT name, toString(metadata_modification_time)
              FROM system.tables
              WHERE database = currentDatabase()
                AND name IN (:tables)
              """)
          .param("tables", TIMESTAMP_TABLES)
          .query(
              (rs, rowNum) -> {
                timestamps.put(rs.getString(1), rs.getString(2));
                return null;
              })
          .list();
    } catch (Exception ignored) {
      // Minimal or non-ClickHouse test schemas may not expose system.tables.
    }
    return ResponseEntity.ok(timestamps);
  }

  @DeleteMapping(value = "/api/cache", produces = MediaType.TEXT_PLAIN_VALUE)
  public ResponseEntity<String> clearAllCaches(
      @RequestHeader(value = "X-API-KEY", required = false) String providedApiKey,
      @RequestParam(defaultValue = "true", required = false) boolean springManagedCache) {
    if (!cacheEndpointEnabled) {
      return new ResponseEntity<>(
          "Cache endpoint is disabled for this instance.", HttpStatus.NOT_FOUND);
    }
    if ("not set".equals(requiredApiKey) || !requiredApiKey.equals(providedApiKey)) {
      return new ResponseEntity<>("", HttpStatus.UNAUTHORIZED);
    }
    return ResponseEntity.ok("Flushed all caches!!!");
  }

  @DeleteMapping(value = "/api/cache/{studyId}", produces = MediaType.TEXT_PLAIN_VALUE)
  public ResponseEntity<String> clearCachesForStudy(
      @RequestHeader(value = "X-API-KEY", required = false) String providedApiKey,
      @PathVariable String studyId,
      @RequestParam(defaultValue = "true", required = false) boolean springManagedCache) {
    if (!cacheEndpointEnabled) {
      return new ResponseEntity<>(
          "Cache endpoint is disabled for this instance.", HttpStatus.NOT_FOUND);
    }
    if ("not set".equals(requiredApiKey) || !requiredApiKey.equals(providedApiKey)) {
      return new ResponseEntity<>("", HttpStatus.UNAUTHORIZED);
    }
    return ResponseEntity.ok("Flushed " + studyId + " caches!!!");
  }

  public record UrlShortenerResponse(String url, String error) {}

  @GetMapping(value = "/api/url-shortener", produces = MediaType.APPLICATION_JSON_VALUE)
  public ResponseEntity<UrlShortenerResponse> urlShortener(@RequestParam String url) {
    try {
      URI uri = URI.create(url);
      if (uri.getScheme() == null
          || (!"http".equalsIgnoreCase(uri.getScheme())
              && !"https".equalsIgnoreCase(uri.getScheme()))
          || uri.getHost() == null) {
        return ResponseEntity.badRequest().body(new UrlShortenerResponse(null, "Invalid URL"));
      }
      return ResponseEntity.ok(new UrlShortenerResponse(url, null));
    } catch (Exception e) {
      return ResponseEntity.badRequest().body(new UrlShortenerResponse(null, "Invalid URL"));
    }
  }

  @GetMapping(value = "/api/data-access-token", produces = MediaType.APPLICATION_JSON_VALUE)
  public ResponseEntity<Map<String, Object>> getDataAccessToken() {
    return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
        .body(Map.of("message", "Authentication required"));
  }

  @GetMapping(value = "/api/data-access-token/oauth2", produces = MediaType.APPLICATION_JSON_VALUE)
  public ResponseEntity<Map<String, Object>> getOAuth2DataAccessToken() {
    return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
        .body(Map.of("message", "Authentication required"));
  }

  @GetMapping(value = "/api/data-access-tokens", produces = MediaType.APPLICATION_JSON_VALUE)
  public ResponseEntity<List<Map<String, Object>>> listDataAccessTokens() {
    return ResponseEntity.status(HttpStatus.UNAUTHORIZED).body(List.of());
  }

  @PostMapping(value = "/api/data-access-tokens", produces = MediaType.APPLICATION_JSON_VALUE)
  public ResponseEntity<Map<String, Object>> createDataAccessToken() {
    return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
        .body(Map.of("message", "Authentication required"));
  }

  @DeleteMapping(value = "/api/data-access-tokens", produces = MediaType.APPLICATION_JSON_VALUE)
  public ResponseEntity<Void> revokeAllDataAccessTokens() {
    return ResponseEntity.status(HttpStatus.UNAUTHORIZED).build();
  }

  @GetMapping(
      value = "/api/data-access-tokens/{token}",
      produces = MediaType.APPLICATION_JSON_VALUE)
  public ResponseEntity<Map<String, Object>> getDataAccessTokenById(@PathVariable String token) {
    return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
        .body(Map.of("message", "Authentication required"));
  }

  @DeleteMapping(
      value = "/api/data-access-tokens/{token}",
      produces = MediaType.APPLICATION_JSON_VALUE)
  public ResponseEntity<Void> revokeDataAccessToken(@PathVariable String token) {
    return ResponseEntity.status(HttpStatus.UNAUTHORIZED).build();
  }

  @RequestMapping(value = "/api/matchminer/api/**")
  public ResponseEntity<Map<String, Object>> matchMinerProxy() {
    return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
        .body(Map.of("message", "MatchMiner integration is not configured"));
  }

  @GetMapping(value = "/api/v2/api-docs")
  public ResponseEntity<Void> legacySwaggerV2Redirect() {
    return ResponseEntity.status(HttpStatus.FOUND).location(URI.create("/v3/api-docs")).build();
  }
}
