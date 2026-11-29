package com.olimpiici.arena.service;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.Instant;
import java.time.ZonedDateTime;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Queue;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import org.apache.commons.io.FileUtils;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.cache.CacheManager;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.olimpiici.arena.config.ApplicationProperties;
import com.olimpiici.arena.domain.Competition;
import com.olimpiici.arena.domain.CompetitionProblem;
import com.olimpiici.arena.domain.Problem;
import com.olimpiici.arena.domain.Tag;
import com.olimpiici.arena.repository.AdminAuditLogRepository;
import com.olimpiici.arena.repository.CompetitionProblemRepository;
import com.olimpiici.arena.repository.CompetitionRepository;
import com.olimpiici.arena.repository.ProblemRepository;
import com.olimpiici.arena.repository.SubmissionRepository;
import com.olimpiici.arena.repository.TagCollectionTagRepository;
import com.olimpiici.arena.repository.TagRepository;
import com.olimpiici.arena.repository.UserRepository;
import com.olimpiici.arena.service.dto.AdminCleanupDTOs.BadSubmission;
import com.olimpiici.arena.service.dto.AdminCleanupDTOs.BrokenProblem;
import com.olimpiici.arena.service.dto.AdminCleanupDTOs.BulkDeleteResult;
import com.olimpiici.arena.service.dto.AdminCleanupDTOs.CleanupReport;
import com.olimpiici.arena.service.dto.AdminCleanupDTOs.DetachedCompetitionTree;
import com.olimpiici.arena.service.dto.AdminCleanupDTOs.EmptyCompetition;
import com.olimpiici.arena.service.dto.AdminCleanupDTOs.OrphanProblemDir;
import com.olimpiici.arena.service.dto.AdminCleanupDTOs.UnattachedProblem;
import com.olimpiici.arena.service.dto.AdminCleanupDTOs.UnusedTag;

/**
 * Finds cleanup candidates across competitions, problems, tags, disk storage,
 * and bad submissions, and executes safe admin cleanup actions.
 */
@Service
public class AdminCleanupService {

    public static final long ROOT_COMPETITION_ID = 1L;
    public static final long PLAYGROUND_COMPETITION_ID = 2L;

    private final Logger log = LoggerFactory.getLogger(AdminCleanupService.class);

    private final CompetitionRepository competitionRepository;
    private final CompetitionProblemRepository competitionProblemRepository;
    private final ProblemRepository problemRepository;
    private final SubmissionRepository submissionRepository;
    private final TagRepository tagRepository;
    private final TagCollectionTagRepository tagCollectionTagRepository;
    private final UserRepository userRepository;
    private final AdminAuditLogRepository adminAuditLogRepository;
    private final ProblemService problemService;
    private final AdminAuditService adminAuditService;
    private final ApplicationProperties applicationProperties;

    @Autowired(required = false)
    private CacheManager cacheManager;

    public AdminCleanupService(
            CompetitionRepository competitionRepository,
            CompetitionProblemRepository competitionProblemRepository,
            ProblemRepository problemRepository,
            SubmissionRepository submissionRepository,
            TagRepository tagRepository,
            TagCollectionTagRepository tagCollectionTagRepository,
            UserRepository userRepository,
            AdminAuditLogRepository adminAuditLogRepository,
            ProblemService problemService,
            AdminAuditService adminAuditService,
            ApplicationProperties applicationProperties) {
        this.competitionRepository = competitionRepository;
        this.competitionProblemRepository = competitionProblemRepository;
        this.problemRepository = problemRepository;
        this.submissionRepository = submissionRepository;
        this.tagRepository = tagRepository;
        this.tagCollectionTagRepository = tagCollectionTagRepository;
        this.userRepository = userRepository;
        this.adminAuditLogRepository = adminAuditLogRepository;
        this.problemService = problemService;
        this.adminAuditService = adminAuditService;
        this.applicationProperties = applicationProperties;
    }

    @Transactional(readOnly = true)
    public CleanupReport buildReport() {
        CleanupReport report = new CleanupReport();

        List<Competition> allCompetitions = competitionRepository.findAll();
        List<CompetitionProblem> allCps = competitionProblemRepository.findAll();
        List<Problem> allProblems = problemRepository.findAll();

        Map<Long, Competition> compById = new HashMap<>();
        Map<Long, List<Competition>> childrenByParentId = new HashMap<>();
        for (Competition c : allCompetitions) {
            compById.put(c.getId(), c);
            if (c.getParent() != null && !c.getId().equals(c.getParent().getId())) {
                childrenByParentId.computeIfAbsent(c.getParent().getId(), k -> new ArrayList<>()).add(c);
            }
        }

        Map<Long, List<CompetitionProblem>> cpsByCompId = new HashMap<>();
        Map<Long, List<CompetitionProblem>> cpsByProblemId = new HashMap<>();
        for (CompetitionProblem cp : allCps) {
            if (cp.getCompetition() != null) {
                cpsByCompId.computeIfAbsent(cp.getCompetition().getId(), k -> new ArrayList<>()).add(cp);
            }
            if (cp.getProblem() != null) {
                cpsByProblemId.computeIfAbsent(cp.getProblem().getId(), k -> new ArrayList<>()).add(cp);
            }
        }

        Set<Long> root1Ids = collectReachable(ROOT_COMPETITION_ID, compById, childrenByParentId);
        Set<Long> playgroundIds = collectReachable(PLAYGROUND_COMPETITION_ID, compById, childrenByParentId);
        Map<Long, SubmissionSummary> subStats = loadSubmissionSummaries();
        Map<String, Instant> auditDates = loadLatestAuditDates();
        Path problemsRoot = getProblemsRoot();
        boolean hasProblemsRoot = problemsRoot != null && Files.isDirectory(problemsRoot);

        // 1. Unattached problems & 4. Broken problems under root (1)
        Map<Long, Problem> problemById = new HashMap<>();
        for (Problem p : allProblems) {
            problemById.put(p.getId(), p);
            List<CompetitionProblem> cps = cpsByProblemId.getOrDefault(p.getId(), Collections.emptyList());
            List<CompetitionProblem> attachedCps = cps.stream()
                .filter(cp -> cp.getCompetition() != null && compById.containsKey(cp.getCompetition().getId()))
                .collect(Collectors.toList());

            SubmissionSummary stats = subStats.getOrDefault(p.getId(), SubmissionSummary.EMPTY);

            if (attachedCps.isEmpty()) {
                UnattachedProblem dto = new UnattachedProblem();
                dto.id = p.getId();
                dto.title = p.getTitle();
                dto.submissionCount = stats.totalCount;
                dto.userSubmissionCount = stats.userCount;
                dto.canDelete = stats.userCount == 0;
                dto.lastActivityDate = resolveProblemDate(p.getId(), problemsRoot, auditDates, stats);
                report.unattachedProblems.add(dto);
                continue;
            }

            CompetitionProblem root1Cp = attachedCps.stream()
                .filter(cp -> root1Ids.contains(cp.getCompetition().getId()))
                .findFirst()
                .orElse(null);
            if (root1Cp != null) {
                List<String> reasons = detectProblemIssues(p, problemsRoot, hasProblemsRoot);
                if (!reasons.isEmpty()) {
                    BrokenProblem dto = new BrokenProblem();
                    dto.id = p.getId();
                    dto.title = p.getTitle();
                    dto.competitionId = root1Cp.getCompetition().getId();
                    dto.competitionPath = buildCompetitionPath(root1Cp.getCompetition(), compById);
                    dto.reasons = reasons;
                    dto.submissionCount = stats.totalCount;
                    dto.userSubmissionCount = stats.userCount;
                    dto.canDelete = stats.userCount == 0;
                    dto.lastActivityDate = resolveProblemDate(p.getId(), problemsRoot, auditDates, stats);
                    report.brokenProblems.add(dto);
                }
            }
        }
        report.unattachedProblems.sort(Comparator.comparing((UnattachedProblem p) -> p.id).reversed());
        report.brokenProblems.sort(Comparator.comparing((BrokenProblem p) -> p.id).reversed());

        // 2. Competition trees not attached to root (1)
        collectDetachedCompetitionTrees(
            report, allCompetitions, compById, childrenByParentId, cpsByCompId,
            root1Ids, playgroundIds, problemsRoot, auditDates, subStats
        );

        // 3. Hidden tags with 0 problems and 0 submissions
        for (Tag tag : tagRepository.findUnusedHiddenTags()) {
            report.unusedHiddenTags.add(new UnusedTag(tag.getId(), tag.getTitle()));
        }

        // 5. Empty leaf competitions under root (1)
        for (Long compId : root1Ids) {
            if (compId == ROOT_COMPETITION_ID) {
                continue;
            }
            if (childrenByParentId.getOrDefault(compId, Collections.emptyList()).isEmpty()
                    && cpsByCompId.getOrDefault(compId, Collections.emptyList()).isEmpty()) {
                Competition c = compById.get(compId);
                EmptyCompetition dto = new EmptyCompetition();
                dto.id = c.getId();
                dto.label = c.getLabel();
                dto.path = buildCompetitionPath(c, compById);
                report.emptyLeafCompetitions.add(dto);
            }
        }
        report.emptyLeafCompetitions.sort(Comparator.comparing((EmptyCompetition c) -> c.path, String.CASE_INSENSITIVE_ORDER));

        // 6. Orphan problem folders on disk
        if (hasProblemsRoot) {
            collectOrphanProblemDirs(report, problemsRoot, problemById);
        }

        // 7. Bad submissions (same definition as Metrics page, lightweight projection)
        for (Object[] row : submissionRepository.findBadSubmissionSummaries()) {
            BadSubmission dto = new BadSubmission();
            dto.id = ((Number) row[0]).longValue();
            dto.uploadDate = row[1] instanceof ZonedDateTime ? ((ZonedDateTime) row[1]).toInstant() : null;
            dto.userLogin = (String) row[2];
            dto.problemTitle = (String) row[3];
            report.badSubmissions.add(dto);
        }

        return report;
    }

    @Transactional
    public void deleteProblem(Long problemId) throws IOException {
        Problem problem = problemRepository.findById(problemId)
            .orElseThrow(() -> new EntityNotFoundException("Problem not found: " + problemId));
        String title = problem.getTitle();
        problemService.delete(problemId);
        adminAuditService.log("problem.cleanup_delete", AdminAuditService.ENTITY_PROBLEM, problemId, title);
    }

    @Transactional
    public void deleteCompetition(Long competitionId) {
        if (competitionId == null || competitionId == ROOT_COMPETITION_ID || competitionId == PLAYGROUND_COMPETITION_ID) {
            throw new IllegalArgumentException("Root and Playground competitions cannot be deleted");
        }
        Competition root = competitionRepository.findById(competitionId)
            .orElseThrow(() -> new EntityNotFoundException("Competition not found: " + competitionId));

        // Collect entire subtree (handles cycles safely via visited set)
        List<Competition> subtree = new ArrayList<>();
        Set<Long> visited = new HashSet<>();
        Queue<Competition> queue = new ArrayDeque<>();
        queue.add(root);
        visited.add(root.getId());
        while (!queue.isEmpty()) {
            Competition curr = queue.poll();
            subtree.add(curr);
            for (Competition child : competitionRepository.findByParent(curr)) {
                if (visited.add(child.getId())) {
                    queue.add(child);
                }
            }
        }

        if (!competitionProblemRepository.findByCompetitionIn(subtree).isEmpty()) {
            throw new IllegalStateException(
                "Cannot delete competition " + competitionId + " because it still contains problems"
            );
        }

        // Clear parent links inside subtree and Problem.competition FKs before deleting
        for (Competition c : subtree) {
            for (Problem p : problemRepository.findByCompetitionId(c.getId())) {
                p.setCompetition(null);
                problemRepository.save(p);
            }
            c.setParent(null);
            competitionRepository.save(c);
        }
        competitionRepository.flush();

        for (int i = subtree.size() - 1; i >= 0; i--) {
            competitionRepository.deleteById(subtree.get(i).getId());
        }
        CompetitionService.evictCompetitionTreeCache(cacheManager);
        adminAuditService.log(
            "competition.cleanup_delete",
            AdminAuditService.ENTITY_COMPETITION,
            competitionId,
            root.getLabel()
        );
    }

    @Transactional
    public BulkDeleteResult bulkDeleteUnusedHiddenTags(List<Long> tagIds) {
        if (tagIds == null || tagIds.isEmpty()) {
            return new BulkDeleteResult(0, 0);
        }
        Map<Long, Tag> deletableById = new LinkedHashMap<>();
        for (Tag t : tagRepository.findUnusedHiddenTags()) {
            deletableById.put(t.getId(), t);
        }

        Set<Long> uniqueIds = tagIds.stream()
            .filter(id -> id != null)
            .collect(Collectors.toCollection(LinkedHashSet::new));

        int deleted = 0;
        int skipped = 0;
        List<String> deletedNames = new ArrayList<>();
        for (Long id : uniqueIds) {
            Tag tag = deletableById.get(id);
            if (tag == null) {
                skipped++;
                continue;
            }
            tagCollectionTagRepository.deleteByTagId(id);
            tagRepository.deleteById(id);
            deleted++;
            deletedNames.add(tag.getTitle() != null ? tag.getTitle() : ("#" + id));
        }

        if (deleted > 0) {
            String summary = String.join(", ", deletedNames);
            if (summary.length() > 240) {
                summary = summary.substring(0, 237) + "...";
            }
            adminAuditService.log(
                "tag.cleanup_bulk_delete",
                AdminAuditService.ENTITY_TAG,
                null,
                deleted + " unused hidden tags",
                summary,
                Collections.emptyList()
            );
        }
        return new BulkDeleteResult(deleted, skipped);
    }

    public BulkDeleteResult bulkDeleteOrphanProblemDirs(List<Long> problemIds) throws IOException {
        if (problemIds == null || problemIds.isEmpty()) {
            return new BulkDeleteResult(0, 0);
        }
        Path problemsRoot = getProblemsRoot();
        if (problemsRoot == null || !Files.isDirectory(problemsRoot)) {
            return new BulkDeleteResult(0, problemIds.size());
        }

        Set<Long> uniqueIds = problemIds.stream()
            .filter(id -> id != null && id > 0)
            .collect(Collectors.toCollection(LinkedHashSet::new));

        int deleted = 0;
        int skipped = 0;
        List<String> deletedDirs = new ArrayList<>();
        for (Long id : uniqueIds) {
            if (problemRepository.existsById(id)) {
                skipped++;
                continue;
            }
            Path dir = problemsRoot.resolve(String.valueOf(id)).normalize();
            if (!problemsRoot.equals(dir.getParent()) || !Files.isDirectory(dir) || Files.isSymbolicLink(dir)) {
                skipped++;
                continue;
            }
            FileUtils.deleteDirectory(dir.toFile());
            deleted++;
            deletedDirs.add(String.valueOf(id));
        }

        if (deleted > 0) {
            adminAuditService.log(
                "problem_dir.cleanup_bulk_delete",
                AdminAuditService.ENTITY_PROBLEM,
                null,
                deleted + " orphan problem dirs",
                String.join(", ", deletedDirs),
                Collections.emptyList()
            );
        }
        return new BulkDeleteResult(deleted, skipped);
    }

    private void collectDetachedCompetitionTrees(
            CleanupReport report,
            List<Competition> allCompetitions,
            Map<Long, Competition> compById,
            Map<Long, List<Competition>> childrenByParentId,
            Map<Long, List<CompetitionProblem>> cpsByCompId,
            Set<Long> root1Ids,
            Set<Long> playgroundIds,
            Path problemsRoot,
            Map<String, Instant> auditDates,
            Map<Long, SubmissionSummary> subStats) {
        Set<Long> covered = new HashSet<>(root1Ids);
        covered.add(PLAYGROUND_COMPETITION_ID);

        // Playground direct children shown as individual trees so forgotten drafts stand out
        List<Competition> playgroundChildren = childrenByParentId.getOrDefault(PLAYGROUND_COMPETITION_ID, Collections.emptyList());
        for (Competition child : playgroundChildren) {
            if (!root1Ids.contains(child.getId())) {
                DetachedCompetitionTree tree = summarizeSubtree(
                    child, true, compById, childrenByParentId, cpsByCompId, covered, problemsRoot, auditDates, subStats
                );
                report.detachedCompetitionTrees.add(tree);
            }
        }
        // If Playground (2) itself has direct problems, show it too (non-deletable)
        if (!cpsByCompId.getOrDefault(PLAYGROUND_COMPETITION_ID, Collections.emptyList()).isEmpty()
                && compById.containsKey(PLAYGROUND_COMPETITION_ID)) {
            Competition pg = compById.get(PLAYGROUND_COMPETITION_ID);
            DetachedCompetitionTree dto = new DetachedCompetitionTree();
            dto.id = pg.getId();
            dto.label = pg.getLabel();
            dto.playground = true;
            dto.descendantCount = 0;
            dto.problemCount = cpsByCompId.get(PLAYGROUND_COMPETITION_ID).size();
            dto.canDelete = false;
            dto.lastActivityDate = auditDates.get(auditKey(AdminAuditService.ENTITY_COMPETITION, pg.getId()));
            report.detachedCompetitionTrees.add(dto);
        }

        // Detached roots (parent == null or missing parent)
        for (Competition c : allCompetitions) {
            if (covered.contains(c.getId()) || playgroundIds.contains(c.getId())) {
                continue;
            }
            if (c.getParent() == null || !compById.containsKey(c.getParent().getId())) {
                report.detachedCompetitionTrees.add(summarizeSubtree(
                    c, false, compById, childrenByParentId, cpsByCompId, covered, problemsRoot, auditDates, subStats
                ));
            }
        }

        // Any remaining unvisited nodes must belong to disconnected parent cycles
        for (Competition c : allCompetitions) {
            if (!covered.contains(c.getId())) {
                report.detachedCompetitionTrees.add(summarizeSubtree(
                    c, false, compById, childrenByParentId, cpsByCompId, covered, problemsRoot, auditDates, subStats
                ));
            }
        }

        report.detachedCompetitionTrees.sort(
            Comparator.comparing((DetachedCompetitionTree t) -> t.playground)
                .thenComparing(t -> t.id, Comparator.reverseOrder())
        );
    }

    private DetachedCompetitionTree summarizeSubtree(
            Competition root,
            boolean playground,
            Map<Long, Competition> compById,
            Map<Long, List<Competition>> childrenByParentId,
            Map<Long, List<CompetitionProblem>> cpsByCompId,
            Set<Long> covered,
            Path problemsRoot,
            Map<String, Instant> auditDates,
            Map<Long, SubmissionSummary> subStats) {
        Set<Long> subtreeIds = collectReachable(root.getId(), compById, childrenByParentId);
        covered.addAll(subtreeIds);

        int problemCount = 0;
        Instant latest = null;
        for (Long cid : subtreeIds) {
            latest = maxInstant(latest, auditDates.get(auditKey(AdminAuditService.ENTITY_COMPETITION, cid)));
            List<CompetitionProblem> cps = cpsByCompId.getOrDefault(cid, Collections.emptyList());
            problemCount += cps.size();
            for (CompetitionProblem cp : cps) {
                if (cp.getProblem() != null) {
                    Long pid = cp.getProblem().getId();
                    latest = maxInstant(latest, resolveProblemDate(
                        pid, problemsRoot, auditDates, subStats.getOrDefault(pid, SubmissionSummary.EMPTY)
                    ));
                }
            }
        }

        DetachedCompetitionTree dto = new DetachedCompetitionTree();
        dto.id = root.getId();
        dto.label = root.getLabel();
        dto.playground = playground;
        dto.descendantCount = Math.max(0, subtreeIds.size() - 1);
        dto.problemCount = problemCount;
        dto.canDelete = problemCount == 0 && root.getId() != ROOT_COMPETITION_ID && root.getId() != PLAYGROUND_COMPETITION_ID;
        dto.lastActivityDate = latest;
        return dto;
    }

    private void collectOrphanProblemDirs(CleanupReport report, Path problemsRoot, Map<Long, Problem> problemById) {
        try (Stream<Path> entries = Files.list(problemsRoot)) {
            entries.filter(p -> Files.isDirectory(p) && !Files.isSymbolicLink(p)).forEach(dir -> {
                String name = dir.getFileName().toString();
                Long id = parsePositiveLong(name);
                if (id != null && !problemById.containsKey(id)) {
                    OrphanProblemDir dto = new OrphanProblemDir();
                    dto.problemId = id;
                    dto.dirName = name;
                    dto.sizeBytes = safeDirSize(dir.toFile());
                    dto.lastModifiedDate = fileModifiedInstant(dir);
                    report.orphanProblemDirs.add(dto);
                }
            });
        } catch (IOException e) {
            log.warn("Failed to scan orphan problem directories under {}", problemsRoot, e);
        }
        report.orphanProblemDirs.sort(Comparator.comparing((OrphanProblemDir d) -> d.sizeBytes).reversed());
    }

    private List<String> detectProblemIssues(Problem p, Path problemsRoot, boolean hasProblemsRoot) {
        List<String> reasons = new ArrayList<>();
        if (p.getTitle() == null || p.getTitle().trim().isEmpty()) {
            reasons.add("Blank title");
        }
        if (p.getVersion() == null || p.getVersion() <= 0) {
            reasons.add("Not submitable");
        }
        if (hasProblemsRoot) {
            Path probDir = problemsRoot.resolve(String.valueOf(p.getId()));
            boolean hasZip = Files.isRegularFile(probDir.resolve("problem.zip"));
            boolean hasExtractedDir = isNonEmptyDir(probDir.resolve("problem"));
            if (!hasZip && !hasExtractedDir) {
                reasons.add("Missing package");
            }
        }
        return reasons;
    }

    private Map<Long, SubmissionSummary> loadSubmissionSummaries() {
        Set<Long> excludedUsers = new HashSet<>(userRepository.findAdminUserIds());
        excludedUsers.add((long) UserService.AUTHOR_ID);
        Map<Long, SubmissionSummary> map = new HashMap<>();
        for (Object[] row : submissionRepository.summarizeSubmissionsByProblem(excludedUsers)) {
            Long problemId = ((Number) row[0]).longValue();
            long total = ((Number) row[1]).longValue();
            long userCount = row[2] != null ? ((Number) row[2]).longValue() : 0L;
            Instant lastUpload = row[3] instanceof ZonedDateTime ? ((ZonedDateTime) row[3]).toInstant() : null;
            map.put(problemId, new SubmissionSummary(total, userCount, lastUpload));
        }
        return map;
    }

    private Map<String, Instant> loadLatestAuditDates() {
        Map<String, Instant> map = new HashMap<>();
        for (Object[] row : adminAuditLogRepository.findLatestAuditDates()) {
            String entityType = (String) row[0];
            Long entityId = ((Number) row[1]).longValue();
            Instant dt = row[2] instanceof ZonedDateTime ? ((ZonedDateTime) row[2]).toInstant() : null;
            if (dt != null) {
                map.put(auditKey(entityType, entityId), dt);
            }
        }
        return map;
    }

    private Instant resolveProblemDate(
            Long problemId,
            Path problemsRoot,
            Map<String, Instant> auditDates,
            SubmissionSummary stats) {
        Instant diskDate = null;
        if (problemsRoot != null) {
            Path dir = problemsRoot.resolve(String.valueOf(problemId));
            Path zip = dir.resolve("problem.zip");
            if (Files.isRegularFile(zip)) {
                diskDate = fileModifiedInstant(zip);
            } else if (Files.exists(dir)) {
                diskDate = fileModifiedInstant(dir);
            }
        }
        Instant auditDate = auditDates.get(auditKey(AdminAuditService.ENTITY_PROBLEM, problemId));
        return maxInstant(maxInstant(diskDate, auditDate), stats.lastUploadDate);
    }

    private Path getProblemsRoot() {
        String workDir = applicationProperties.getWorkDir();
        if (workDir == null || workDir.trim().isEmpty()) {
            return null;
        }
        return Paths.get(workDir, "problems").toAbsolutePath().normalize();
    }

    private static Set<Long> collectReachable(
            long startId,
            Map<Long, Competition> compById,
            Map<Long, List<Competition>> childrenByParentId) {
        Set<Long> visited = new HashSet<>();
        if (!compById.containsKey(startId)) {
            return visited;
        }
        Queue<Long> queue = new ArrayDeque<>();
        queue.add(startId);
        visited.add(startId);
        while (!queue.isEmpty()) {
            Long curr = queue.poll();
            for (Competition child : childrenByParentId.getOrDefault(curr, Collections.emptyList())) {
                if (visited.add(child.getId())) {
                    queue.add(child.getId());
                }
            }
        }
        return visited;
    }

    private static String buildCompetitionPath(Competition comp, Map<Long, Competition> compById) {
        List<String> parts = new ArrayList<>();
        Set<Long> seen = new HashSet<>();
        Competition curr = comp;
        while (curr != null && seen.add(curr.getId())) {
            if (curr.getId() != ROOT_COMPETITION_ID) {
                parts.add(curr.getLabel() != null ? curr.getLabel() : ("#" + curr.getId()));
            }
            curr = curr.getParent() != null ? compById.get(curr.getParent().getId()) : null;
        }
        Collections.reverse(parts);
        if (parts.isEmpty()) {
            return comp.getLabel() != null && !comp.getLabel().trim().isEmpty()
                ? comp.getLabel()
                : ("#" + comp.getId());
        }
        return String.join(" / ", parts);
    }

    private static boolean isNonEmptyDir(Path dir) {
        if (!Files.isDirectory(dir)) {
            return false;
        }
        try (Stream<Path> s = Files.list(dir)) {
            return s.findAny().isPresent();
        } catch (IOException e) {
            return false;
        }
    }

    private static Instant fileModifiedInstant(Path path) {
        try {
            return Files.getLastModifiedTime(path).toInstant();
        } catch (IOException e) {
            return null;
        }
    }

    private static long safeDirSize(File dir) {
        try {
            return FileUtils.sizeOfDirectory(dir);
        } catch (Exception e) {
            return 0L;
        }
    }

    private static Long parsePositiveLong(String s) {
        try {
            long val = Long.parseLong(s);
            return val > 0 ? val : null;
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private static Instant maxInstant(Instant a, Instant b) {
        if (a == null) {
            return b;
        }
        if (b == null) {
            return a;
        }
        return a.isAfter(b) ? a : b;
    }

    private static String auditKey(String entityType, Long entityId) {
        return entityType + ":" + entityId;
    }

    public static final class EntityNotFoundException extends RuntimeException {
        private static final long serialVersionUID = 1L;

        public EntityNotFoundException(String message) {
            super(message);
        }
    }

    private static final class SubmissionSummary {
        static final SubmissionSummary EMPTY = new SubmissionSummary(0, 0, null);
        final long totalCount;
        final long userCount;
        final Instant lastUploadDate;

        SubmissionSummary(long totalCount, long userCount, Instant lastUploadDate) {
            this.totalCount = totalCount;
            this.userCount = userCount;
            this.lastUploadDate = lastUploadDate;
        }
    }
}
