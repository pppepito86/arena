package com.olimpiici.arena.web.rest;

import java.io.IOException;
import java.util.Collections;
import java.util.List;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.codahale.metrics.annotation.Timed;
import com.olimpiici.arena.security.AuthoritiesConstants;
import com.olimpiici.arena.service.AdminCleanupService;
import com.olimpiici.arena.service.dto.AdminCleanupDTOs.BulkDeleteResult;
import com.olimpiici.arena.service.dto.AdminCleanupDTOs.CleanupReport;

/**
 * Admin-only REST endpoints for inspecting and cleaning up orphaned or broken entities.
 */
@RestController
@RequestMapping("/api/admin/cleanups")
@PreAuthorize("hasRole(\"" + AuthoritiesConstants.ADMIN + "\")")
public class AdminCleanupResource {

    private final Logger log = LoggerFactory.getLogger(AdminCleanupResource.class);
    private final AdminCleanupService adminCleanupService;

    public AdminCleanupResource(AdminCleanupService adminCleanupService) {
        this.adminCleanupService = adminCleanupService;
    }

    @GetMapping
    @Timed
    public ResponseEntity<CleanupReport> getCleanupReport() {
        return ResponseEntity.ok(adminCleanupService.buildReport());
    }

    @DeleteMapping("/problems/{id}")
    @Timed
    public ResponseEntity<?> deleteProblem(@PathVariable Long id) {
        try {
            adminCleanupService.deleteProblem(id);
            return ResponseEntity.noContent().build();
        } catch (AdminCleanupService.EntityNotFoundException e) {
            return errorResponse(HttpStatus.NOT_FOUND, e.getMessage());
        } catch (IllegalStateException e) {
            return errorResponse(HttpStatus.CONFLICT, e.getMessage());
        } catch (IOException e) {
            log.error("Failed to delete problem {} during cleanup", id, e);
            return errorResponse(HttpStatus.INTERNAL_SERVER_ERROR, "Failed to delete problem files: " + e.getMessage());
        }
    }

    @DeleteMapping("/competitions/{id}")
    @Timed
    public ResponseEntity<?> deleteCompetition(@PathVariable Long id) {
        try {
            adminCleanupService.deleteCompetition(id);
            return ResponseEntity.noContent().build();
        } catch (AdminCleanupService.EntityNotFoundException e) {
            return errorResponse(HttpStatus.NOT_FOUND, e.getMessage());
        } catch (IllegalArgumentException e) {
            return errorResponse(HttpStatus.BAD_REQUEST, e.getMessage());
        } catch (IllegalStateException e) {
            return errorResponse(HttpStatus.CONFLICT, e.getMessage());
        }
    }

    @PostMapping("/tags/bulk-delete")
    @Timed
    public ResponseEntity<BulkDeleteResult> bulkDeleteUnusedHiddenTags(@RequestBody List<Long> tagIds) {
        return ResponseEntity.ok(adminCleanupService.bulkDeleteUnusedHiddenTags(tagIds));
    }

    @PostMapping("/orphan-dirs/bulk-delete")
    @Timed
    public ResponseEntity<?> bulkDeleteOrphanProblemDirs(@RequestBody List<Long> problemIds) {
        try {
            return ResponseEntity.ok(adminCleanupService.bulkDeleteOrphanProblemDirs(problemIds));
        } catch (IOException e) {
            log.error("Failed to bulk-delete orphan problem dirs", e);
            return errorResponse(HttpStatus.INTERNAL_SERVER_ERROR, "Failed to delete directories: " + e.getMessage());
        }
    }

    private ResponseEntity<?> errorResponse(HttpStatus status, String message) {
        return ResponseEntity.status(status).body(Collections.singletonMap("message", message));
    }
}
