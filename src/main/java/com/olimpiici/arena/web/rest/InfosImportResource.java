package com.olimpiici.arena.web.rest;

import java.io.IOException;
import java.util.Collections;
import java.util.List;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.codahale.metrics.annotation.Timed;
import com.olimpiici.arena.security.AuthoritiesConstants;
import com.olimpiici.arena.service.InfosImportService;
import com.olimpiici.arena.service.dto.InfosImportDTOs.ImportProblemRequest;
import com.olimpiici.arena.service.dto.InfosImportDTOs.SubmitAuthorsResult;

/**
 * Admin-only REST endpoints for browsing INFOS competition announcements and
 * importing problem archives directly into Arena.
 */
@RestController
@RequestMapping("/api/admin/infos")
@PreAuthorize("hasRole(\"" + AuthoritiesConstants.ADMIN + "\")")
public class InfosImportResource {

    private final Logger log = LoggerFactory.getLogger(InfosImportResource.class);
    private final InfosImportService infosImportService;

    public InfosImportResource(InfosImportService infosImportService) {
        this.infosImportService = infosImportService;
    }

    @GetMapping("/announcements")
    @Timed
    public ResponseEntity<?> getAnnouncements(@RequestParam(value = "url", required = false) String url) {
        try {
            return ResponseEntity.ok(infosImportService.fetchAnnouncements(url));
        } catch (IllegalArgumentException e) {
            return errorResponse(HttpStatus.BAD_REQUEST, e.getMessage());
        } catch (IOException e) {
            log.warn("Failed to fetch INFOS announcements (url={}): {}", url, e.getMessage());
            return errorResponse(HttpStatus.BAD_GATEWAY, "Failed to reach INFOS: " + e.getMessage());
        }
    }

    @GetMapping("/contest")
    @Timed
    public ResponseEntity<?> getContest(
            @RequestParam("url") String url,
            @RequestParam(value = "title", required = false) String title) {
        try {
            return ResponseEntity.ok(infosImportService.fetchContestPage(url, title));
        } catch (IllegalArgumentException e) {
            return errorResponse(HttpStatus.BAD_REQUEST, e.getMessage());
        } catch (IOException e) {
            log.warn("Failed to fetch INFOS contest page ({}): {}", url, e.getMessage());
            return errorResponse(HttpStatus.BAD_GATEWAY, "Failed to reach INFOS: " + e.getMessage());
        }
    }

    @PostMapping("/import-problem")
    @Timed
    public ResponseEntity<?> importProblem(@RequestBody ImportProblemRequest request) {
        try {
            return ResponseEntity.ok(infosImportService.importProblem(request));
        } catch (IllegalArgumentException e) {
            return errorResponse(HttpStatus.BAD_REQUEST, e.getMessage());
        } catch (InfosImportService.CompetitionNotFoundException e) {
            return errorResponse(HttpStatus.NOT_FOUND, e.getMessage());
        } catch (IOException e) {
            log.warn("Failed to import INFOS problem ({}): {}", request != null ? request.zipUrl : null, e.getMessage());
            return errorResponse(HttpStatus.BAD_GATEWAY, e.getMessage());
        }
    }

    @PostMapping("/submit-authors")
    @Timed
    public ResponseEntity<SubmitAuthorsResult> submitAuthors(@RequestBody List<Long> competitionProblemIds) {
        return ResponseEntity.ok(infosImportService.submitAuthors(competitionProblemIds));
    }

    private ResponseEntity<?> errorResponse(HttpStatus status, String message) {
        return ResponseEntity.status(status).body(Collections.singletonMap("message", message));
    }
}
