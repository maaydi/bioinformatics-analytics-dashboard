package com.bioinformatics.importservice.client;

import com.bioinformatics.gene.model.v1.SavedFilterClient;
import com.bioinformatics.shared.models.security.UserPrincipal;
import feign.FeignException;
import feign.Request;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class SavedFilterServiceTest {

    private static final Request REQUEST = Request.create(Request.HttpMethod.GET, "/internal/v1/saved-filters/99",
            Map.of(), null, StandardCharsets.UTF_8, null);

    private final SavedFilterClient client = mock(SavedFilterClient.class);
    private final SavedFilterService service = new SavedFilterService(client);
    private final UserPrincipal admin = new UserPrincipal("admin", List.of("ROLE_ADMIN"), "postgres");

    @Test
    void aFilterUnknownToGeneServiceIsEmpty() {
        when(client.getSavedFilterById(99L)).thenThrow(new FeignException.NotFound("not found", REQUEST, null, null));

        assertThat(service.getSavedFilterById(99L, admin)).isEmpty();
    }

    @Test
    void otherFailuresAreNotHidden() {
        var unavailable = new FeignException.ServiceUnavailable("unavailable", REQUEST, null, null);
        when(client.getSavedFilterById(99L)).thenThrow(unavailable);

        assertThatThrownBy(() -> service.getSavedFilterById(99L, admin)).isSameAs(unavailable);
    }
}
