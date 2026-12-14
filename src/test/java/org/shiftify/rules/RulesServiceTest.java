package org.shiftify.rules;

import org.shiftify.rules.validation.application.AvailabilityReader;
import org.shiftify.rules.validation.application.AvailabilityUnavailable;
import org.shiftify.rules.validation.domain.WeeklySlot;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.security.oauth2.jwt.BadJwtException;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.postgresql.PostgreSQLContainer;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.net.ServerSocket;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Runs rules against PostgreSQL in a container as the non-superuser owner, so row-level security applies as on
 * services-db. A bearer token is "role.orgId" (see {@link TestBeans}); availability is a fake.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Import(RulesServiceTest.TestBeans.class)
public abstract class RulesServiceTest {
    protected static final PostgreSQLContainer DATABASE = new PostgreSQLContainer("postgres:18-alpine")
            .withDatabaseName("rules")
            .withInitScript("test-database.sql");
    protected static final int GRPC_PORT = freePort();

    static {
        DATABASE.start();
    }

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry properties) {
        properties.add("spring.datasource.url", DATABASE::getJdbcUrl);
        properties.add("spring.datasource.username", () -> "rules");
        properties.add("spring.datasource.password", () -> "rules");
        properties.add("spring.grpc.server.port", () -> GRPC_PORT);
    }

    @LocalServerPort
    protected int port;
    @Autowired
    protected JsonMapper json;
    @Autowired
    protected FakeAvailability availability;

    protected final HttpClient http = HttpClient.newHttpClient();
    protected final UUID org = UUID.randomUUID();

    protected static String token(String role, UUID org) {
        return role + "." + org;
    }

    protected HttpResponse<String> send(String method, String path, String token, Object body) throws Exception {
        var request = HttpRequest.newBuilder(URI.create("http://localhost:" + port + path))
                .header("Content-Type", "application/json")
                .method(method, body == null ? HttpRequest.BodyPublishers.noBody()
                        : HttpRequest.BodyPublishers.ofString(json.writeValueAsString(body)));
        if (token != null) {
            request.header("Authorization", "Bearer " + token);
        }
        return http.send(request.build(), HttpResponse.BodyHandlers.ofString());
    }

    protected JsonNode body(HttpResponse<String> response) {
        return json.readTree(response.body());
    }

    private static int freePort() {
        try (var socket = new ServerSocket(0)) {
            return socket.getLocalPort();
        } catch (IOException failed) {
            throw new IllegalStateException(failed);
        }
    }

    /** Availability as a map the test fills; {@code down} makes it fail like an unreachable service. */
    public static class FakeAvailability implements AvailabilityReader {
        public final Map<UUID, List<WeeklySlot>> weeks = new HashMap<>();
        public final AtomicBoolean down = new AtomicBoolean();
        public volatile String lastToken;

        @Override
        public Map<UUID, List<WeeklySlot>> weeks(Collection<UUID> employeeIds, String accessToken) {
            lastToken = accessToken;
            if (down.get()) {
                throw new AvailabilityUnavailable("Employee availability could not be read.", null);
            }
            var result = new HashMap<UUID, List<WeeklySlot>>();
            employeeIds.forEach(id -> result.put(id, weeks.getOrDefault(id, List.of())));
            return result;
        }
    }

    @TestConfiguration(proxyBeanMethods = false)
    static class TestBeans {
        @Bean
        JwtDecoder testJwtDecoder() {
            return token -> {
                var parts = token.split("\\.", -1);
                if (parts.length < 2) {
                    throw new BadJwtException("not a test token");
                }
                var claims = Jwt.withTokenValue(token).header("alg", "RS256").subject("rules-test")
                        .claim("realm_access", Map.of("roles", List.of(parts[0])));
                if (!parts[1].isEmpty()) {
                    claims.claim("org_id", parts[1]);
                }
                return claims.build();
            };
        }

        @Bean
        @Primary
        FakeAvailability fakeAvailability() {
            return new FakeAvailability();
        }
    }
}
