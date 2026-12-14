package org.shiftify.rules.validation.availability;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import java.net.http.HttpClient;
import java.time.Duration;

import java.util.List;
import java.util.UUID;

@Component
public class AvailabilityClient {
    private final RestClient client;

    public AvailabilityClient(RestClient.Builder builder,
                       @Value("${rules.availability.base-url}") String baseUrl) {
        JdkClientHttpRequestFactory requests = new JdkClientHttpRequestFactory(HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(2)).build());
        requests.setReadTimeout(Duration.ofSeconds(3));
        this.client = builder.baseUrl(baseUrl).requestFactory(requests).build();
    }

    public WeeklyAvailability get(UUID employeeId, String accessToken) {
        WeeklyAvailability result = client.get()
                .uri("/v1/availability/employees/{employeeId}", employeeId)
                .headers(headers -> headers.setBearerAuth(accessToken))
                .retrieve().body(WeeklyAvailability.class);
        return result == null ? new WeeklyAvailability(List.of()) : result;
    }

    public record WeeklyAvailability(List<Slot> slots) {
        public WeeklyAvailability { slots = slots == null ? List.of() : List.copyOf(slots); }
    }
    public record Slot(String day, String start, String end, String kind) {}
}
