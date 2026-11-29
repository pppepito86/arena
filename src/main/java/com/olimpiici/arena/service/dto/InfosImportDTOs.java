package com.olimpiici.arena.service.dto;

import java.util.ArrayList;
import java.util.List;

/**
 * Request and response DTOs for INFOS problem import and batch author submission endpoints.
 */
public final class InfosImportDTOs {

    private InfosImportDTOs() {}

    public static class ImportProblemRequest {
        public Long competitionId;
        public List<String> subdirPath = new ArrayList<>();
        public String title;
        public String zipUrl;
    }

    public static class ImportProblemResult {
        public Long problemId;
        public Long competitionProblemId;
        public Long targetCompetitionId;
        public String resolvedPath;
    }

    public static class SubmitAuthorsResult {
        public int submittedCount;
        public int skippedCount;
        public List<String> errors = new ArrayList<>();
    }
}
