package com.bioinformatics.importservice;

import com.bioinformatics.gene.model.v1.SavedFilterClient;
import com.bioinformatics.importservice.client.SavedFilterService;
import com.bioinformatics.importservice.uniprot.ImportJobExecutor;
import com.nimbusds.jwt.SignedJWT;
import feign.Client;
import feign.Request;
import feign.Response;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ApplicationContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@SpringBootTest(properties = "common.service-token.enabled=true")
class ImportServiceApplicationTests {
    @MockitoBean
    ImportJobExecutor importJobExecutor;

    @MockitoBean
    Client feignTransport;

    @Autowired
    ApplicationContext context;

    @Autowired
    SavedFilterService savedFilterService;

    @Test
    void contextRegistersSavedFilterClient() {
        assertThat(context.getBeansOfType(SavedFilterClient.class)).hasSize(1);
    }

    @Test
    void batchFilterLookupSendsThePersistedInitiatorWithoutAUserSession() throws Exception {
        assertThat(SecurityContextHolder.getContext().getAuthentication()).isNull();
        when(feignTransport.execute(any(), any())).thenAnswer(invocation ->
                Response.builder().request(invocation.getArgument(0)).status(204).build());

        assertThat(savedFilterService.getSavedFilterForImportJob(42L, "batch-admin")).isEmpty();

        var sent = ArgumentCaptor.forClass(Request.class);
        verify(feignTransport).execute(sent.capture(), any());
        var request = sent.getValue();
        assertThat(request.url()).isEqualTo("http://gene-service/internal/v1/saved-filters/42");
        var authorization = request.headers().get("Authorization");
        assertThat(authorization).hasSize(1);
        var bearer = authorization.iterator().next();
        assertThat(bearer).startsWith("Bearer ");
        var claims = SignedJWT.parse(bearer.substring("Bearer ".length())).getJWTClaimsSet();
        assertThat(claims.getAudience()).containsExactly("gene-service");
        assertThat(claims.getJSONObjectClaim("act")).containsEntry("sub", "batch-admin");
        assertThat(SecurityContextHolder.getContext().getAuthentication()).isNull();
    }

}
