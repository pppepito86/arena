package com.olimpiici.arena.web.rest;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.doThrow;

import org.junit.Before;
import org.junit.Test;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;

import com.olimpiici.arena.security.AuthoritiesConstants;
import com.olimpiici.arena.service.AdminCleanupService;

public class AdminCleanupResourceTest {

    @Mock
    private AdminCleanupService adminCleanupService;

    private AdminCleanupResource resource;

    @Before
    public void setUp() {
        MockitoAnnotations.initMocks(this);
        resource = new AdminCleanupResource(adminCleanupService);
    }

    @Test
    public void testRequiresAdminRole() {
        PreAuthorize preAuthorize = AdminCleanupResource.class.getAnnotation(PreAuthorize.class);
        assertThat(preAuthorize).isNotNull();
        assertThat(preAuthorize.value()).contains(AuthoritiesConstants.ADMIN);
    }

    @Test
    public void testDeleteErrorStatusMappings() throws Exception {
        doThrow(new AdminCleanupService.EntityNotFoundException("Not found")).when(adminCleanupService).deleteProblem(10L);
        assertThat(resource.deleteProblem(10L).getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);

        doThrow(new IllegalStateException("Has user submissions")).when(adminCleanupService).deleteProblem(11L);
        assertThat(resource.deleteProblem(11L).getStatusCode()).isEqualTo(HttpStatus.CONFLICT);

        doThrow(new IllegalArgumentException("Protected")).when(adminCleanupService).deleteCompetition(1L);
        assertThat(resource.deleteCompetition(1L).getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);

        doThrow(new IllegalStateException("Has problems")).when(adminCleanupService).deleteCompetition(20L);
        assertThat(resource.deleteCompetition(20L).getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
    }
}
