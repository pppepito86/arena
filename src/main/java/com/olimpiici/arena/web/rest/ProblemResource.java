package com.olimpiici.arena.web.rest;

import java.io.IOException;
import java.net.URI;
import java.net.URISyntaxException;
import java.util.Collections;
import java.util.List;
import java.util.Optional;
import java.util.stream.Collectors;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import com.codahale.metrics.annotation.Timed;
import com.olimpiici.arena.config.ApplicationProperties;
import com.olimpiici.arena.grader.WorkerPool;
import com.olimpiici.arena.security.AuthoritiesConstants;
import com.olimpiici.arena.service.AdminAuditService;
import com.olimpiici.arena.service.CompetitionProblemService;
import com.olimpiici.arena.service.ProblemService;
import com.olimpiici.arena.service.dto.FieldChange;
import com.olimpiici.arena.service.dto.ProblemDTO;
import com.olimpiici.arena.service.dto.ProblemPackageInfoDTO;
import com.olimpiici.arena.service.dto.TagDTO;
import com.olimpiici.arena.web.rest.errors.BadRequestAlertException;
import com.olimpiici.arena.web.rest.util.HeaderUtil;
import com.olimpiici.arena.web.rest.util.PaginationUtil;

import io.github.jhipster.web.util.ResponseUtil;

/**
 * REST controller for managing Problem.
 */
@RestController
@RequestMapping("/api")
public class ProblemResource {

    private final Logger log = LoggerFactory.getLogger(ProblemResource.class);

    private static final String ENTITY_NAME = "problem";

    private static final int MAX_DISABLED_REASON_LENGTH = 1000;

    @Autowired
    private ApplicationProperties applicationProperties;

    @Autowired
    private WorkerPool workerPool;

    @Autowired
    private AdminAuditService adminAuditService;

    private final ProblemService problemService;

    private final CompetitionProblemService competitionProblemService;

    public ProblemResource(ProblemService problemService, CompetitionProblemService competitionProblemService) {
        this.problemService = problemService;
        this.competitionProblemService = competitionProblemService;
    }

    /**
     * POST  /problems : Create a new problem.
     *
     * @param problemDTO the problemDTO to create
     * @return the ResponseEntity with status 201 (Created) and with
     * 	body the new problemDTO, or with status 400 (Bad Request) if
     * 	the problem has already an ID.
     * @throws URISyntaxException if the Location URI syntax is incorrect
     */
    @PostMapping("/problems")
    @Timed
    @PreAuthorize("hasRole(\"" + AuthoritiesConstants.ADMIN + "\")")
    public ResponseEntity<ProblemDTO> createProblem(
    		@RequestBody ProblemDTO problemDTO) throws URISyntaxException {
        log.debug("REST request to save Problem : {}", problemDTO);
        if (problemDTO.getId() != null) {
            throw new BadRequestAlertException("A new problem cannot already have an ID", ENTITY_NAME, "idexists");
        }
        normalizeAndValidateDisabledReason(problemDTO, false);
        ProblemDTO result = problemService.save(problemDTO);
        adminAuditService.log("problem.create", AdminAuditService.ENTITY_PROBLEM,
        		result.getId(), result.getTitle(),
        		AdminAuditService.changes(
        				AdminAuditService.change("disabledReason", null, result.getDisabledReason())));
        return ResponseEntity.created(new URI("/api/problems/" + result.getId()))
            .headers(HeaderUtil.createEntityCreationAlert(ENTITY_NAME, result.getId().toString()))
            .body(result);
    }

    /**
     * PUT  /problems : Updates an existing problem.
     *
     * @param problemDTO the problemDTO to update
     * @return the ResponseEntity with status 200 (OK) and with body the updated problemDTO,
     * or with status 400 (Bad Request) if the problemDTO is not valid,
     * or with status 500 (Internal Server Error) if the problemDTO couldn't be updated
     * @throws Exception
     */
    @PutMapping("/problems")
    @Timed
    @PreAuthorize("hasRole(\"" + AuthoritiesConstants.ADMIN + "\")")
    public ResponseEntity<ProblemDTO> updateProblem(@RequestBody ProblemDTO problemDTO) throws Exception {
        log.debug("REST request to update Problem : {}", problemDTO);
        Long problemId = problemDTO.getId();
		if (problemId == null) {
            throw new BadRequestAlertException("Invalid id", ENTITY_NAME, "idnull");
        }
        if (problemDTO.getMemory() != null && problemDTO.getMemory() <= 0) {
            throw new BadRequestAlertException("Memory limit must be positive", ENTITY_NAME, "memoryinvalid");
        }
        if (problemDTO.getTime() != null && problemDTO.getTime() <= 0) {
            throw new BadRequestAlertException("Time limit must be positive", ENTITY_NAME, "timeinvalid");
        }
        normalizeAndValidateDisabledReason(problemDTO, true);

        ProblemDTO before = findWithLimits(problemId);

        ProblemDTO result = problemService.save(problemDTO);
        problemService.updateLimits(problemId, problemDTO.getTime(), problemDTO.getMemory());
        auditProblemUpdate(before, problemDTO, result);
        return ResponseEntity.ok()
            .headers(HeaderUtil.createEntityUpdateAlert(ENTITY_NAME, problemId.toString()))
            .body(result);
    }


    /**
     * GET  /problems : get all the problems.
     *
     * @param pageable the pagination information
     * @return the ResponseEntity with status 200 (OK) and the list of problems in body
     */
    @GetMapping("/problems")
    @Timed
    public ResponseEntity<List<ProblemDTO>> getAllProblems(Pageable pageable) {
        log.debug("REST request to get a page of Problems");

        Page<ProblemDTO> page = problemService.findAll(pageable);
        for (ProblemDTO problemDTO : page) {
			problemDTO.allTags = problemService.findTags(problemDTO.getId());
		}
        HttpHeaders headers = PaginationUtil.generatePaginationHttpHeaders(page, "/api/problems");
        return ResponseEntity.ok().headers(headers).body(page.getContent());
    }

    /**
     * GET  /problems/:id : get the "id" problem.
     *
     * @param id the id of the problemDTO to retrieve
     * @return the ResponseEntity with status 200 (OK) and with body the problemDTO, or with status 404 (Not Found)
     */
    @GetMapping("/problems/{id}")
    @Timed
    public ResponseEntity<ProblemDTO> getProblem(@PathVariable Long id) {
        log.debug("REST request to get Problem : {}", id);
        Optional<ProblemDTO> problemDTO = problemService.findOne(id)
        		.map(dto -> problemService.setLimitsToDto(dto));
        return ResponseUtil.wrapOrNotFound(problemDTO);
    }

    @PostMapping("/problems/{id}/zip")
    @Timed
    @PreAuthorize("hasRole(\"" + AuthoritiesConstants.ADMIN + "\")")
    public ResponseEntity<ProblemPackageInfoDTO> updateZip(@PathVariable Long id, @RequestBody MultipartFile file)
    		throws Exception {
        log.debug("REST updating zip for: {} {}", id, file.getOriginalFilename());

        if (!problemService.exists(id)) {
            return ResponseEntity.notFound().build();
        }

        // A new package brings its own grade.properties, so the limits can
        // change without anyone editing them: snapshot them either side.
        ProblemDTO before = findWithLimits(id);

        problemService.replaceProblemZip(id, file.getInputStream());

        auditZipUpload(id, file, before, findWithLimits(id));

        workerPool.deleteProblem(id);

        competitionProblemService.findAllByProblem(id)
            .forEach(cp -> {
            try {
                competitionProblemService.submitAuthorsIfNeeded(cp.getId());
            } catch (IOException e) {
                log.error("Failed to submit author solutions for competition problem {}", cp.getId(), e);
            }
            });

        return ResponseEntity.ok(problemService.inspectPackage(id));
    }

    @GetMapping("/problems/{id}/package-info")
    @Timed
    @PreAuthorize("hasRole(\"" + AuthoritiesConstants.ADMIN + "\")")
    public ResponseEntity<ProblemPackageInfoDTO> getPackageInfo(@PathVariable Long id) throws IOException {
        log.debug("REST getting package info for problem: {}", id);
        if (!problemService.exists(id)) {
            return ResponseEntity.notFound().build();
        }
        return ResponseEntity.ok(problemService.inspectPackage(id));
    }

    @PostMapping("/problems/{id}/tags")
    @Timed
    @PreAuthorize("hasRole(\"" + AuthoritiesConstants.ADMIN + "\")")
    public ResponseEntity<?> updateTags(@PathVariable Long id, @RequestBody List<TagDTO> tags)
    		throws URISyntaxException {
        log.debug("REST updating tags for: {} {}", id, tags);
        List<TagDTO> oldTags = problemService.findTags(id);
        problemService.updateTags(id, tags);
        adminAuditService.logIfChanged("problem.update_tags", AdminAuditService.ENTITY_PROBLEM,
        		id, problemTitle(id), AdminAuditService.changes(
        				AdminAuditService.change("tags", tagTitles(oldTags), tagTitles(tags))));
        return ResponseEntity.ok().build();
    }

    @GetMapping("/problems/{id}/tags")
    @Timed
    public List<TagDTO> getTags(@PathVariable Long id)
    		throws URISyntaxException {
        log.debug("REST getting tags for: {}", id);
        return problemService.findTags(id);
    }

    /**
     * DELETE  /problems/:id : delete the "id" problem.
     *
     * @param id the id of the problemDTO to delete
     * @return the ResponseEntity with status 200 (OK)
     * @throws IOException
     */
    @DeleteMapping("/problems/{id}")
    @Timed
    @PreAuthorize("hasRole(\"" + AuthoritiesConstants.ADMIN + "\")")
    public ResponseEntity<Void> deleteProblem(@PathVariable Long id) throws IOException {
        log.debug("REST request to delete Problem : {}", id);
        problemService.delete(id);
        return ResponseEntity.ok().headers(HeaderUtil.createEntityDeletionAlert(ENTITY_NAME, id.toString())).build();
    }

    private void normalizeAndValidateDisabledReason(ProblemDTO problemDTO, boolean requireWhenDisabled) {
    	String reason = problemDTO.getDisabledReason();
    	if (reason != null) {
    		reason = reason.trim();
    		if (reason.isEmpty()) {
    			reason = null;
    		}
    	}
    	if (reason != null && reason.length() > MAX_DISABLED_REASON_LENGTH) {
    		throw new BadRequestAlertException("Disabled reason is too long", ENTITY_NAME, "disabledreasontoolong");
    	}
    	boolean disabled = problemDTO.getVersion() == null || problemDTO.getVersion() <= 0;
    	if (requireWhenDisabled && disabled && reason == null) {
    		throw new BadRequestAlertException(
    				"Disabled reason is required when submissions are disabled",
    				ENTITY_NAME, "disabledreasonrequired");
    	}
    	problemDTO.setDisabledReason(reason);
    }

    /**
     * The problem as it currently is, with the time and memory limits filled in
     * from the problem package.
     */
    private ProblemDTO findWithLimits(Long id) {
    	try {
    		return problemService.findOne(id)
    				.map(dto -> problemService.setLimitsToDto(dto))
    				.orElse(null);
    	} catch (Exception e) {
    		// Reading the limits out of the problem package is only needed for the
    		// audit entry, so a broken package must not fail the admin's edit.
    		log.warn("Cannot read limits of problem {} for the audit log", id, e);
    		return null;
    	}
    }

    /**
     * Records what the admin actually changed about a problem, limits included.
     * The Angular form sends null limits when they are not editable (see
     * problem-update.component.ts), so those are only compared when a value
     * actually came in.
     */
    private void auditProblemUpdate(ProblemDTO before, ProblemDTO submitted, ProblemDTO result) {
    	if (before == null) {
    		return;
    	}
    	List<FieldChange> changes = AdminAuditService.changes(
    			AdminAuditService.change("title", before.getTitle(), result.getTitle()),
    			AdminAuditService.change("directory", before.getDirectory(), result.getDirectory()),
    			AdminAuditService.change("version", before.getVersion(), result.getVersion()),
    			AdminAuditService.change("disabledReason", before.getDisabledReason(), result.getDisabledReason()),
    			AdminAuditService.change("tags", before.getTagsId(), result.getTagsId()),
    			submitted.getTime() == null ? null
    					: AdminAuditService.change("time", before.getTime(), submitted.getTime()),
    			submitted.getMemory() == null ? null
    					: AdminAuditService.change("memory", before.getMemory(), submitted.getMemory()));

    	adminAuditService.logIfChanged("problem.update", AdminAuditService.ENTITY_PROBLEM,
    			result.getId(), result.getTitle(), changes);
    }

    private void auditZipUpload(Long id, MultipartFile file, ProblemDTO before, ProblemDTO after) {
    	String note = file.getOriginalFilename() + " (" + file.getSize() + " bytes)";
    	List<FieldChange> changes = (before == null || after == null)
    			? Collections.emptyList()
    			: AdminAuditService.changes(
    					AdminAuditService.change("time", before.getTime(), after.getTime()),
    					AdminAuditService.change("memory", before.getMemory(), after.getMemory()));

    	adminAuditService.log("problem.upload_zip", AdminAuditService.ENTITY_PROBLEM, id,
    			after != null ? after.getTitle() : null, note, changes);
    }

    private String problemTitle(Long id) {
    	return problemService.findOne(id).map(ProblemDTO::getTitle).orElse(null);
    }

    private static String tagTitles(List<TagDTO> tags) {
    	if (tags == null) {
    		return null;
    	}
    	return tags.stream()
    			.map(TagDTO::getTitle)
    			.collect(Collectors.joining(", "));
    }
}
