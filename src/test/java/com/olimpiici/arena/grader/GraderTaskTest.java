package com.olimpiici.arena.grader;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.Optional;

import org.junit.Before;
import org.junit.Test;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;
import org.pesho.grader.SubmissionScore;
import org.pesho.grader.step.StepResult;
import org.pesho.grader.step.Verdict;
import org.springframework.cache.Cache;
import org.springframework.cache.concurrent.ConcurrentMapCacheManager;
import org.springframework.test.util.ReflectionTestUtils;

import com.olimpiici.arena.service.CompetitionService;
import com.olimpiici.arena.service.SubmissionService;
import com.olimpiici.arena.service.UserService;
import com.olimpiici.arena.service.dto.SubmissionDTO;

public class GraderTaskTest {

    @Mock
    private SubmissionService submissionService;

    @InjectMocks
    private GraderTask graderTask;

    @Before
    public void setup() {
        MockitoAnnotations.initMocks(this);
    }

    @Test
    public void testUpdateScoreWithNullScoreSteps() {
        long submissionId = 1L;
        SubmissionScore score = new SubmissionScore();
        score.addFinalScore(10.0, true);

        StepResult compileResult = new StepResult(Verdict.OK);
        score.setCompileResult(compileResult);

        StepResult testResult = new StepResult(Verdict.OK);
        testResult.setTime(0.1);
        score.addTestResult(1, testResult);

        SubmissionDTO submissionDTO = new SubmissionDTO();
        submissionDTO.setId(submissionId);
        when(submissionService.findOne(anyLong())).thenReturn(Optional.of(submissionDTO));

        graderTask.updateScore(submissionId, score);

        verify(submissionService).save(submissionDTO);
        assertThat(submissionDTO.getVerdict()).isEqualTo("OK");
    }

    @Test
    public void testUpdateScoreWithCompileError() {
        long submissionId = 1L;
        SubmissionScore score = new SubmissionScore();
        score.addFinalScore(0.0, true);

        StepResult compileResult = new StepResult(Verdict.CE, "Compile error");
        score.setCompileResult(compileResult);

        SubmissionDTO submissionDTO = new SubmissionDTO();
        submissionDTO.setId(submissionId);
        when(submissionService.findOne(anyLong())).thenReturn(Optional.of(submissionDTO));

        graderTask.updateScore(submissionId, score);

        verify(submissionService).save(submissionDTO);
        assertThat(submissionDTO.getVerdict()).isEqualTo("CE");
    }

    @Test
    public void testUpdateScoreWithLegacyFormat() throws Exception {
        long submissionId = 1L;
        SubmissionScore score = new SubmissionScore();
        score.addFinalScore(10.0, true);

        java.util.LinkedHashMap<String, StepResult> scoreSteps = new java.util.LinkedHashMap<>();
        scoreSteps.put("Compile", new StepResult(Verdict.OK));
        StepResult testResult = new StepResult(Verdict.OK);
        testResult.setTime(0.2);
        scoreSteps.put("Test1", testResult);

        java.lang.reflect.Field field = SubmissionScore.class.getDeclaredField("scoreSteps");
        field.setAccessible(true);
        field.set(score, scoreSteps);

        SubmissionDTO submissionDTO = new SubmissionDTO();
        submissionDTO.setId(submissionId);
        when(submissionService.findOne(anyLong())).thenReturn(Optional.of(submissionDTO));

        graderTask.updateScore(submissionId, score);

        verify(submissionService).save(submissionDTO);
        assertThat(submissionDTO.getVerdict()).isEqualTo("OK");
    }

    @Test
    public void testUpdateScore_TruncatesLongVerdict() {
        long submissionId = 1L;
        SubmissionScore score = new SubmissionScore();
        score.addFinalScore(10.0, true);

        for (int i = 1; i <= 200; i++) {
            score.addTestResult(i, new StepResult(Verdict.WAITING));
        }

        SubmissionDTO submissionDTO = new SubmissionDTO();
        submissionDTO.setId(submissionId);
        when(submissionService.findOne(anyLong())).thenReturn(Optional.of(submissionDTO));

        graderTask.updateScore(submissionId, score);

        assertThat(submissionDTO.getVerdict().length()).isLessThanOrEqualTo(500);
    }

    @Test
    public void testUpdateScore_CalculatesMaxTime() {
        long submissionId = 1L;
        SubmissionScore score = new SubmissionScore();
        score.addFinalScore(10.0, true);

        StepResult r1 = new StepResult(Verdict.OK);
        r1.setTime(0.1);
        score.addTestResult(1, r1);

        StepResult r2 = new StepResult(Verdict.OK);
        r2.setTime(0.5);
        score.addTestResult(2, r2);

        StepResult r3 = new StepResult(Verdict.OK);
        r3.setTime(0.3);
        score.addTestResult(3, r3);

        SubmissionDTO submissionDTO = new SubmissionDTO();
        submissionDTO.setId(submissionId);
        when(submissionService.findOne(anyLong())).thenReturn(Optional.of(submissionDTO));

        graderTask.updateScore(submissionId, score);

        assertThat(submissionDTO.getTimeInMillis()).isEqualTo(500);
    }

    @Test
    public void testUpdateScore_UnfinishedScore() {
        long submissionId = 1L;
        SubmissionScore score = new SubmissionScore();
        score.addFinalScore(10.0, false); // finished = false

        StepResult r1 = new StepResult(Verdict.OK);
        score.addTestResult(1, r1);

        SubmissionDTO submissionDTO = new SubmissionDTO();
        submissionDTO.setId(submissionId);
        when(submissionService.findOne(anyLong())).thenReturn(Optional.of(submissionDTO));

        graderTask.updateScore(submissionId, score);

        assertThat(submissionDTO.getVerdict()).isEqualTo("judging");
    }

    @Test
    public void testUpdateScore_HandlesPersistenceFailure() {
        long submissionId = 1L;
        SubmissionScore score = new SubmissionScore();
        score.addFinalScore(10.0, true);

        SubmissionDTO submissionDTO = new SubmissionDTO();
        submissionDTO.setId(submissionId);
        when(submissionService.findOne(anyLong())).thenReturn(Optional.of(submissionDTO));

        // Throw exception on first call to save
        when(submissionService.save(any(SubmissionDTO.class)))
            .thenThrow(new RuntimeException("DB error"))
            .thenReturn(submissionDTO);

        graderTask.updateScore(submissionId, score);

        // Should be called twice: once for the actual update, once for the "error" verdict
        verify(submissionService, times(2)).save(any(SubmissionDTO.class));
        assertThat(submissionDTO.getVerdict()).isEqualTo("error");
        assertThat(submissionDTO.getPoints()).isEqualTo(0);
        assertThat(submissionDTO.getDetails()).isEqualTo("");
    }

    @Test
    public void testUpdateScore_EvictsStandingsCacheOnlyWhenFinished() {
        ConcurrentMapCacheManager cacheManager =
            new ConcurrentMapCacheManager(CompetitionService.STANDINGS_CACHE);
        ReflectionTestUtils.setField(graderTask, "cacheManager", cacheManager);
        Cache cache = cacheManager.getCache(CompetitionService.STANDINGS_CACHE);
        cache.put("key", "value");

        SubmissionDTO submissionDTO = new SubmissionDTO();
        submissionDTO.setId(1L);
        when(submissionService.findOne(anyLong())).thenReturn(Optional.of(submissionDTO));

        // Intermediate (not finished) update should NOT evict standings cache
        SubmissionScore inProgress = new SubmissionScore();
        inProgress.addFinalScore(50.0, false);
        graderTask.updateScore(1L, inProgress);
        assertThat(cache.get("key")).isNotNull();

        // Finished update MUST evict standings cache
        SubmissionScore finished = new SubmissionScore();
        finished.addFinalScore(100.0, true);
        graderTask.updateScore(1L, finished);
        assertThat(cache.get("key")).isNull();
    }

    @Test
    public void testUpdateScore_EvictsOnlyOnImprovementOrScoreChangingRejudge() {
        ConcurrentMapCacheManager cacheManager = new ConcurrentMapCacheManager(
            CompetitionService.STANDINGS_CACHE,
            CompetitionService.USER_COMPETITION_POINTS_CACHE);
        ReflectionTestUtils.setField(graderTask, "cacheManager", cacheManager);
        Cache cache = cacheManager.getCache(CompetitionService.STANDINGS_CACHE);
        Cache userCache = cacheManager.getCache(CompetitionService.USER_COMPETITION_POINTS_CACHE);
        userCache.put(42L, "user42-progress");
        userCache.put(99L, "user99-progress");

        // 1. Fresh 0-point submission: skips DB query and does NOT evict
        SubmissionDTO zeroSub = new SubmissionDTO();
        zeroSub.setId(10L);
        zeroSub.setUserId(42L);
        zeroSub.setCompetitionProblemId(5L);
        when(submissionService.findOne(10L)).thenReturn(Optional.of(zeroSub));
        cache.put("k", "v");
        SubmissionScore zeroScore = new SubmissionScore();
        zeroScore.addFinalScore(0.0, true);
        graderTask.updateScore(10L, zeroScore);
        assertThat(cache.get("k")).isNotNull();
        assertThat(userCache.get(42L)).isNotNull();
        verify(submissionService, never()).findMaxPointsForOtherSubmissions(42L, 5L, 10L);

        // 2. Fresh non-improving submission (60 <= 80): does NOT evict
        SubmissionDTO nonImproving = new SubmissionDTO();
        nonImproving.setId(11L);
        nonImproving.setUserId(42L);
        nonImproving.setCompetitionProblemId(5L);
        when(submissionService.findOne(11L)).thenReturn(Optional.of(nonImproving));
        when(submissionService.findMaxPointsForOtherSubmissions(42L, 5L, 11L)).thenReturn(80);
        SubmissionScore score60 = new SubmissionScore();
        score60.addFinalScore(60.0, true);
        graderTask.updateScore(11L, score60);
        assertThat(cache.get("k")).isNotNull();
        assertThat(userCache.get(42L)).isNotNull();

        // 3. Fresh improving submission (100 > 80): EVICTS standings + user 42 only (not user 99)
        SubmissionDTO improving = new SubmissionDTO();
        improving.setId(12L);
        improving.setUserId(42L);
        improving.setCompetitionProblemId(5L);
        when(submissionService.findOne(12L)).thenReturn(Optional.of(improving));
        when(submissionService.findMaxPointsForOtherSubmissions(42L, 5L, 12L)).thenReturn(80);
        SubmissionScore score100 = new SubmissionScore();
        score100.addFinalScore(100.0, true);
        graderTask.updateScore(12L, score100);
        assertThat(cache.get("k")).isNull();
        assertThat(userCache.get(42L)).isNull();
        assertThat(userCache.get(99L)).isNotNull();

        // 4. Excluded author user (4) with 100 pts: does NOT evict
        SubmissionDTO authorSub = new SubmissionDTO();
        authorSub.setId(13L);
        authorSub.setUserId((long) UserService.AUTHOR_ID);
        authorSub.setCompetitionProblemId(5L);
        when(submissionService.findOne(13L)).thenReturn(Optional.of(authorSub));
        cache.put("k", "v");
        graderTask.updateScore(13L, score100);
        assertThat(cache.get("k")).isNotNull();

        // 5. Rejudge with unchanged score (100 -> 100): does NOT evict
        SubmissionDTO rejudgeSame = new SubmissionDTO();
        rejudgeSame.setId(14L);
        rejudgeSame.setUserId(42L);
        rejudgeSame.setCompetitionProblemId(5L);
        rejudgeSame.setPoints(100);
        when(submissionService.findOne(14L)).thenReturn(Optional.of(rejudgeSame));
        graderTask.updateScore(14L, score100);
        assertThat(cache.get("k")).isNotNull();

        // 6. Rejudge with lowered score (100 -> 60): EVICTS
        SubmissionDTO rejudgeDrop = new SubmissionDTO();
        rejudgeDrop.setId(15L);
        rejudgeDrop.setUserId(42L);
        rejudgeDrop.setCompetitionProblemId(5L);
        rejudgeDrop.setPoints(100);
        when(submissionService.findOne(15L)).thenReturn(Optional.of(rejudgeDrop));
        graderTask.updateScore(15L, score60);
        assertThat(cache.get("k")).isNull();
    }
}
