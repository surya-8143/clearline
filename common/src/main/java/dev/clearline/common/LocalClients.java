package dev.clearline.common;

import java.net.http.HttpClient;
import java.time.Duration;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

@Configuration
class LocalClients {
    @Bean
    RestClient internalClient(@Value("${SERVICE_TOKEN}") String token) {
        var client=HttpClient.newBuilder().connectTimeout(Duration.ofMillis(500)).build();
        var factory=new JdkClientHttpRequestFactory(client);
        factory.setReadTimeout(Duration.ofSeconds(2));
        return RestClient.builder().requestFactory(factory).defaultHeader("X-Service-Token",token).build();
    }
}
