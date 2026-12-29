package com.olimpiici.arena.web.rest;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.lang.reflect.Method;
import java.util.Collections;
import java.util.List;
import java.util.Optional;

import org.junit.Before;
import org.junit.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.test.util.ReflectionTestUtils;

import com.olimpiici.arena.grader.WorkerPool;
import com.olimpiici.arena.security.AuthoritiesConstants;
import com.olimpiici.arena.service.AdminAuditService;
import com.olimpiici.arena.service.CompetitionProblemService;
import com.olimpiici.arena.service.ProblemService;
import com.olimpiici.arena.service.dto.FieldChange;
import com.olimpiici.arena.service.dto.ProblemDTO;
import com.olimpiici.arena.service.dto.ProblemPackageInfoDTO;
import com.olimpiici.arena.web.rest.errors.BadRequestAlertException;

public class ProblemResourceTest {

    @Mock
    private ProblemService problemService;

    @Mock
    private CompetitionProblemService competitionProblemService;

    @Mock
    private WorkerPool workerPool;

    @Mock
    private AdminAuditService adminAuditService;

    private ProblemResource problemResource;

    @Before
    public void setup() {
        MockitoAnnotations.initMocks(this);
        problemResource = new ProblemResource(problemService, competitionProblemService);
        ReflectionTestUtils.setField(problemResource, "workerPool", workerPool);
        ReflectionTestUtils.setField(problemResource, "adminAuditService", adminAuditService);
    }

    @Test
    public void testUpdateZip_UnknownProblemReturns404() throws Exception {
        when(problemService.exists(9999L)).thenReturn(false);
        MockMultipartFile file = new MockMultipartFile("file", "problem.zip", "application/zip", new byte[] { 1, 2, 3 });

        ResponseEntity<?> response = problemResource.updateZip(9999L, file);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
        verify(problemService, never()).replaceProblemZip(anyLong(), any());
        verify(workerPool, never()).deleteProblem(anyLong());
    }

    @Test
    public void testUpdateZip_ReturnsPackageInfoDto() throws Exception {
        when(problemService.exists(42L)).thenReturn(true);
        when(competitionProblemService.findAllByProblem(42L)).thenReturn(Collections.emptyList());
        ProblemPackageInfoDTO info = new ProblemPackageInfoDTO();
        info.setHasPackage(true);
        info.setTestCount(20);
        when(problemService.inspectPackage(42L)).thenReturn(info);
        MockMultipartFile file = new MockMultipartFile("file", "problem.zip", "application/zip", new byte[] { 1, 2, 3 });

        ResponseEntity<ProblemPackageInfoDTO> response = problemResource.updateZip(42L, file);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getBody()).isNotNull();
        assertThat(response.getBody().getTestCount()).isEqualTo(20);
        verify(problemService).replaceProblemZip(anyLong(), any());
        verify(workerPool).deleteProblem(42L);
    }

    @Test
    public void testGetPackageInfo_RequiresAdminRoleAndChecksExistence() throws Exception {
        Method method = ProblemResource.class.getMethod("getPackageInfo", Long.class);
        PreAuthorize preAuthorize = method.getAnnotation(PreAuthorize.class);
        assertThat(preAuthorize).isNotNull();
        assertThat(preAuthorize.value()).contains(AuthoritiesConstants.ADMIN);

        when(problemService.exists(999L)).thenReturn(false);
        assertThat(problemResource.getPackageInfo(999L).getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);

        when(problemService.exists(42L)).thenReturn(true);
        ProblemPackageInfoDTO info = new ProblemPackageInfoDTO();
        info.setHasPackage(true);
        when(problemService.inspectPackage(42L)).thenReturn(info);
        ResponseEntity<ProblemPackageInfoDTO> response = problemResource.getPackageInfo(42L);
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getBody().isHasPackage()).isTrue();
    }

    @Test
    public void testUpdateProblem_RejectsNonPositiveLimitsBeforeSaving() throws Exception {
        ProblemDTO badTime = new ProblemDTO();
        badTime.setId(42L);
        badTime.setMemory(512);
        badTime.setTime(0);

        assertThatThrownBy(() -> problemResource.updateProblem(badTime))
            .isInstanceOf(BadRequestAlertException.class);

        ProblemDTO badMemory = new ProblemDTO();
        badMemory.setId(42L);
        badMemory.setMemory(-128);
        badMemory.setTime(1000);

        assertThatThrownBy(() -> problemResource.updateProblem(badMemory))
            .isInstanceOf(BadRequestAlertException.class);

        verify(problemService, never()).save(any());
        verify(problemService, never()).updateLimits(anyLong(), any(), any());
    }

    @Test
    public void testUpdateProblem_CallsCombinedUpdateLimitsOnce() throws Exception {
        ProblemDTO dto = new ProblemDTO();
        dto.setId(42L);
        dto.setTitle("Belote");
        dto.setVersion(1);
        dto.setMemory(512);
        dto.setTime(1500);

        when(problemService.findOne(42L)).thenReturn(Optional.of(dto));
        when(problemService.setLimitsToDto(dto)).thenReturn(dto);
        when(problemService.save(dto)).thenReturn(dto);

        ResponseEntity<ProblemDTO> response = problemResource.updateProblem(dto);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        verify(problemService).save(dto);
        verify(problemService).updateLimits(42L, 1500, 512);
    }

    @Test
    @SuppressWarnings("unchecked")
    public void testCreateProblem_AllowsDraftPlaceholderAndAuditsDisabledReason() throws Exception {
        ProblemDTO draft = new ProblemDTO();
        when(problemService.save(draft)).thenAnswer(inv -> {
            ProblemDTO saved = inv.getArgument(0);
            saved.setId(6L);
            return saved;
        });

        ResponseEntity<ProblemDTO> draftResponse = problemResource.createProblem(draft);
        assertThat(draftResponse.getStatusCode()).isEqualTo(HttpStatus.CREATED);

        ProblemDTO valid = new ProblemDTO();
        valid.setTitle("Draft");
        valid.setVersion(0);
        valid.setDisabledReason("  Missing tests  ");

        when(problemService.save(valid)).thenAnswer(inv -> {
            ProblemDTO saved = inv.getArgument(0);
            saved.setId(7L);
            return saved;
        });

        ResponseEntity<ProblemDTO> response = problemResource.createProblem(valid);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        assertThat(valid.getDisabledReason()).isEqualTo("Missing tests");

        ArgumentCaptor<List<FieldChange>> captor = ArgumentCaptor.forClass(List.class);
        verify(adminAuditService).log(eq("problem.create"), eq(AdminAuditService.ENTITY_PROBLEM),
            eq(7L), eq("Draft"), captor.capture());
        assertThat(captor.getValue())
            .extracting(FieldChange::getField, FieldChange::getOldValue, FieldChange::getNewValue)
            .containsExactly(org.assertj.core.groups.Tuple.tuple("disabledReason", null, "Missing tests"));
    }

    @Test
    @SuppressWarnings("unchecked")
    public void testUpdateProblem_ValidatesDisabledReasonAndAuditsChange() throws Exception {
        ProblemDTO missingReason = new ProblemDTO();
        missingReason.setId(42L);
        missingReason.setVersion(0);
        missingReason.setDisabledReason(" ");

        assertThatThrownBy(() -> problemResource.updateProblem(missingReason))
            .isInstanceOf(BadRequestAlertException.class);

        ProblemDTO tooLong = new ProblemDTO();
        tooLong.setId(42L);
        tooLong.setVersion(0);
        tooLong.setDisabledReason(String.join("", Collections.nCopies(1001, "a")));

        assertThatThrownBy(() -> problemResource.updateProblem(tooLong))
            .isInstanceOf(BadRequestAlertException.class);
        verify(problemService, never()).save(any());

        ProblemDTO before = new ProblemDTO();
        before.setId(42L);
        before.setTitle("Belote");
        before.setVersion(1);

        ProblemDTO updated = new ProblemDTO();
        updated.setId(42L);
        updated.setTitle("Belote");
        updated.setVersion(0);
        updated.setDisabledReason("  Broken checker  ");

        when(problemService.findOne(42L)).thenReturn(Optional.of(before));
        when(problemService.setLimitsToDto(before)).thenReturn(before);
        when(problemService.save(updated)).thenReturn(updated);

        ResponseEntity<ProblemDTO> response = problemResource.updateProblem(updated);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(updated.getDisabledReason()).isEqualTo("Broken checker");

        ArgumentCaptor<List<FieldChange>> captor = ArgumentCaptor.forClass(List.class);
        verify(adminAuditService).logIfChanged(eq("problem.update"), eq(AdminAuditService.ENTITY_PROBLEM),
            eq(42L), eq("Belote"), captor.capture());
        assertThat(captor.getValue())
            .extracting(FieldChange::getField, FieldChange::getOldValue, FieldChange::getNewValue)
            .containsExactlyInAnyOrder(
                org.assertj.core.groups.Tuple.tuple("version", "1", "0"),
                org.assertj.core.groups.Tuple.tuple("disabledReason", null, "Broken checker"));
    }
}
