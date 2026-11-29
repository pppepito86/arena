package com.olimpiici.arena.web.rest;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

import java.io.IOException;
import java.util.Arrays;

import org.junit.Before;
import org.junit.Test;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.olimpiici.arena.security.AuthoritiesConstants;
import com.olimpiici.arena.service.InfosImportService;
import com.olimpiici.arena.service.dto.InfosImportDTOs.ImportProblemRequest;

public class InfosImportResourceTest {

    @Mock
    private InfosImportService infosImportService;

    private InfosImportResource resource;

    @Before
    public void setUp() {
        MockitoAnnotations.initMocks(this);
        resource = new InfosImportResource(infosImportService);
    }

    @Test
    public void testClassRequiresAdminRole() {
        PreAuthorize preAuthorize = InfosImportResource.class.getAnnotation(PreAuthorize.class);
        assertThat(preAuthorize).isNotNull();
        assertThat(preAuthorize.value()).contains(AuthoritiesConstants.ADMIN);
    }

    @Test
    public void testGetAnnouncements_InvalidUrlReturns400AndUpstreamErrorReturns502() throws Exception {
        when(infosImportService.fetchAnnouncements("https://evil.example.com"))
            .thenThrow(new IllegalArgumentException("Host not allowed"));
        ResponseEntity<?> badReq = resource.getAnnouncements("https://evil.example.com");
        assertThat(badReq.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);

        when(infosImportService.fetchAnnouncements(null))
            .thenThrow(new IOException("Connection refused"));
        ResponseEntity<?> badGw = resource.getAnnouncements(null);
        assertThat(badGw.getStatusCode()).isEqualTo(HttpStatus.BAD_GATEWAY);
    }

    @Test
    public void testImportProblem_MissingCompetitionReturns404AndDtosRoundTripJson() throws Exception {
        ObjectMapper mapper = new ObjectMapper();
        String json = "{\"competitionId\":10,\"subdirPath\":[\"A\",\"2026\"],\"title\":\"bitmax\",\"zipUrl\":\"https://infos.infosbg.com/files/a.zip\"}";
        ImportProblemRequest decoded = mapper.readValue(json, ImportProblemRequest.class);
        assertThat(decoded.competitionId).isEqualTo(10L);
        assertThat(decoded.subdirPath).isEqualTo(Arrays.asList("A", "2026"));

        when(infosImportService.importProblem(any()))
            .thenThrow(new InfosImportService.CompetitionNotFoundException("Not found"));
        ResponseEntity<?> response = resource.importProblem(decoded);
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
    }
}
