package com.bioinformatics.exportservice.batch;

import com.bioinformatics.common.config.CommonProperties;
import com.bioinformatics.common.config.security.ServiceTokenAutoConfiguration;
import com.bioinformatics.exportservice.client.GeneService;
import com.bioinformatics.exportservice.client.GeneServiceClient;
import com.bioinformatics.exportservice.config.ApplicationProperties;
import com.bioinformatics.exportservice.service.ExportPipelineLifeCycleService;
import com.bioinformatics.gene.model.v1.GeneSearchRequest;
import com.nimbusds.jwt.SignedJWT;
import feign.Client;
import feign.Request;
import feign.Response;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.batch.core.scope.context.ChunkContext;
import org.springframework.batch.core.step.StepContribution;
import org.springframework.batch.infrastructure.repeat.RepeatStatus;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.cloud.openfeign.EnableFeignClients;
import org.springframework.cloud.openfeign.FeignAutoConfiguration;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;

import static com.bioinformatics.shared.models.security.Constants.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;
import static org.springframework.http.HttpHeaders.AUTHORIZATION;
import static org.springframework.http.HttpHeaders.CONTENT_TYPE;

class ValidateAndEstimateTaskletTest {

    @TestConfiguration(proxyBeanMethods = false)
    @EnableFeignClients(clients = GeneServiceClient.class)
    @EnableConfigurationProperties(ApplicationProperties.class)
    static class TestConfig {
    }

    @Test
    void estimatesRowsUsingAnInternalServiceTokenForThePersistedInitiator() throws Exception {
        var transport = mock(Client.class);
        when(transport.execute(any(), any())).thenAnswer(invocation -> Response.builder()
                .request(invocation.getArgument(0))
                .status(200)
                .headers(Map.of(CONTENT_TYPE, List.of("application/json")))
                .body("42", StandardCharsets.UTF_8)
                .build());

        new ApplicationContextRunner()
                .withConfiguration(AutoConfigurations.of(FeignAutoConfiguration.class, ServiceTokenAutoConfiguration.class))
                .withUserConfiguration(TestConfig.class)
                .withBean(Client.class, () -> transport)
                .withPropertyValues("spring.application.name=export-service",
                        "app.export.temp-dir=target",
                        "common.jwt.secret=test-signing-secret-for-jwt-32bytes",
                        "common.jwt.issuer=bioinformatics-auth",
                        "common.service-token.enabled=true",
                        "common.service-token.default-scope=catalog:export-count")
                .run(context -> {
                    var parameters = mock(ExportJobParameters.class);
                    when(parameters.getJobId()).thenReturn(7L);
                    when(parameters.getInitiatorUserId()).thenReturn("job-initiator");
                    when(parameters.getDataProvider()).thenReturn(API_DATA_PROVIDER);
                    var lifecycle = mock(ExportPipelineLifeCycleService.class);
                    when(lifecycle.getExportPipelineSearchRequest(7L))
                            .thenReturn(GeneSearchRequest.builder().accession("P12345").build());
                    var commonProperties = context.getBean(CommonProperties.class);
                    var tasklet = new ValidateAndEstimateTasklet(parameters, lifecycle,
                            new GeneService(context.getBean(GeneServiceClient.class)),
                            context.getBean(ApplicationProperties.class), commonProperties);

                    assertThat(tasklet.execute(mock(StepContribution.class), mock(ChunkContext.class)))
                            .isEqualTo(RepeatStatus.FINISHED);
                    verify(lifecycle).updatePipelineEstimatedRows(7L, 42L, commonProperties.uniprotApi().batch().chunkSize());

                    var request = ArgumentCaptor.forClass(Request.class);
                    verify(transport).execute(request.capture(), any());
                    assertThat(request.getValue().url()).isEqualTo("http://gene-service/internal/v1/exports/gene-count");
                    var headers = request.getValue().headers();
                    assertThat(headers.get(DATA_PROVIDER_HEADER)).containsExactly(API_DATA_PROVIDER);
                    assertThat(headers).doesNotContainKeys(USER_ID_HEADER, USER_ROLE_HEADER);
                    var bearer = headers.get(AUTHORIZATION);
                    assertThat(bearer).hasSize(1);
                    var authorization = bearer.iterator().next();
                    assertThat(authorization).startsWith("Bearer ");
                    var claims = SignedJWT.parse(authorization.substring("Bearer ".length())).getJWTClaimsSet();
                    assertThat(claims.getSubject()).isEqualTo("export-service");
                    assertThat(claims.getAudience()).containsExactly("gene-service");
                    assertThat(claims.getStringClaim("scope")).isEqualTo("catalog:export-count");
                    assertThat(claims.getJSONObjectClaim("act")).containsEntry("sub", "job-initiator");
                });
    }
}
