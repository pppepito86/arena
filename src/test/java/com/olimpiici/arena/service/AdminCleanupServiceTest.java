package com.olimpiici.arena.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.ZonedDateTime;
import java.util.Arrays;
import java.util.Collections;
import java.util.Optional;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;
import org.apache.commons.io.FileUtils;

import com.olimpiici.arena.config.ApplicationProperties;
import com.olimpiici.arena.domain.Competition;
import com.olimpiici.arena.domain.CompetitionProblem;
import com.olimpiici.arena.domain.Problem;
import com.olimpiici.arena.domain.Tag;
import com.olimpiici.arena.repository.AdminAuditLogRepository;
import com.olimpiici.arena.repository.CompetitionProblemRepository;
import com.olimpiici.arena.repository.CompetitionRepository;
import com.olimpiici.arena.repository.ProblemRepository;
import com.olimpiici.arena.repository.SubmissionRepository;
import com.olimpiici.arena.repository.TagCollectionTagRepository;
import com.olimpiici.arena.repository.TagRepository;
import com.olimpiici.arena.repository.UserRepository;
import com.olimpiici.arena.service.dto.AdminCleanupDTOs.BulkDeleteResult;
import com.olimpiici.arena.service.dto.AdminCleanupDTOs.CleanupReport;

public class AdminCleanupServiceTest {

    @Mock private CompetitionRepository competitionRepository;
    @Mock private CompetitionProblemRepository competitionProblemRepository;
    @Mock private ProblemRepository problemRepository;
    @Mock private SubmissionRepository submissionRepository;
    @Mock private TagRepository tagRepository;
    @Mock private TagCollectionTagRepository tagCollectionTagRepository;
    @Mock private UserRepository userRepository;
    @Mock private AdminAuditLogRepository adminAuditLogRepository;
    @Mock private ProblemService problemService;
    @Mock private AdminAuditService adminAuditService;
    @Mock private ApplicationProperties applicationProperties;

    private AdminCleanupService service;
    private Path tempWorkDir;

    @Before
    public void setUp() throws Exception {
        MockitoAnnotations.initMocks(this);
        tempWorkDir = Files.createTempDirectory("arena-cleanup-test-");
        when(applicationProperties.getWorkDir()).thenReturn(tempWorkDir.toString());
        when(userRepository.findAdminUserIds()).thenReturn(Collections.singletonList(3L));
        when(submissionRepository.summarizeSubmissionsByProblem(anyCollection())).thenReturn(Collections.emptyList());
        when(adminAuditLogRepository.findLatestAuditDates()).thenReturn(Collections.emptyList());
        when(tagRepository.findUnusedHiddenTags()).thenReturn(Collections.emptyList());
        when(submissionRepository.findBadSubmissionSummaries()).thenReturn(Collections.emptyList());

        service = new AdminCleanupService(
            competitionRepository,
            competitionProblemRepository,
            problemRepository,
            submissionRepository,
            tagRepository,
            tagCollectionTagRepository,
            userRepository,
            adminAuditLogRepository,
            problemService,
            adminAuditService,
            applicationProperties
        );
    }

    @After
    public void tearDown() {
        FileUtils.deleteQuietly(tempWorkDir.toFile());
    }

    @Test
    public void testBuildReport_DetectsAllSevenCleanupCategories() throws Exception {
        Competition root1 = comp(1L, "Catalog", null);
        Competition playground2 = comp(2L, "Playground", null);
        Competition eti = comp(10L, "ETI", root1);
        Competition emptyLeaf = comp(11L, "Empty 2026", eti);
        Competition pgDraft = comp(20L, "Draft Contest", playground2);
        Competition detachedRoot = comp(30L, "Lost Folder", null);
        Competition detachedChild = comp(31L, "Lost Child", detachedRoot);
        Competition cycleA = comp(40L, "Cycle A", null);
        Competition cycleB = comp(41L, "Cycle B", cycleA);
        cycleA.setParent(cycleB);

        Problem goodProb = prob(100L, "Good", 1);
        Problem brokenProb = prob(101L, " ", 0); // blank title + v0 + missing package
        Problem unattachedNoCp = prob(102L, "Orphan 1", 1);
        Problem unattachedNullComp = prob(103L, "Orphan 2", 1);
        Problem pgProb = prob(104L, "PG Task", 1);

        CompetitionProblem cpGood = cp(1000L, eti, goodProb);
        CompetitionProblem cpBroken = cp(1001L, eti, brokenProb);
        CompetitionProblem cpDetached = cp(1002L, null, unattachedNullComp);
        CompetitionProblem cpPg = cp(1003L, pgDraft, pgProb);

        // Disk state: goodProb has problem.zip, orphan dir 999 has no DB problem
        Path problemsRoot = Files.createDirectories(tempWorkDir.resolve("problems"));
        Path goodDir = Files.createDirectories(problemsRoot.resolve("100"));
        Files.write(goodDir.resolve("problem.zip"), "zip".getBytes(StandardCharsets.UTF_8));
        Path orphanDir = Files.createDirectories(problemsRoot.resolve("999"));
        Files.write(orphanDir.resolve("problem.zip"), "orphan-bytes".getBytes(StandardCharsets.UTF_8));

        Tag unusedTag = new Tag().title("unused-draft").visible(false);
        unusedTag.setId(50L);

        when(competitionRepository.findAll()).thenReturn(Arrays.asList(
            root1, playground2, eti, emptyLeaf, pgDraft, detachedRoot, detachedChild, cycleA, cycleB
        ));
        when(competitionProblemRepository.findAll()).thenReturn(Arrays.asList(cpGood, cpBroken, cpDetached, cpPg));
        when(problemRepository.findAll()).thenReturn(Arrays.asList(goodProb, brokenProb, unattachedNoCp, unattachedNullComp, pgProb));
        when(submissionRepository.summarizeSubmissionsByProblem(anyCollection())).thenReturn(Collections.singletonList(
            new Object[] { 103L, 2L, 1L, ZonedDateTime.now() }
        ));
        when(tagRepository.findUnusedHiddenTags()).thenReturn(Collections.singletonList(unusedTag));
        when(submissionRepository.findBadSubmissionSummaries()).thenReturn(Collections.singletonList(
            new Object[] { 777L, ZonedDateTime.now(), "alice", "Good" }
        ));

        CleanupReport report = service.buildReport();

        assertThat(report.unattachedProblems).extracting(p -> p.id).containsExactly(103L, 102L);
        assertThat(report.unattachedProblems.get(0).canDelete).isFalse(); // 103 has user submission
        assertThat(report.unattachedProblems.get(1).canDelete).isTrue();

        assertThat(report.brokenProblems).hasSize(1);
        assertThat(report.brokenProblems.get(0).id).isEqualTo(101L);
        assertThat(report.brokenProblems.get(0).reasons).contains("Blank title", "Not submitable", "Missing package");
        assertThat(report.brokenProblems.get(0).competitionPath).isEqualTo("ETI");

        assertThat(report.emptyLeafCompetitions).hasSize(1);
        assertThat(report.emptyLeafCompetitions.get(0).id).isEqualTo(11L);
        assertThat(report.emptyLeafCompetitions.get(0).path).isEqualTo("ETI / Empty 2026");

        assertThat(report.detachedCompetitionTrees).hasSize(3); // detachedRoot, cycle, pgDraft
        assertThat(report.detachedCompetitionTrees.stream().filter(t -> t.id.equals(20L)).findFirst().get())
            .satisfies(t -> {
                assertThat(t.playground).isTrue();
                assertThat(t.problemCount).isEqualTo(1);
                assertThat(t.canDelete).isFalse();
            });
        assertThat(report.detachedCompetitionTrees.stream().filter(t -> t.id.equals(30L)).findFirst().get())
            .satisfies(t -> {
                assertThat(t.playground).isFalse();
                assertThat(t.descendantCount).isEqualTo(1);
                assertThat(t.canDelete).isTrue();
            });

        assertThat(report.unusedHiddenTags).extracting(t -> t.title).containsExactly("unused-draft");
        assertThat(report.orphanProblemDirs).hasSize(1);
        assertThat(report.orphanProblemDirs.get(0).problemId).isEqualTo(999L);
        assertThat(report.orphanProblemDirs.get(0).sizeBytes).isGreaterThan(0L);
        assertThat(report.badSubmissions).extracting(s -> s.id).containsExactly(777L);
    }

    @Test
    public void testDeleteCompetition_RejectsProtectedOrNonEmptyAndDeletesEmptySubtreeBottomUp() {
        assertThatThrownBy(() -> service.deleteCompetition(1L)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> service.deleteCompetition(2L)).isInstanceOf(IllegalArgumentException.class);

        Competition parent = comp(30L, "Old Folder", null);
        Competition child = comp(31L, "Old Child", parent);
        when(competitionRepository.findById(30L)).thenReturn(Optional.of(parent));
        when(competitionRepository.findByParent(parent)).thenReturn(Collections.singletonList(child));
        when(competitionRepository.findByParent(child)).thenReturn(Collections.emptyList());

        // Non-empty subtree must be rejected
        when(competitionProblemRepository.findByCompetitionIn(any())).thenReturn(Collections.singletonList(new CompetitionProblem()));
        assertThatThrownBy(() -> service.deleteCompetition(30L)).isInstanceOf(IllegalStateException.class);
        verify(competitionRepository, never()).deleteById(any());

        // Empty subtree deletes cleanly after clearing Problem.competition FK
        Problem linkedProb = prob(500L, "Linked", 1);
        linkedProb.setCompetition(child);
        when(competitionProblemRepository.findByCompetitionIn(any())).thenReturn(Collections.emptyList());
        when(problemRepository.findByCompetitionId(30L)).thenReturn(Collections.emptyList());
        when(problemRepository.findByCompetitionId(31L)).thenReturn(Collections.singletonList(linkedProb));

        service.deleteCompetition(30L);

        assertThat(linkedProb.getCompetition()).isNull();
        verify(competitionRepository).deleteById(31L);
        verify(competitionRepository).deleteById(30L);
    }

    @Test
    public void testBulkDeleteUnusedHiddenTagsAndOrphanDirs_ReverifiesSafety() throws Exception {
        Tag deletable = new Tag().title("old-tag").visible(false);
        deletable.setId(50L);
        when(tagRepository.findUnusedHiddenTags()).thenReturn(Collections.singletonList(deletable));

        BulkDeleteResult tagRes = service.bulkDeleteUnusedHiddenTags(Arrays.asList(50L, 50L, 99L));
        assertThat(tagRes.deletedCount).isEqualTo(1);
        assertThat(tagRes.skippedCount).isEqualTo(1);
        verify(tagCollectionTagRepository).deleteByTagId(50L);
        verify(tagRepository).deleteById(50L);
        verify(tagRepository, never()).deleteById(99L);

        Path problemsRoot = Files.createDirectories(tempWorkDir.resolve("problems"));
        Path orphanDir = Files.createDirectories(problemsRoot.resolve("888"));
        Files.write(orphanDir.resolve("problem.zip"), "x".getBytes(StandardCharsets.UTF_8));
        Path existingDir = Files.createDirectories(problemsRoot.resolve("777"));
        when(problemRepository.existsById(888L)).thenReturn(false);
        when(problemRepository.existsById(777L)).thenReturn(true);

        BulkDeleteResult dirRes = service.bulkDeleteOrphanProblemDirs(Arrays.asList(888L, 777L));
        assertThat(dirRes.deletedCount).isEqualTo(1);
        assertThat(dirRes.skippedCount).isEqualTo(1);
        assertThat(Files.exists(orphanDir)).isFalse();
        assertThat(Files.exists(existingDir)).isTrue();
    }

    private static Competition comp(Long id, String label, Competition parent) {
        Competition c = new Competition();
        c.setId(id);
        c.setLabel(label);
        c.setParent(parent);
        return c;
    }

    private static Problem prob(Long id, String title, Integer version) {
        Problem p = new Problem();
        p.setId(id);
        p.setTitle(title);
        p.setVersion(version);
        return p;
    }

    private static CompetitionProblem cp(Long id, Competition comp, Problem prob) {
        CompetitionProblem cp = new CompetitionProblem();
        cp.setId(id);
        cp.setCompetition(comp);
        cp.setProblem(prob);
        return cp;
    }
}
