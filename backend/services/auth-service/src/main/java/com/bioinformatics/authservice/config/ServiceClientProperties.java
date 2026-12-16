package com.bioinformatics.authservice.config;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.Pattern;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

import java.util.List;
import java.util.Map;

@ConfigurationProperties("app.service-auth")
@Validated
public record ServiceClientProperties(Map<@NotBlank String, @Valid Client> clients) {
    public ServiceClientProperties {
        clients = clients == null ? Map.of() : Map.copyOf(clients);
    }

    public record Client(@NotBlank @Pattern(regexp = "\\$2[aby]\\$\\d{2}\\$[./A-Za-z0-9]{53}") String secretHash,
                         @NotBlank String audience,
                         @NotEmpty List<@NotBlank @Pattern(regexp = "\\S+") String> scopes) {
    }
}
