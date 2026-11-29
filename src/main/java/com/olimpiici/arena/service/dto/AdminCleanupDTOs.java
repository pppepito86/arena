package com.olimpiici.arena.service.dto;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

/**
 * DTOs for the Admin Cleanups page (/api/admin/cleanups).
 */
public final class AdminCleanupDTOs {

    private AdminCleanupDTOs() {}

    public static class CleanupReport {
        public List<UnattachedProblem> unattachedProblems = new ArrayList<>();
        public List<DetachedCompetitionTree> detachedCompetitionTrees = new ArrayList<>();
        public List<UnusedTag> unusedHiddenTags = new ArrayList<>();
        public List<BrokenProblem> brokenProblems = new ArrayList<>();
        public List<EmptyCompetition> emptyLeafCompetitions = new ArrayList<>();
        public List<OrphanProblemDir> orphanProblemDirs = new ArrayList<>();
        public List<BadSubmission> badSubmissions = new ArrayList<>();
    }

    public static class UnattachedProblem {
        public Long id;
        public String title;
        public long submissionCount;
        public long userSubmissionCount;
        public boolean canDelete;
        public Instant lastActivityDate;
    }

    public static class DetachedCompetitionTree {
        public Long id;
        public String label;
        public boolean playground;
        public int descendantCount;
        public int problemCount;
        public boolean canDelete;
        public Instant lastActivityDate;
    }

    public static class UnusedTag {
        public Long id;
        public String title;

        public UnusedTag() {}

        public UnusedTag(Long id, String title) {
            this.id = id;
            this.title = title;
        }
    }

    public static class BrokenProblem {
        public Long id;
        public String title;
        public Long competitionId;
        public String competitionPath;
        public List<String> reasons = new ArrayList<>();
        public long submissionCount;
        public long userSubmissionCount;
        public boolean canDelete;
        public Instant lastActivityDate;
    }

    public static class EmptyCompetition {
        public Long id;
        public String label;
        public String path;
    }

    public static class OrphanProblemDir {
        public Long problemId;
        public String dirName;
        public long sizeBytes;
        public Instant lastModifiedDate;
    }

    public static class BadSubmission {
        public Long id;
        public Instant uploadDate;
        public String userLogin;
        public String problemTitle;
    }

    public static class BulkDeleteResult {
        public int deletedCount;
        public int skippedCount;

        public BulkDeleteResult() {}

        public BulkDeleteResult(int deletedCount, int skippedCount) {
            this.deletedCount = deletedCount;
            this.skippedCount = skippedCount;
        }
    }
}
