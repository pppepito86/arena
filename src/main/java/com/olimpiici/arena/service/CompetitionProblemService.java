package com.olimpiici.arena.service;

import java.io.File;
import java.io.IOException;
import java.nio.file.Paths;
import java.util.List;
import java.util.Optional;
import java.util.stream.Collectors;

import org.apache.commons.io.FileUtils;
import org.apache.commons.io.FilenameUtils;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.cache.CacheManager;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.olimpiici.arena.config.ApplicationProperties;
import com.olimpiici.arena.domain.CompetitionProblem;
import com.olimpiici.arena.domain.Problem;
import com.olimpiici.arena.grader.WorkerPool;
import com.olimpiici.arena.repository.CompetitionProblemRepository;
import com.olimpiici.arena.service.dto.CompetitionProblemDTO;
import com.olimpiici.arena.service.dto.ProblemDTO;
import com.olimpiici.arena.service.dto.SubmissionDTO;
import com.olimpiici.arena.service.mapper.CompetitionProblemMapper;

/**
 * Service for managing CompetitionProblem.
 */
@Service
@Transactional
public class CompetitionProblemService {

    private final Logger log = LoggerFactory.getLogger(CompetitionProblemService.class);

    @Autowired
    private ApplicationProperties applicationProperties;

    @Autowired
    private WorkerPool workerPool;

    @Autowired
    private AdminAuditService adminAuditService;

    @Autowired(required = false)
    private CacheManager cacheManager;

    private final CompetitionProblemRepository competitionProblemRepository;
    private final CompetitionProblemMapper competitionProblemMapper;
    private final SubmissionService submissionService;
    private final ProblemService problemService;


    public CompetitionProblemService(CompetitionProblemRepository competitionProblemRepository,
    			CompetitionProblemMapper competitionProblemMapper,
    			SubmissionService submissionService,
        		ProblemService problemService) {
        this.competitionProblemRepository = competitionProblemRepository;
        this.competitionProblemMapper = competitionProblemMapper;
        this.submissionService = submissionService;
        this.problemService = problemService;
    }

    /**
     * Save a competitionProblem.
     *
     * @param competitionProblemDTO the entity to save
     * @return the persisted entity
     */

    public CompetitionProblemDTO save(CompetitionProblemDTO competitionProblemDTO) {
        log.debug("Request to save CompetitionProblem : {}", competitionProblemDTO);

        CompetitionProblem competitionProblem = competitionProblemMapper.toEntity(competitionProblemDTO);
        competitionProblem = competitionProblemRepository.save(competitionProblem);
        CompetitionService.evictCompetitionTreeCache(cacheManager);
        return competitionProblemMapper.toDto(competitionProblem);
    }

    /**
     * Get all the competitionProblems.
     *
     * @param pageable the pagination information
     * @return the list of entities
     */

    @Transactional(readOnly = true)
    public Page<CompetitionProblemDTO> findAll(Pageable pageable) {
        log.debug("Request to get all CompetitionProblems");
        return competitionProblemRepository.findAll(pageable)
            .map(competitionProblemMapper::toDto);
    }


    /**
     * Get one competitionProblem by id.
     *
     * @param id the id of the entity
     * @return the entity
     */

    @Transactional(readOnly = true)
    public Optional<CompetitionProblemDTO> findOne(Long id) {
        log.debug("Request to get CompetitionProblem : {}", id);
        Optional<CompetitionProblem> compProblem = competitionProblemRepository.findById(id);
        if (!compProblem.isPresent()) return Optional.empty();

        Problem problem = compProblem.get().getProblem();
        CompetitionProblemDTO dto = competitionProblemMapper.toDto(compProblem.get());
        dto.setTitle(problem.getTitle());
        return Optional.of(dto);
    }

    /**
     * Delete the competitionProblem by id.
     *
     * @param id the id of the entity
     */

    public void delete(Long id) {
        log.debug("Request to delete CompetitionProblem : {}", id);
        competitionProblemRepository.deleteById(id);
        CompetitionService.evictCompetitionTreeCache(cacheManager);
    }


    public List<CompetitionProblemDTO> findAllByProblem(Long problemId) {
        List<CompetitionProblem> competitionProblems = competitionProblemRepository.findByProblemId(problemId);
        return competitionProblems.stream()
            .map(competitionProblemMapper::toDto)
            .collect(Collectors.toList());
    }

	public boolean submitAuthorsIfNeeded(Long id) throws IOException {
    	CompetitionProblemDTO competitionProblemDTO = findOne(id).get();


    	Long problemId = competitionProblemDTO.getProblemId();
		Optional<File> maybeAuthor = problemService
    			.getAuthorSolution(applicationProperties.getWorkDir(), problemId);
    	if (!maybeAuthor.isPresent()) {
    		log.error("No author solution for problem " + competitionProblemDTO.getTitle() + "(" + problemId + ")");
    		return false;
    	}
    	File author = maybeAuthor.get();

    	SubmissionDTO submission = new SubmissionDTO();
    	submission.setCompetitionProblemId(id);
    	submission.setUserId(4L);

        String extension = FilenameUtils.getExtension(author.getName()).toLowerCase();
    	for (int i = 0; i < 3; i++) {
    		SubmissionDTO s = submissionService.save(submission);
    		File submissionFile = Paths.get(applicationProperties.getWorkDir(), "submissions", ""+s.getId(), "solution." + extension).toFile();
    		FileUtils.copyFile(author, submissionFile);
    		s.setVerdict("waiting");
    		submissionService.save(s);
    	}
    	return true;
	}

	public void autoSetTimeLimits() throws Exception {
	       PageRequest page = PageRequest.of(0, 10000);
	       List<ProblemDTO> problems = problemService.findAll(page).getContent();
	       log.debug("Setting time limit for " + problems.size() + " problems");
	       for (ProblemDTO problem : problems) {
	           autoSetTimeLimits(problem.getId());
	       }
	    }

	public void autoSetTimeLimits(Long compProblemId) throws Exception {
		long problemId = findOne(compProblemId).get().getProblemId();
		log.debug("Setting automatic time limit for competition problem {} problem {}",
        		compProblemId, problemId);

        PageRequest page = PageRequest.of(0, 10000);
        List<SubmissionDTO> submissions = submissionService
            .findSubmissionsByCompetitionProblem(compProblemId, page)
            .getContent();


        final int numSolutions = 3;

        boolean hasEnoughGoodSubmitions = submissions
                            .stream()
                            .filter(s -> s.getUserId() == UserService.AUTHOR_ID && s.getPoints() != null && s.getPoints() == 100)
                            .count() >= numSolutions;

        if (hasEnoughGoodSubmitions) {
            List<Integer> times = submissions.stream()
                    .filter(s -> s.getUserId() == UserService.AUTHOR_ID && s.getPoints() != null && s.getPoints() == 100)
                    .limit(numSolutions)
                    .map(s -> s.getTimeInMillis())
                    .collect(Collectors.toList());

            int max = times.stream().mapToInt(t -> t).max().getAsInt();

            int timeLimitMs = 100 * ((max*15/10)/100+1);

            log.info("limit for problem<" + problemId + "> with times " +
                    times + " will be " + timeLimitMs + "ms");

            // An admin triggered this through /competition-problems/{id}/times,
            // so the derived limit belongs in the audit log like a manual edit.
            // Reading the old limit is only needed for that entry, so a broken
            // problem package must not stop the limit from being set.
            ProblemDTO problemBefore = null;
            try {
                problemBefore = problemService.findOne(problemId)
                        .map(dto -> problemService.setLimitsToDto(dto))
                        .orElse(null);
            } catch (Exception e) {
                log.warn("Cannot read limits of problem " + problemId + " for the audit log", e);
            }

            problemService.updateTimeLimit(problemId, timeLimitMs);

            if (problemBefore != null) {
                adminAuditService.logIfChanged("problem.limits.auto_set",
                        AdminAuditService.ENTITY_PROBLEM, problemId, problemBefore.getTitle(),
                        AdminAuditService.changes(AdminAuditService.change(
                                "time", problemBefore.getTime(), timeLimitMs)));
            }

            workerPool.deleteProblem(problemId);
        } else {
            log.info("can't find " + numSolutions + " good solutions for problemId = " + problemId);
        }
	}
}
