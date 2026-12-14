package org.shiftify.rules.validation.availability;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

import java.net.http.HttpClient;
import java.time.Duration;

@Configuration
@EnableConfigurationProperties(AvailabilityClientConfiguration.AvailabilityProperties.class)
class AvailabilityClientConfiguration {

    @Bean
    AvailabilityClient availabilityClient(RestClient.Builder builder, AvailabilityProperties properties) {
        var requests = new JdkClientHttpRequestFactory(
                HttpClient.newBuilder().connectTimeout(properties.connectTimeout()).build());
        requests.setReadTimeout(properties.readTimeout());
        return new AvailabilityClient(builder.baseUrl(properties.baseUrl()).requestFactory(requests).build());
    }

    @ConfigurationProperties("rules.availability")
    record AvailabilityProperties(String baseUrl, Duration connectTimeout, Duration readTimeout) {
    }
}
