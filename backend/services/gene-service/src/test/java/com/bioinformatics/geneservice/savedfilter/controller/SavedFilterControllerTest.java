package com.bioinformatics.geneservice.savedfilter.controller;

import com.bioinformatics.common.exception.AccessDeniedException;
import com.bioinformatics.common.exception.DuplicateFilterNameException;
import com.bioinformatics.common.exception.ResourceNotFoundException;
import com.bioinformatics.gene.model.v1.GeneSearchRequest;
import com.bioinformatics.gene.model.v1.PageResponse;
import com.bioinformatics.gene.model.v1.SavedFilter;
import com.bioinformatics.geneservice.savedfilter.dto.SavedFilterCreateRequest;
import com.bioinformatics.geneservice.savedfilter.service.SavedFilterService;
import com.bioinformatics.shared.models.security.UserPrincipal;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.cache.CacheManager;
import org.springframework.cache.support.NoOpCacheManager;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Date;
import java.util.List;

import static com.bioinformatics.shared.models.security.AppClaims.ROLES;
import static com.bioinformatics.shared.models.security.AppClaims.TYPE;
import static com.bioinformatics.shared.models.security.Constants.*;
import static com.bioinformatics.shared.models.security.TypeClaimValue.ACCESS_TOKEN;
import static org.hamcrest.Matchers.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/**
 * Unit tests for {@link SavedFilterController}.
 * <p>
 * Tests all endpoints with success and error scenarios, covering:
 * - GET /api/saved-filters: list saved filters for current user
 * - POST /api/saved-filters: create a new saved filter
 * - GET /api/saved-filters/{id}: load a saved filter
 * - DELETE /api/saved-filters/{id}: delete a saved filter
 * <p>
 * Authorization checks and edge cases are explicitly tested.
 */
@Testcontainers
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@TestPropertySource(properties = "app.rate-limiter.enabled=false")
@AutoConfigureMockMvc
class SavedFilterControllerTest {

    private static final String JWT_SECRET = "test-secret-key-at-least-32-characters-long";
    private static final String JWT_ISSUER = "bioinformatics-auth";
    private static final String JWT_AUDIENCE = "bioinformatics-dashboard-clients";

    @Autowired
    private MockMvc mockMvc;
    private ObjectMapper objectMapper;
    @MockitoBean
    private SavedFilterService service;

    @TestConfiguration
    static class CacheTestConfig {
        @Bean
        @Primary
        public CacheManager cacheManager() {
            return new NoOpCacheManager();
        }
    }

    private SavedFilterCreateRequest validRequest;
    private SavedFilter testFilterDto;

    @BeforeEach
    void setUp() {
        objectMapper = new ObjectMapper();
        // Setup valid request
        var geneSearchRequest = new GeneSearchRequest(
                "kinase", // globalSearch
                null, // accession
                null, // entryName
                null, // geneNamePrimary
                null, // proteinFullName
                true, // reviewed
                null, // organism
                null, // taxid
                null, // lineage
                null, // lengthMin
                null, // lengthMax
                null, // molecularWeightMin
                null, // molecularWeightMax
                null, // evidenceLevels
                null, // keywords
                null, // goTermId
                null, // goAspect
                null, // featureType
                null, // crossRefSource
                0, // page
                10, // size
                null, // sort
                null  // direction
        );
        validRequest = new SavedFilterCreateRequest("My Filter", geneSearchRequest);
        // Setup test filter DTO
        testFilterDto = new SavedFilter(
                1L,
                "My Filter",
                geneSearchRequest,
                Instant.now()
        );
    }

    // ====== GET /api/saved-filters ======
    @Test
    @DisplayName("GET /api/saved-filters - Should list filters for current user with ROLE_USER")
    void listSavedFilters_withAuthenticatedUser_returnsFilters() throws Exception {
        var filters = List.of(testFilterDto);
        when(service.listForCurrentUser(any(UserPrincipal.class), any(Integer.class), any(Integer.class))).thenReturn(new PageResponse<>(filters, 0, 1, 1, 1));
        mockMvc.perform(get("/api/saved-filters")
                        .header(HttpHeaders.AUTHORIZATION, BEARER + userJwt()))
                .andExpect(status().isOk())
                .andExpect(content().contentType(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.content", hasSize(1)))
                .andExpect(jsonPath("$.content[0].id", is(1)))
                .andExpect(jsonPath("$.content[0].name", is("My Filter")))
                .andExpect(jsonPath("$.content[0].createdAt", notNullValue()));
        verify(service).listForCurrentUser(any(UserPrincipal.class), any(Integer.class), any(Integer.class));
    }

    @Test
    @DisplayName("GET /api/saved-filters - Should list empty filters when user has none")
    void listSavedFilters_withNoFilters_returnsEmptyList() throws Exception {
        when(service.listForCurrentUser(any(UserPrincipal.class), any(Integer.class), any(Integer.class))).thenReturn(new PageResponse<>(List.of(), 0, 1, 1, 1));
        mockMvc.perform(get("/api/saved-filters")
                        .header(HttpHeaders.AUTHORIZATION, BEARER + userJwt()))
                .andExpect(status().isOk())
                .andExpect(content().contentType(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.content", hasSize(0)));
        verify(service).listForCurrentUser(any(UserPrincipal.class), any(Integer.class), any(Integer.class));
    }

    @Test
    @DisplayName("GET /api/saved-filters - Should list filters for ADMIN user")
    void listSavedFilters_withAdminRole_returnsFilters() throws Exception {
        var filters = List.of(testFilterDto);
        when(service.listForCurrentUser(any(UserPrincipal.class), any(Integer.class), any(Integer.class))).thenReturn(new PageResponse<>(filters, 0, 1, 1, 1));
        mockMvc.perform(get("/api/saved-filters")
                        .header(HttpHeaders.AUTHORIZATION, BEARER + adminJwt()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content", hasSize(1)));
        verify(service).listForCurrentUser(any(UserPrincipal.class), any(Integer.class), any(Integer.class));
    }

    @Test
    @DisplayName("GET /api/saved-filters - Should return 401 Unauthorized without authentication")
    void listSavedFilters_withoutAuthentication_returnsUnauthorized() throws Exception {
        mockMvc.perform(get("/api/saved-filters"))
                .andExpect(status().isUnauthorized());
        verify(service, never()).listForCurrentUser(any(UserPrincipal.class), any(Integer.class), any(Integer.class));
    }

    @Test
    @DisplayName("GET /api/saved-filters - Should return multiple filters ordered correctly")
    void listSavedFilters_withMultipleFilters_returnsAll() throws Exception {
        var filter2 = new SavedFilter(
                2L,
                "Filter 2",
                validRequest.filterJson(),
                Instant.now().plusSeconds(60)
        );
        var filter3 = new SavedFilter(
                3L,
                "Filter 3",
                validRequest.filterJson(),
                Instant.now().plusSeconds(120)
        );
        var filters = List.of(testFilterDto, filter2, filter3);
        when(service.listForCurrentUser(any(UserPrincipal.class), any(Integer.class), any(Integer.class))).thenReturn(new PageResponse<>(filters, 0, 1, 3, 3));
        mockMvc.perform(get("/api/saved-filters")
                        .header(HttpHeaders.AUTHORIZATION, BEARER + userJwt()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content", hasSize(3)))
                .andExpect(jsonPath("$.content[0].name", is("My Filter")))
                .andExpect(jsonPath("$.content[1].name", is("Filter 2")))
                .andExpect(jsonPath("$.content[2].name", is("Filter 3")));
        verify(service).listForCurrentUser(any(UserPrincipal.class), any(Integer.class), any(Integer.class));
    }

    // ====== POST /api/saved-filters ======
    @Test
    @DisplayName("POST /api/saved-filters - Should create filter with valid request")
    void createSavedFilter_withValidRequest_returnsCreatedFilter() throws Exception {
        when(service.create(any(SavedFilterCreateRequest.class), any(UserPrincipal.class)))
                .thenReturn(testFilterDto);
        var requestJson = objectMapper.writeValueAsString(validRequest);
        mockMvc.perform(post("/api/saved-filters")
                        .header(HttpHeaders.AUTHORIZATION, BEARER + userJwt())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(requestJson))
                .andExpect(status().isCreated())
                .andExpect(content().contentType(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.id", is(1)))
                .andExpect(jsonPath("$.name", is("My Filter")))
                .andExpect(jsonPath("$.createdAt", notNullValue()));
        verify(service).create(any(SavedFilterCreateRequest.class), any(UserPrincipal.class));
    }

    @Test
    @DisplayName("POST /api/saved-filters - Should reject request with empty name")
    void createSavedFilter_withEmptyName_returnsBadRequest() throws Exception {
        var invalidRequest = new SavedFilterCreateRequest("", validRequest.filterJson());
        var requestJson = objectMapper.writeValueAsString(invalidRequest);
        mockMvc.perform(post("/api/saved-filters")
                        .header(HttpHeaders.AUTHORIZATION, BEARER + userJwt())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(requestJson))
                .andExpect(status().isBadRequest());
        verify(service, never()).create(any(SavedFilterCreateRequest.class), any(UserPrincipal.class));
    }

    @Test
    @DisplayName("POST /api/saved-filters - Should reject request with null name")
    void createSavedFilter_withNullName_returnsBadRequest() throws Exception {
        var invalidRequest = new SavedFilterCreateRequest(null, validRequest.filterJson());
        var requestJson = objectMapper.writeValueAsString(invalidRequest);
        mockMvc.perform(post("/api/saved-filters")
                        .header(HttpHeaders.AUTHORIZATION, BEARER + userJwt())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(requestJson))
                .andExpect(status().isBadRequest());
        verify(service, never()).create(any(SavedFilterCreateRequest.class), any(UserPrincipal.class));
    }

    @Test
    @DisplayName("POST /api/saved-filters - Should reject name exceeding 100 characters")
    void createSavedFilter_withNameTooLong_returnsBadRequest() throws Exception {
        var longName = "a".repeat(101);
        var invalidRequest = new SavedFilterCreateRequest(longName, validRequest.filterJson());
        var requestJson = objectMapper.writeValueAsString(invalidRequest);
        mockMvc.perform(post("/api/saved-filters")
                        .header(HttpHeaders.AUTHORIZATION, BEARER + userJwt())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(requestJson))
                .andExpect(status().isBadRequest());
        verify(service, never()).create(any(SavedFilterCreateRequest.class), any(UserPrincipal.class));
    }

    @Test
    @DisplayName("POST /api/saved-filters - Should reject request with null filterJson")
    void createSavedFilter_withNullFilterJson_returnsBadRequest() throws Exception {
        var invalidRequest = new SavedFilterCreateRequest("Valid Name", null);
        var requestJson = objectMapper.writeValueAsString(invalidRequest);
        mockMvc.perform(post("/api/saved-filters")
                        .header(HttpHeaders.AUTHORIZATION, BEARER + userJwt())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(requestJson))
                .andExpect(status().isBadRequest());
        verify(service, never()).create(any(SavedFilterCreateRequest.class), any(UserPrincipal.class));
    }

    @Test
    @DisplayName("POST /api/saved-filters - Should handle duplicate filter name exception")
    void createSavedFilter_withDuplicateName_returnsConflict() throws Exception {
        when(service.create(any(SavedFilterCreateRequest.class), any(UserPrincipal.class)))
                .thenThrow(new DuplicateFilterNameException("Duplicated filter name My Filter", new Exception()));
        var requestJson = objectMapper.writeValueAsString(validRequest);
        mockMvc.perform(post("/api/saved-filters")
                        .header(HttpHeaders.AUTHORIZATION, BEARER + userJwt())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(requestJson))
                .andExpect(status().isConflict());
        verify(service).create(any(SavedFilterCreateRequest.class), any(UserPrincipal.class));
    }

    @Test
    @DisplayName("POST /api/saved-filters - Should return 401 Unauthorized without authentication")
    void createSavedFilter_withoutAuthentication_returnsUnauthorized() throws Exception {
        var requestJson = objectMapper.writeValueAsString(validRequest);
        mockMvc.perform(post("/api/saved-filters")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(requestJson))
                .andExpect(status().isUnauthorized());
        verify(service, never()).create(any(SavedFilterCreateRequest.class), any(UserPrincipal.class));
    }

    @Test
    @DisplayName("POST /api/saved-filters - Should create filter with ROLE_ADMIN")
    void createSavedFilter_withAdminRole_returnsCreatedFilter() throws Exception {
        when(service.create(any(SavedFilterCreateRequest.class), any(UserPrincipal.class)))
                .thenReturn(testFilterDto);
        var requestJson = objectMapper.writeValueAsString(validRequest);
        mockMvc.perform(post("/api/saved-filters")
                        .header(HttpHeaders.AUTHORIZATION, BEARER + adminJwt())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(requestJson))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.id", is(1)));
        verify(service).create(any(SavedFilterCreateRequest.class), any(UserPrincipal.class));
    }

    @Test
    @DisplayName("POST /api/saved-filters - Should handle malformed JSON gracefully")
    void createSavedFilter_withMalformedJson_returnsBadRequest() throws Exception {
        mockMvc.perform(post("/api/saved-filters")
                        .header(HttpHeaders.AUTHORIZATION, BEARER + userJwt())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{invalid json}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message", is("Request body is missing or malformed")));
        verify(service, never()).create(any(SavedFilterCreateRequest.class), any(UserPrincipal.class));
    }

    // ====== GET /api/saved-filters/{id} ======
    @Test
    @DisplayName("GET /api/saved-filters/{id} - Should load the filter as the calling user")
    void getSavedFilter_withValidId_passesCallerToService() throws Exception {
        when(service.getSavedFilterById(eq(1L), argThat(user -> "test_user".equals(user.id())))).thenReturn(testFilterDto);
        mockMvc.perform(get("/api/saved-filters/1")
                        .header(HttpHeaders.AUTHORIZATION, BEARER + userJwt()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id", is(1)))
                .andExpect(jsonPath("$.name", is("My Filter")));
    }

    @Test
    @DisplayName("GET /api/saved-filters/{id} - Should load any filter for ADMIN")
    void getSavedFilter_withAdminRole_returnsFilter() throws Exception {
        when(service.getSavedFilterById(eq(1L), argThat(UserPrincipal::isAdmin))).thenReturn(testFilterDto);
        mockMvc.perform(get("/api/saved-filters/1")
                        .header(HttpHeaders.AUTHORIZATION, BEARER + adminJwt()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id", is(1)));
    }

    @Test
    @DisplayName("GET /api/saved-filters/{id} - Should return 403 for another user's filter")
    void getSavedFilter_ofAnotherUser_returnsForbidden() throws Exception {
        when(service.getSavedFilterById(eq(1L), any(UserPrincipal.class)))
                .thenThrow(new AccessDeniedException("You don't have permission to load this filter"));
        mockMvc.perform(get("/api/saved-filters/1")
                        .header(HttpHeaders.AUTHORIZATION, BEARER + userJwt()))
                .andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("GET /api/saved-filters/{id} - Should return 404 when filter not found")
    void getSavedFilter_withNonExistentId_returnsNotFound() throws Exception {
        when(service.getSavedFilterById(eq(999L), any(UserPrincipal.class)))
                .thenThrow(ResourceNotFoundException.forSavedFilter(999L));
        mockMvc.perform(get("/api/saved-filters/999")
                        .header(HttpHeaders.AUTHORIZATION, BEARER + userJwt()))
                .andExpect(status().isNotFound());
    }

    @Test
    @DisplayName("GET /api/saved-filters/{id} - Should return 401 Unauthorized without authentication")
    void getSavedFilter_withoutAuthentication_returnsUnauthorized() throws Exception {
        mockMvc.perform(get("/api/saved-filters/1"))
                .andExpect(status().isUnauthorized());
        verify(service, never()).getSavedFilterById(any(Long.class), any(UserPrincipal.class));
    }

    // ====== DELETE /api/saved-filters/{id} ======
    @Test
    @DisplayName("DELETE /api/saved-filters/{id} - Should delete filter owned by current user")
    void deleteSavedFilter_withValidId_returnsNoContent() throws Exception {
        doNothing().when(service).delete(eq(1L), any(UserPrincipal.class));
        mockMvc.perform(delete("/api/saved-filters/1")
                        .header(HttpHeaders.AUTHORIZATION, BEARER + userJwt()))
                .andExpect(status().isNoContent())
                .andExpect(content().string(""));
        verify(service).delete(eq(1L), any(UserPrincipal.class));
    }

    @Test
    @DisplayName("DELETE /api/saved-filters/{id} - Should return 404 when filter not found")
    void deleteSavedFilter_withNonExistentId_returnsNotFound() throws Exception {
        doThrow(ResourceNotFoundException.forSavedFilter(999L))
                .when(service).delete(eq(999L), any(UserPrincipal.class));
        mockMvc.perform(delete("/api/saved-filters/999")
                        .header(HttpHeaders.AUTHORIZATION, BEARER + userJwt()))
                .andExpect(status().isNotFound());
        verify(service).delete(eq(999L), any(UserPrincipal.class));
    }

    @Test
    @DisplayName("DELETE /api/saved-filters/{id} - Should return 403 when user lacks permission")
    void deleteSavedFilter_withoutPermission_returnsForbidden() throws Exception {
        doThrow(new AccessDeniedException("You don't have permission to delete this filter"))
                .when(service).delete(eq(1L), any(UserPrincipal.class));
        mockMvc.perform(delete("/api/saved-filters/1")
                        .header(HttpHeaders.AUTHORIZATION, BEARER + userJwt()))
                .andExpect(status().isForbidden());
        verify(service).delete(eq(1L), any(UserPrincipal.class));
    }

    @Test
    @DisplayName("DELETE /api/saved-filters/{id} - Should return 401 Unauthorized without authentication")
    void deleteSavedFilter_withoutAuthentication_returnsUnauthorized() throws Exception {
        mockMvc.perform(delete("/api/saved-filters/1"))
                .andExpect(status().isUnauthorized());
        verify(service, never()).delete(any(Long.class), any(UserPrincipal.class));
    }

    @Test
    @DisplayName("DELETE /api/saved-filters/{id} - Admin should delete any filter")
    void deleteSavedFilter_withAdminRole_deletesAnyFilter() throws Exception {
        doNothing().when(service).delete(eq(1L), any(UserPrincipal.class));
        mockMvc.perform(delete("/api/saved-filters/1")
                        .header(HttpHeaders.AUTHORIZATION, BEARER + adminJwt()))
                .andExpect(status().isNoContent());
        verify(service).delete(eq(1L), any(UserPrincipal.class));
    }

    @Test
    @DisplayName("DELETE /api/saved-filters/{id} - Should handle invalid ID format gracefully")
    void deleteSavedFilter_withInvalidIdFormat_returnsServerError() throws Exception {
        mockMvc.perform(delete("/api/saved-filters/invalid")
                        .header(HttpHeaders.AUTHORIZATION, BEARER + userJwt()))
                .andExpect(status().isInternalServerError());
        verify(service, never()).delete(any(Long.class), any(UserPrincipal.class));
    }

    @Test
    @DisplayName("DELETE /api/saved-filters/{id} - Should handle multiple sequential deletes")
    void deleteSavedFilter_multipleDeletionsInSequence_succeeds() throws Exception {
        doNothing().when(service).delete(any(Long.class), any(UserPrincipal.class));
        mockMvc.perform(delete("/api/saved-filters/1")
                        .header(HttpHeaders.AUTHORIZATION, BEARER + userJwt()))
                .andExpect(status().isNoContent());
        mockMvc.perform(delete("/api/saved-filters/2")
                        .header(HttpHeaders.AUTHORIZATION, BEARER + userJwt()))
                .andExpect(status().isNoContent());
        mockMvc.perform(delete("/api/saved-filters/3")
                        .header(HttpHeaders.AUTHORIZATION, BEARER + userJwt()))
                .andExpect(status().isNoContent());
        verify(service, times(3)).delete(any(Long.class), any(UserPrincipal.class));
    }

    // ====== Authorization Tests ======
    @Test
    @DisplayName("All endpoints should require USER or ADMIN role")
    void allEndpoints_requiresAuthenticatedUser() throws Exception {
        mockMvc.perform(get("/api/saved-filters"))
                .andExpect(status().isUnauthorized());
        var requestJson = objectMapper.writeValueAsString(validRequest);
        mockMvc.perform(post("/api/saved-filters")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(requestJson))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(delete("/api/saved-filters/1"))
                .andExpect(status().isUnauthorized());
        verify(service, never()).listForCurrentUser(any(UserPrincipal.class), any(Integer.class), any(Integer.class));
        verify(service, never()).create(any(SavedFilterCreateRequest.class), any(UserPrincipal.class));
        verify(service, never()).delete(any(Long.class), any(UserPrincipal.class));
    }

    // ====== Response Content Type Tests ======
    @Test
    @DisplayName("GET /api/saved-filters - Should return JSON content type")
    void listSavedFilters_shouldReturnJsonContentType() throws Exception {
        when(service.listForCurrentUser(any(UserPrincipal.class), any(Integer.class), any(Integer.class))).thenReturn(new PageResponse<>(List.of(testFilterDto), 0, 1, 1, 1));
        mockMvc.perform(get("/api/saved-filters")
                        .header(HttpHeaders.AUTHORIZATION, BEARER + userJwt())
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isOk())
                .andExpect(content().contentType(MediaType.APPLICATION_JSON));
    }

    @Test
    @DisplayName("POST /api/saved-filters - Should return JSON content type")
    void createSavedFilter_shouldReturnJsonContentType() throws Exception {
        when(service.create(any(SavedFilterCreateRequest.class), any(UserPrincipal.class)))
                .thenReturn(testFilterDto);
        var requestJson = objectMapper.writeValueAsString(validRequest);
        mockMvc.perform(post("/api/saved-filters")
                        .header(HttpHeaders.AUTHORIZATION, BEARER + userJwt())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(requestJson)
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isCreated())
                .andExpect(content().contentType(MediaType.APPLICATION_JSON));
    }

    private static String adminJwt() {
        return jwt("admin_user", List.of(ADMIN_ROLE));
    }

    private static String userJwt() {
        return jwt("test_user", List.of(USER_ROLE));
    }

    private static String jwt(String subject, List<String> roles) {
        return Jwts.builder().issuer(JWT_ISSUER).subject(subject)
                .audience().add(JWT_AUDIENCE).and()
                .issuedAt(new Date()).expiration(Date.from(Instant.now().plusSeconds(300)))
                .claim(TYPE.getClaim(), ACCESS_TOKEN.getValue())
                .claim(ROLES.getClaim(), roles)
                .signWith(Keys.hmacShaKeyFor(JWT_SECRET.getBytes(StandardCharsets.UTF_8)))
                .compact();
    }
}