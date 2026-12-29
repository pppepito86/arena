package com.olimpiici.arena.web.rest;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.ZonedDateTime;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.List;

import org.junit.Before;
import org.junit.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.Captor;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.ResponseEntity;

import com.olimpiici.arena.domain.AdminAuditLog;
import com.olimpiici.arena.repository.AdminAuditLogRepository;
import com.olimpiici.arena.repository.CompetitionProblemRepository;
import com.olimpiici.arena.service.AdminAuditService;
import com.olimpiici.arena.service.dto.AdminAuditLogDTO;

public class AdminAuditLogResourceTest {

    @Mock
    private AdminAuditLogRepository adminAuditLogRepository;

    @Mock
    private CompetitionProblemRepository competitionProblemRepository;

    @Captor
    private ArgumentCaptor<Collection<Long>> problemIdsCaptor;

    private AdminAuditLogResource resource;

    @Before
    public void setup() {
        MockitoAnnotations.initMocks(this);
        resource = new AdminAuditLogResource(adminAuditLogRepository, competitionProblemRepository);
    }

    @Test
    public void getAll_EnrichesProblemEntriesWithCanonicalOrFallbackCompetitionProblem() {
        ZonedDateTime now = ZonedDateTime.now();
        AdminAuditLog canonicalSecond = auditEntry(1L, 7L, "marin", "problem.update",
            AdminAuditService.ENTITY_PROBLEM, 100L, "Problem A", "{\"note\":\"edit\"}", now);
        AdminAuditLog canonicalFirst = auditEntry(2L, 7L, "marin", "problem.update",
            AdminAuditService.ENTITY_PROBLEM, 150L, "Problem A2", null, now);
        AdminAuditLog fallbackEntry = auditEntry(3L, 7L, "marin", "problem.import_infos",
            AdminAuditService.ENTITY_PROBLEM, 200L, "Problem B", null, now);
        AdminAuditLog deletedEntry = auditEntry(4L, 7L, "marin", "problem.cleanup_delete",
            AdminAuditService.ENTITY_PROBLEM, 300L, "Deleted Problem", null, now);
        AdminAuditLog nullIdProblem = auditEntry(5L, 7L, "marin", "problem.update",
            AdminAuditService.ENTITY_PROBLEM, null, "No ID", null, now);
        // Same entityId (100L) as canonicalSecond to verify user entries never inherit problem routes.
        AdminAuditLog collidingUser = auditEntry(6L, 7L, "marin", "user.activate",
            AdminAuditService.ENTITY_USER, 100L, "student1", null, now);

        PageRequest pageable = PageRequest.of(0, 20);
        when(adminAuditLogRepository.find(any(), any(), any(), any(), any()))
            .thenReturn(new PageImpl<>(Arrays.asList(
                canonicalSecond, canonicalFirst, fallbackEntry, deletedEntry, nullIdProblem, collidingUser), pageable, 6));

        when(competitionProblemRepository.findProblemRouteIds(any())).thenReturn(Arrays.asList(
            // Problem 100: canonical CP (12) appears second -> must overwrite non-canonical (11)
            new Object[] { 100L, 501L, 11L, 12L },
            new Object[] { 100L, 502L, 12L, 12L },
            // Problem 150: canonical CP (15) appears first -> must not be overwritten by (16)
            new Object[] { 150L, 550L, 15L, 15L },
            new Object[] { 150L, 551L, 16L, 15L },
            // Problem 200: no canonical CP yet -> falls back to lowest-ID CP (21)
            new Object[] { 200L, 601L, 21L, null },
            new Object[] { 200L, 602L, 22L, null }
        ));

        ResponseEntity<List<AdminAuditLogDTO>> response = resource.getAll(null, null, null, null, pageable);

        verify(competitionProblemRepository).findProblemRouteIds(problemIdsCaptor.capture());
        assertThat(problemIdsCaptor.getValue()).containsExactlyInAnyOrder(100L, 150L, 200L, 300L);

        List<AdminAuditLogDTO> body = response.getBody();
        assertThat(body).hasSize(6);

        // Verify all mirrored fields on DTO 0 as well as resolved route.
        AdminAuditLogDTO dto0 = body.get(0);
        assertThat(dto0.id).isEqualTo(1L);
        assertThat(dto0.adminId).isEqualTo(7L);
        assertThat(dto0.adminLogin).isEqualTo("marin");
        assertThat(dto0.action).isEqualTo("problem.update");
        assertThat(dto0.entityType).isEqualTo(AdminAuditService.ENTITY_PROBLEM);
        assertThat(dto0.entityId).isEqualTo(100L);
        assertThat(dto0.entityLabel).isEqualTo("Problem A");
        assertThat(dto0.details).isEqualTo("{\"note\":\"edit\"}");
        assertThat(dto0.performedDate).isEqualTo(now);
        assertThat(dto0.competitionId).isEqualTo(502L);
        assertThat(dto0.competitionProblemId).isEqualTo(12L);

        assertThat(body.get(1).competitionId).isEqualTo(550L);
        assertThat(body.get(1).competitionProblemId).isEqualTo(15L);

        assertThat(body.get(2).competitionId).isEqualTo(601L);
        assertThat(body.get(2).competitionProblemId).isEqualTo(21L);

        assertThat(body.get(3).competitionId).isNull();
        assertThat(body.get(3).competitionProblemId).isNull();

        assertThat(body.get(4).competitionId).isNull();
        assertThat(body.get(4).competitionProblemId).isNull();

        assertThat(body.get(5).entityType).isEqualTo(AdminAuditService.ENTITY_USER);
        assertThat(body.get(5).competitionId).isNull();
        assertThat(body.get(5).competitionProblemId).isNull();
    }

    @Test
    public void getAll_SkipsCompetitionProblemLookupWhenNoProblemEntriesPresent() {
        AdminAuditLog userEntry = auditEntry(1L, 7L, "marin", "user.activate",
            AdminAuditService.ENTITY_USER, 42L, "student1", null, ZonedDateTime.now());
        PageRequest pageable = PageRequest.of(0, 20);
        when(adminAuditLogRepository.find(any(), any(), any(), any(), any()))
            .thenReturn(new PageImpl<>(Collections.singletonList(userEntry), pageable, 1));

        ResponseEntity<List<AdminAuditLogDTO>> response = resource.getAll(null, null, null, null, pageable);

        assertThat(response.getBody()).hasSize(1);
        verify(competitionProblemRepository, never()).findProblemRouteIds(any());
    }

    @Test
    public void getForProblem_ReturnsProblemEntriesOrderedNewestFirst() {
        AdminAuditLog entry = auditEntry(10L, 7L, "marin", "problem.update",
            AdminAuditService.ENTITY_PROBLEM, 2631L, "button", null, ZonedDateTime.now());
        when(adminAuditLogRepository.findByEntityTypeAndEntityIdOrderByPerformedDateDescIdDesc(
            AdminAuditService.ENTITY_PROBLEM, 2631L))
            .thenReturn(Collections.singletonList(entry));

        List<AdminAuditLog> result = resource.getForProblem(2631L);

        assertThat(result).containsExactly(entry);
    }

    private static AdminAuditLog auditEntry(Long id, Long adminId, String adminLogin, String action,
            String entityType, Long entityId, String label, String details, ZonedDateTime performedDate) {
        AdminAuditLog entry = new AdminAuditLog();
        entry.setId(id);
        entry.setAdminId(adminId);
        entry.setAdminLogin(adminLogin);
        entry.setAction(action);
        entry.setEntityType(entityType);
        entry.setEntityId(entityId);
        entry.setEntityLabel(label);
        entry.setDetails(details);
        entry.setPerformedDate(performedDate);
        return entry;
    }
}
