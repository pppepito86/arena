package com.olimpiici.arena.web.rest;

import java.io.File;
import java.io.IOException;
import java.net.URI;
import java.net.URISyntaxException;
import java.time.ZonedDateTime;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

import org.apache.commons.io.FileUtils;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.cache.CacheManager;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.codahale.metrics.annotation.Timed;
import com.olimpiici.arena.config.ApplicationProperties;
import com.olimpiici.arena.domain.User;
import com.olimpiici.arena.repository.UserRepository;
import com.olimpiici.arena.security.AuthoritiesConstants;
import com.olimpiici.arena.security.SecurityUtils;
import com.olimpiici.arena.service.CompetitionService;
import com.olimpiici.arena.service.ProblemService;
import com.olimpiici.arena.service.SubmissionService;
import com.olimpiici.arena.service.dto.SubmissionDTO;
import com.olimpiici.arena.service.dto.TagDTO;
import com.olimpiici.arena.service.util.RandomUtil;
import com.olimpiici.arena.web.rest.errors.BadRequestAlertException;
import com.olimpiici.arena.web.rest.util.HeaderUtil;
import com.olimpiici.arena.web.rest.util.PaginationUtil;

import io.github.jhipster.web.util.ResponseUtil;

/**
 * REST controller for managing Submission.
 */
@RestController
@RequestMapping("/api")
public class SubmissionResource {

    private final Logger log = LoggerFactory.getLogger(SubmissionResource.class);

    private static final String ENTITY_NAME = "submission";

    @Autowired
    private ApplicationProperties applicationProperties;

    @Autowired(required = false)
    private CacheManager cacheManager;

    private final SubmissionService submissionService;

    private final ProblemService problemService;

    private final UserRepository userRepository;

    public SubmissionResource(SubmissionService submissionService,
    	    ProblemService problemService,
    		UserRepository userRepository) {
        this.submissionService = submissionService;
        this.problemService = problemService;
        this.userRepository = userRepository;
    }

    /**
     * POST  /submissions : Create a new submission.
     *
     * @param submissionDTO the submissionDTO to create
     * @return the ResponseEntity with status 201 (Created) and with body the new submissionDTO, or with status 400 (Bad Request) if the submission has already an ID
     * @throws URISyntaxException if the Location URI syntax is incorrect
     */
    @PostMapping("/submissions")
    @Timed
    @PreAuthorize("hasRole(\"" + AuthoritiesConstants.ADMIN + "\")")
    public ResponseEntity<SubmissionDTO> createSubmission(@RequestBody SubmissionDTO submissionDTO) throws URISyntaxException {
        log.debug("REST request to save Submission : {}", submissionDTO);
        if (submissionDTO.getId() != null) {
            throw new BadRequestAlertException("A new submission cannot already have an ID", ENTITY_NAME, "idexists");
        }
        submissionDTO.setUploadDate(ZonedDateTime.now());
        submissionDTO.setSecurityKey(RandomUtil.generateSubmissionSecurityKey());
        SubmissionDTO result = submissionService.save(submissionDTO);
        CompetitionService.evictStandingsCache(cacheManager);
        CompetitionService.evictUserCompetitionPointsCache(cacheManager, result.getUserId());
        return ResponseEntity.created(new URI("/api/submissions/" + result.getId()))
            .headers(HeaderUtil.createEntityCreationAlert(ENTITY_NAME, result.getId().toString()))
            .body(result);
    }

    /**
     * PUT  /submissions : Updates an existing submission.
     *
     * @param submissionDTO the submissionDTO to update
     * @return the ResponseEntity with status 200 (OK) and with body the updated submissionDTO,
     * or with status 400 (Bad Request) if the submissionDTO is not valid,
     * or with status 500 (Internal Server Error) if the submissionDTO couldn't be updated
     * @throws URISyntaxException if the Location URI syntax is incorrect
     */
    @PutMapping("/submissions")
    @Timed
    @PreAuthorize("hasRole(\"" + AuthoritiesConstants.ADMIN + "\")")
    public ResponseEntity<SubmissionDTO> updateSubmission(@RequestBody SubmissionDTO submissionDTO) throws URISyntaxException {
        log.debug("REST request to update Submission : {}", submissionDTO);
        if (submissionDTO.getId() == null) {
            throw new BadRequestAlertException("Invalid id", ENTITY_NAME, "idnull");
        }
        SubmissionDTO result = submissionService.save(submissionDTO);
        CompetitionService.evictStandingsCache(cacheManager);
        CompetitionService.evictUserCompetitionPointsCache(cacheManager, result.getUserId());
        return ResponseEntity.ok()
            .headers(HeaderUtil.createEntityUpdateAlert(ENTITY_NAME, submissionDTO.getId().toString()))
            .body(result);
    }

    /**
     * GET  /submissions : get all the submissions.
     *
     * @param pageable the pagination information
     * @return the ResponseEntity with status 200 (OK) and the list of submissions in body
     */
    @GetMapping("/submissions")
    @Timed
    public ResponseEntity<List<SubmissionDTO>> getAllSubmissions(Pageable pageable) {
        log.debug("REST request to get a page of Submissions");

        boolean isAdmin = SecurityUtils.isCurrentUserInRole(AuthoritiesConstants.ADMIN);

        Page<SubmissionDTO> page;
        if (isAdmin) {
        	page = submissionService.findAll(pageable);
        } else {
        	User user = userRepository
        			.findOneByLogin(SecurityUtils.getCurrentUserLogin().get()).get();
        	page = submissionService.findByUser(user, pageable);
        }
        HttpHeaders headers = PaginationUtil.generatePaginationHttpHeaders(page, "/api/submissions");
        return ResponseEntity.ok().headers(headers).body(page.getContent());
    }

    @GetMapping("/submissions/user/{userId}")
    @Timed
    @PreAuthorize("hasRole(\"" + AuthoritiesConstants.ADMIN + "\")")
    public ResponseEntity<List<SubmissionDTO>> getSubmissionsByUser(
            @PathVariable Long userId, Pageable pageable) {
        log.debug("REST request to get a page of Submissions for user : {}", userId);
        Optional<User> user = userRepository.findById(userId);
        if (!user.isPresent()) {
            return ResponseEntity.notFound().build();
        }
        Page<SubmissionDTO> page = submissionService.findByUser(user.get(), pageable);
        HttpHeaders headers = PaginationUtil.generatePaginationHttpHeaders(page, "/api/submissions/user/" + userId);
        return ResponseEntity.ok().headers(headers).body(page.getContent());
    }

    /**
     * GET  /submissions/:id : get the "id" submission.
     *
     * @param id the id of the submissionDTO to retrieve
     * @return the ResponseEntity with status 200 (OK) and with body the submissionDTO, or with status 404 (Not Found)
     */
    @GetMapping("/submissions/{id}")
    @Timed
    public ResponseEntity<SubmissionDTO> getSubmission(@PathVariable Long id,
    		@RequestParam(value = "securityKey", defaultValue = "") String securityKey) {
        log.debug("REST request to get Submission : {} with security key {} ", id, securityKey);

        Optional<SubmissionDTO> submissionDTO = submissionService.findOne(id);
        if (!submissionDTO.isPresent()) {
        	return ResponseUtil.wrapOrNotFound(submissionDTO);
        }

        if (canViewSubmission(submissionDTO.get(), securityKey)) {
            if (!SecurityUtils.isCurrentUserInRole(AuthoritiesConstants.ADMIN)) {
                // Shared securityKey links allow non-admins to view another user's submission.
                // Clear userLogin because some users use their email address as their login,
                // and only admins need userLogin (for linking to /admin/user-management).
                submissionDTO.get().setUserLogin(null);
            }
            return ResponseUtil.wrapOrNotFound(submissionDTO);
        } else {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).build();
        }
    }

    @GetMapping("/submissions/{id}/zip")
    @Timed
    public ResponseEntity<byte[]> getSubmissionFile(@PathVariable Long id,
    		@RequestParam(value = "securityKey", defaultValue = "") String securityKey) throws IOException {
        log.debug("REST request to get Submission : {} with security key {} ", id, securityKey);

        Optional<SubmissionDTO> submissionDTO = submissionService.findOneMetadata(id);
        if (!submissionDTO.isPresent()) {
            return ResponseEntity.notFound().build();
        }
        if (!canViewSubmission(submissionDTO.get(), securityKey)) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).build();
        }

        Optional<File> file = SubmissionService.findSubmissionFile(applicationProperties.getWorkDir(), id);
        if (!file.isPresent()) {
        	return ResponseEntity.notFound().build();
        }

        byte[] bytes = FileUtils.readFileToByteArray(file.get());
        boolean isZip = file.get().getName().endsWith(".zip");
        return ResponseEntity.ok()
            .contentType(isZip ? MediaType.APPLICATION_OCTET_STREAM : MediaType.TEXT_PLAIN)
            .header(HttpHeaders.CONTENT_DISPOSITION,
                    "attachment; filename=\"" + file.get().getName() + "\"")
            .body(bytes);
    }

    /**
     * DELETE  /submissions/:id : delete the "id" submission.
     *
     * @param id the id of the submissionDTO to delete
     * @return the ResponseEntity with status 200 (OK)
     */
    @DeleteMapping("/submissions/{id}")
    @Timed
    @PreAuthorize("hasRole(\"" + AuthoritiesConstants.ADMIN + "\")")
    public ResponseEntity<Void> deleteSubmission(@PathVariable Long id) {
        log.debug("REST request to delete Submission : {}", id);
        submissionService.delete(id);
        return ResponseEntity.ok().headers(HeaderUtil.createEntityDeletionAlert(ENTITY_NAME, id.toString())).build();
    }

    @PostMapping("/submissions/{id}/rejudge")
    @Timed
    @PreAuthorize("hasRole(\"" + AuthoritiesConstants.ADMIN + "\")")
    public ResponseEntity rejudge(@PathVariable Long id)
    		throws URISyntaxException {
        log.debug("REST rejudging: {} {}", id);
        submissionService.rejudge(id);
        return ResponseEntity.ok().build();
    }

    @PostMapping("/submissions/{id}/tags")
    @Timed
    public ResponseEntity<Void> updateTags(@PathVariable Long id, @RequestBody List<TagDTO> tags)
    		throws URISyntaxException {
        log.debug("REST updating tags for: {} {}", id, tags);
        Optional<SubmissionDTO> submissionDTO = submissionService.findOneMetadata(id);
        if (!submissionDTO.isPresent()) {
            return ResponseEntity.notFound().build();
        }
        boolean isAdmin = SecurityUtils.isCurrentUserInRole(AuthoritiesConstants.ADMIN);
        if (!isAdmin && !(Integer.valueOf(100).equals(submissionDTO.get().getPoints())
                && isSubmissionAuthor(submissionDTO.get()))) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN).build();
        }
        submissionService.updateTags(id, tags);
        return ResponseEntity.ok().build();
    }

    @GetMapping("/submissions/{id}/tags")
    @Timed
    public ResponseEntity<List<TagDTO>> getTags(@PathVariable Long id,
    		@RequestParam(value = "securityKey", defaultValue = "") String securityKey)
    		throws URISyntaxException {
        log.debug("REST getting tags for: {}", id);
        Optional<SubmissionDTO> submissionDTO = submissionService.findOneMetadata(id);
        if (!submissionDTO.isPresent()) {
            return ResponseEntity.notFound().build();
        }
        if (!canViewSubmission(submissionDTO.get(), securityKey)) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN).build();
        }
        return ResponseEntity.ok(submissionService.findTags(id));
    }

    private boolean isSubmissionAuthor(SubmissionDTO submission) {
        return SecurityUtils.getCurrentUserLogin()
                .flatMap(userRepository::findOneByLogin)
                .map(user -> Objects.equals(submission.getUserId(), user.getId()))
                .orElse(false);
    }

    private boolean canViewSubmission(SubmissionDTO submission, String securityKey) {
        if (SecurityUtils.isCurrentUserInRole(AuthoritiesConstants.ADMIN)) {
            return true;
        }
        if (submission.getSecurityKey() != null
                && !submission.getSecurityKey().isEmpty()
                && submission.getSecurityKey().equals(securityKey)) {
            return true;
        }
        return isSubmissionAuthor(submission);
    }

}
