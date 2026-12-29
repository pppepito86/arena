package com.olimpiici.arena.service.dto;

import java.time.ZonedDateTime;

import com.olimpiici.arena.domain.AdminAuditLog;

/**
 * Response DTO for {@link AdminAuditLog}, enriched with competition-problem routing IDs
 * so problem audit entries can link directly to the full problem page in the catalog.
 */
public class AdminAuditLogDTO {

    public final Long id;
    public final Long adminId;
    public final String adminLogin;
    public final String action;
    public final String entityType;
    public final Long entityId;
    public final String entityLabel;
    public final String details;
    public final ZonedDateTime performedDate;
    public final Long competitionId;
    public final Long competitionProblemId;

    public AdminAuditLogDTO(AdminAuditLog entry, Long competitionId, Long competitionProblemId) {
        this.id = entry.getId();
        this.adminId = entry.getAdminId();
        this.adminLogin = entry.getAdminLogin();
        this.action = entry.getAction();
        this.entityType = entry.getEntityType();
        this.entityId = entry.getEntityId();
        this.entityLabel = entry.getEntityLabel();
        this.details = entry.getDetails();
        this.performedDate = entry.getPerformedDate();
        this.competitionId = competitionId;
        this.competitionProblemId = competitionProblemId;
    }
}
