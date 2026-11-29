package com.olimpiici.arena.grader;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

import org.pesho.grader.SubmissionScore;
import org.pesho.grader.step.StepResult;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.cache.CacheManager;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.olimpiici.arena.config.ApplicationProperties;
import com.olimpiici.arena.service.CompetitionProblemService;
import com.olimpiici.arena.service.CompetitionService;
import com.olimpiici.arena.service.SubmissionService;
import com.olimpiici.arena.service.UserService;
import com.olimpiici.arena.service.dto.SubmissionDTO;

import io.jsonwebtoken.io.IOException;

@Component
public class GraderTask {

    private final Logger log = LoggerFactory.getLogger(GraderTask.class);


	private ObjectMapper mapper = new ObjectMapper();
	private final Map<Long, Optional<Integer>> initialPointsBeforeGrade = new ConcurrentHashMap<>();

	@Autowired
    private SubmissionService submissionService;

    @Autowired
    private CompetitionProblemService competitionProblemService;

    @Autowired
    public WorkerPool workerPool;

    @Autowired
    private ApplicationProperties applicationProperties;

    @Autowired(required = false)
    private CacheManager cacheManager;

	@Scheduled(fixedDelay = 3000)
	public void scheduledGradeTask() throws IOException {
		if (!applicationProperties.isAutoGradeEnabled()) return;
		gradeTask();
	}

	public void gradeTask() throws IOException {
		List<SubmissionDTO> submissions = new ArrayList<>();
		submissions.addAll(submissionService.findSubmissionByVerdict("judging"));
		submissions.addAll(submissionService.findSubmissionByVerdict("waiting"));

		if (submissions.isEmpty()) return;

		if (!workerPool.isAlive()) {
			log.error("Worker pool is not alive.");
			return;
		}

		submissions.forEach(s -> grade(s));
	}

	private void grade(SubmissionDTO submission) {
		log.debug("grading submission with id: " + submission.getId());

		long submissionId = submission.getId();
		initialPointsBeforeGrade.put(submissionId, Optional.ofNullable(submission.getPoints()));

		submission.setVerdict("judging");
		submissionService.save(submission);

		long problemId = competitionProblemService.findOne(submission.getCompetitionProblemId()).get().getProblemId();

		SubmissionScore score = new SubmissionScore();
		try {
			boolean isAuthor = submission.getUserId() == 4;
			score = workerPool.getOne().grade(problemId, submissionId, this, isAuthor);
		} catch (Exception e) {
			log.error("scoring failed for submission: " + submissionId, e);
			score.addFinalScore(0, true);
		} finally {
			try {
				updateScore(submissionId, score);
			} finally {
				initialPointsBeforeGrade.remove(submissionId);
			}
		}
	}

	public void updateScore(long submissionId, SubmissionScore score) {
		String verdict = "";
		String details = "";
		int points = 0;
		double time = 0;
		try {
			details = mapper.writeValueAsString(score);
			points = (int) (score.getScore()+0.5);
			List<StepResult> testResults = score.getTestResults();
			StepResult compileResult = score.getCompileResult();
			java.util.LinkedHashMap<String, StepResult> scoreSteps = score.getScoreSteps();

			StepResult[] values;
			boolean skipFirst = false;
			if (testResults != null && !testResults.isEmpty()) {
				// New format: test results are in a separate list
				values = testResults.toArray(new StepResult[0]);
				skipFirst = false;
			} else if (scoreSteps != null && !scoreSteps.isEmpty()) {
				// Legacy format: everything is in scoreSteps map
				values = scoreSteps.values().toArray(new StepResult[0]);
				// In legacy format, the first element is usually the compile result
				skipFirst = values.length > 1;
			} else if (compileResult != null) {
				// New format: only compile result is present (e.g. Compile Error)
				values = new StepResult[] { compileResult };
				skipFirst = false;
			} else {
				values = new StepResult[0];
			}

			if (values.length > (skipFirst ? 1 : 0)) {
				int start = skipFirst ? 1 : 0;
				for (int i = start; i < values.length; i++) {
					StepResult step = values[i];
					if (i != start)
						verdict += ",";
					verdict += step.getVerdict();
					if (step.getTime() != null) {
						time = Math.max(time, step.getTime());
					}
				}
			} else if (values.length == 1 && !skipFirst){
				verdict = values[0].getVerdict().toString();
                if (!verdict.equals("OK")) {
				    log.debug("Submission <{}> failed with {}", submissionId, values[0].getReason());
                }
			}
		} catch (Exception e) {
			log.error("scoring failed for submission: " + submissionId, e);
			verdict = "system error";
		} finally {
			verdict = verdict.substring(0, Math.min(verdict.length(), 500));
			Optional<SubmissionDTO> maybeSubmission = submissionService.findOne(submissionId);
			if (!maybeSubmission.isPresent()) return;

			SubmissionDTO submission = maybeSubmission.get();
			Optional<Integer> trackedInitial = initialPointsBeforeGrade.get(submissionId);
			Integer previousPoints = trackedInitial != null
					? trackedInitial.orElse(null)
					: submission.getPoints();

			submission.setDetails(details);
			submission.setPoints(points);
			if (score.isFinished()) submission.setVerdict(verdict);
			else submission.setVerdict("judging");
			submission.setTimeInMillis((int) (1000*time+0.5));

			try {
				submissionService.save(submission);
				if (score.isFinished()) {
					evictCachesIfScoreChanged(submission, previousPoints, points);
				}
			} catch (Exception e) {
				submission.setVerdict("error");
				submission.setPoints(0);
				submission.setDetails("");
				log.error("cannot judge submission: " + submission.getId(), e);
				submissionService.save(submission);
				evictCachesIfScoreChanged(submission, previousPoints, 0);
			}
		}

	}

	private void evictCachesIfScoreChanged(SubmissionDTO submission, Integer previousPoints, int newPoints) {
		if (!hasUserBestScoreChanged(submission, previousPoints, newPoints)) {
			return;
		}
		Long userId = submission.getUserId();
		CompetitionService.evictUserCompetitionPointsCache(cacheManager, userId);
		if (userId == null || (userId != UserService.AUTHOR_ID && userId != UserService.PESHO_ORGOV_ID)) {
			CompetitionService.evictStandingsCache(cacheManager);
		}
	}

	private boolean hasUserBestScoreChanged(SubmissionDTO submission, Integer previousPoints, int newPoints) {
		if (previousPoints != null) {
			// Rejudge: standings/progress can change only if the submission's score changed.
			return previousPoints.intValue() != newPoints;
		}
		if (newPoints <= 0) {
			return false;
		}
		int otherMax = submissionService.findMaxPointsForOtherSubmissions(
				submission.getUserId(), submission.getCompetitionProblemId(), submission.getId());
		return newPoints > otherMax;
	}

}
