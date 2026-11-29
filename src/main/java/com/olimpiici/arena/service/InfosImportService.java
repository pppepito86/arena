package com.olimpiici.arena.service;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

import javax.annotation.PreDestroy;

import org.apache.commons.io.FileUtils;
import org.apache.http.Header;
import org.apache.http.HttpEntity;
import org.apache.http.client.config.RequestConfig;
import org.apache.http.client.methods.CloseableHttpResponse;
import org.apache.http.client.methods.HttpGet;
import org.apache.http.impl.client.CloseableHttpClient;
import org.apache.http.impl.client.HttpClients;
import org.apache.http.impl.conn.PoolingHttpClientConnectionManager;
import org.apache.http.util.EntityUtils;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.cache.CacheManager;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import com.olimpiici.arena.config.ApplicationProperties;
import com.olimpiici.arena.domain.Competition;
import com.olimpiici.arena.domain.CompetitionProblem;
import com.olimpiici.arena.domain.Problem;
import com.olimpiici.arena.repository.CompetitionProblemRepository;
import com.olimpiici.arena.repository.CompetitionRepository;
import com.olimpiici.arena.repository.ProblemRepository;
import com.olimpiici.arena.service.dto.InfosAnnouncementDTO;
import com.olimpiici.arena.service.dto.InfosImportDTOs.ImportProblemRequest;
import com.olimpiici.arena.service.dto.InfosImportDTOs.ImportProblemResult;
import com.olimpiici.arena.service.dto.InfosImportDTOs.SubmitAuthorsResult;
import com.olimpiici.arena.service.util.InfosHtmlParser;
import com.olimpiici.arena.service.util.ProblemZipUtils;

/**
 * Crawls competition announcements from INFOS ({@code https://infos.infosbg.com})
 * and imports selected problem ZIPs directly into Arena's competition tree.
 * <p>
 * Intentionally NOT class-level {@code @Transactional} so network I/O and ZIP
 * extraction never hold database connections open.
 */
@Service
public class InfosImportService {

    public static final String DEFAULT_INFOS_BASE_URL = "https://infos.infosbg.com";

    private static final int MAX_REDIRECTS = 3;
    private static final int MAX_TITLE_LENGTH = 255;
    private static final int MAX_SUBDIR_DEPTH = 5;

    private final Logger log = LoggerFactory.getLogger(InfosImportService.class);

    private final CompetitionRepository competitionRepository;
    private final CompetitionProblemRepository competitionProblemRepository;
    private final ProblemRepository problemRepository;
    private final ProblemService problemService;
    private final CompetitionProblemService competitionProblemService;
    private final AdminAuditService adminAuditService;
    private final ApplicationProperties applicationProperties;
    private final TransactionTemplate transactionTemplate;
    private final CloseableHttpClient httpClient;

    @Autowired(required = false)
    private CacheManager cacheManager;

    private final Object importTreeLock = new Object();
    private volatile URI infosBaseUri = URI.create(DEFAULT_INFOS_BASE_URL);

    public InfosImportService(
            CompetitionRepository competitionRepository,
            CompetitionProblemRepository competitionProblemRepository,
            ProblemRepository problemRepository,
            ProblemService problemService,
            CompetitionProblemService competitionProblemService,
            AdminAuditService adminAuditService,
            ApplicationProperties applicationProperties,
            PlatformTransactionManager transactionManager) {
        this.competitionRepository = competitionRepository;
        this.competitionProblemRepository = competitionProblemRepository;
        this.problemRepository = problemRepository;
        this.problemService = problemService;
        this.competitionProblemService = competitionProblemService;
        this.adminAuditService = adminAuditService;
        this.applicationProperties = applicationProperties;
        this.transactionTemplate = new TransactionTemplate(transactionManager);
        this.httpClient = createSharedHttpClient();
    }

    @PreDestroy
    public void destroy() {
        try {
            httpClient.close();
        } catch (IOException e) {
            log.debug("Error closing INFOS HTTP client", e);
        }
    }

    void configureForTests(String baseUrl) {
        this.infosBaseUri = URI.create(baseUrl.replaceAll("/+$", ""));
    }

    /**
     * Fetches competition announcements from INFOS {@code /home} or a pasted
     * INFOS {@code /home/...}, {@code /contests/...}, or {@code /schools/...} URL.
     */
    public List<InfosAnnouncementDTO> fetchAnnouncements(String customUrl) throws IOException {
        URI uri = validateInfosPageUrl(
            customUrl != null && !customUrl.trim().isEmpty() ? customUrl : infosBaseUri + "/home"
        );
        FetchedHtml fetched = fetchHtml(uri);
        String finalPath = normalizePath(fetched.finalUri.getPath());
        if ("/".equals(finalPath) || "/home".equals(finalPath) || finalPath.startsWith("/home/")) {
            return InfosHtmlParser.parseHomePage(fetched.html, infosBaseUri.toString());
        }
        return InfosHtmlParser.parseContestPage(fetched.html, infosBaseUri.toString(), null);
    }

    /**
     * Fetches a linked INFOS contest/school page and returns the matching round (when
     * {@code preferredTitle} matches one) or all rounds with problem archives.
     */
    public List<InfosAnnouncementDTO> fetchContestPage(String contestUrl, String preferredTitle) throws IOException {
        FetchedHtml fetched = fetchHtml(validateInfosPageUrl(contestUrl));
        return InfosHtmlParser.parseContestPage(fetched.html, infosBaseUri.toString(), preferredTitle);
    }

    /**
     * Imports a single problem ZIP from INFOS into {@code request.competitionId}, walking
     * {@code request.subdirPath} to reuse or create nested subdirectories (e.g. {@code ["A", "2026"]}).
     * <p>
     * Skips worker cache eviction (new IDs aren't cached) and defers author submissions to
     * {@link #submitAuthors(List)} so the grading worker lock cannot block imports.
     */
    public ImportProblemResult importProblem(ImportProblemRequest request) throws IOException {
        if (request == null || request.competitionId == null) {
            throw new IllegalArgumentException("Target competitionId is required");
        }
        String title = request.title != null ? request.title.trim() : "";
        if (title.isEmpty() || title.length() > MAX_TITLE_LENGTH) {
            throw new IllegalArgumentException("Problem title must be between 1 and " + MAX_TITLE_LENGTH + " characters");
        }
        List<String> subdirPath = sanitizeSubdirPath(request.subdirPath);
        URI zipUri = validateInfosZipUrl(request.zipUrl);

        if (!competitionRepository.existsById(request.competitionId)) {
            throw new CompetitionNotFoundException("Competition not found: " + request.competitionId);
        }

        // 1. Download ZIP outside any DB transaction so network failures never leave orphan rows
        Path tempZip = downloadZipToTempFile(zipUri);
        try {
            // 2. Quick structural check before touching the DB
            try (ProblemZipUtils.OpenedZip opened = ProblemZipUtils.openZipFile(tempZip.toFile())) {
                if (ProblemZipUtils.listFileEntries(opened).isEmpty()) {
                    throw new IOException("Downloaded INFOS archive is empty: " + zipUri);
                }
            }

            // 3. Synchronized short transaction: reuse/create subdirPath, create Problem + CompetitionProblem
            CreatedEntities created;
            synchronized (importTreeLock) {
                created = transactionTemplate.execute(status -> {
                    Competition targetComp = competitionRepository.findById(request.competitionId)
                        .orElseThrow(() -> new CompetitionNotFoundException("Competition not found: " + request.competitionId));

                    List<Long> newlyCreatedCompIds = new ArrayList<>();
                    for (String segment : subdirPath) {
                        List<Competition> existingChildren = competitionRepository.findByParent(targetComp);
                        Optional<Competition> match = existingChildren.stream()
                            .filter(c -> c.getLabel() != null && c.getLabel().trim().equalsIgnoreCase(segment))
                            .findFirst();
                        if (match.isPresent()) {
                            targetComp = match.get();
                        } else {
                            Competition child = new Competition();
                            child.setLabel(segment);
                            child.setParent(targetComp);
                            child.setOrder(nextOrder(existingChildren, Competition::getOrder));
                            targetComp = competitionRepository.save(child);
                            newlyCreatedCompIds.add(targetComp.getId());
                        }
                    }

                    int nextProblemOrder = nextOrder(
                        competitionProblemRepository.findByCompetition(targetComp),
                        CompetitionProblem::getOrder
                    );

                    Problem problem = new Problem();
                    problem.setTitle(title);
                    problem = problemRepository.save(problem);

                    CompetitionProblem cp = new CompetitionProblem();
                    cp.setCompetition(targetComp);
                    cp.setProblem(problem);
                    cp.setOrder(nextProblemOrder);
                    cp = competitionProblemRepository.save(cp);

                    return new CreatedEntities(problem.getId(), cp.getId(), targetComp.getId(), newlyCreatedCompIds);
                });
                CompetitionService.evictCompetitionTreeCache(cacheManager);
            }

            // 4. Extract & stage ZIP on disk; roll back created rows + workdir if extraction fails
            try (InputStream fis = Files.newInputStream(tempZip)) {
                problemService.replaceProblemZip(created.problemId, fis);
            } catch (IOException | RuntimeException e) {
                cleanupCreatedEntities(created);
                throw e;
            }

            adminAuditService.log(
                "problem.import_infos",
                AdminAuditService.ENTITY_PROBLEM,
                created.problemId,
                title,
                zipUri.toString(),
                Collections.emptyList()
            );

            ImportProblemResult result = new ImportProblemResult();
            result.problemId = created.problemId;
            result.competitionProblemId = created.competitionProblemId;
            result.targetCompetitionId = created.targetCompetitionId;
            result.resolvedPath = String.join(" / ", subdirPath);
            return result;
        } finally {
            Files.deleteIfExists(tempZip);
        }
    }

    /**
     * Enqueues author solutions for a batch of imported {@link CompetitionProblem} IDs.
     */
    public SubmitAuthorsResult submitAuthors(List<Long> competitionProblemIds) {
        SubmitAuthorsResult result = new SubmitAuthorsResult();
        if (competitionProblemIds == null || competitionProblemIds.isEmpty()) {
            return result;
        }
        Set<Long> uniqueIds = competitionProblemIds.stream()
            .filter(id -> id != null)
            .collect(Collectors.toCollection(LinkedHashSet::new));

        for (Long cpId : uniqueIds) {
            try {
                if (!competitionProblemRepository.existsById(cpId)) {
                    result.errors.add("CompetitionProblem " + cpId + " not found");
                } else if (competitionProblemService.submitAuthorsIfNeeded(cpId)) {
                    result.submittedCount++;
                } else {
                    result.skippedCount++;
                }
            } catch (Exception e) {
                log.error("Failed to submit author solution for competitionProblem {}", cpId, e);
                result.errors.add("CompetitionProblem " + cpId + ": " + e.getMessage());
            }
        }
        return result;
    }

    URI validateInfosPageUrl(String rawUrl) {
        URI uri = InfosHtmlParser.resolveSafeUri(rawUrl, infosBaseUri, false);
        if (uri == null) {
            throw new IllegalArgumentException("Invalid or disallowed INFOS URL: " + rawUrl);
        }
        String path = normalizePath(uri.getPath());
        boolean allowed = "/".equals(path)
            || "/home".equals(path)
            || path.startsWith("/home/")
            || path.startsWith("/contests/")
            || path.startsWith("/schools/");
        if (!allowed) {
            throw new IllegalArgumentException("Only INFOS /home, /contests/, and /schools/ URLs are supported: " + rawUrl);
        }
        return uri;
    }

    URI validateInfosZipUrl(String rawUrl) {
        URI uri = InfosHtmlParser.resolveSafeUri(rawUrl, infosBaseUri, true);
        if (uri == null) {
            throw new IllegalArgumentException("Invalid or disallowed INFOS ZIP URL: " + rawUrl);
        }
        String path = normalizePath(uri.getPath());
        if (!path.toLowerCase(Locale.ROOT).endsWith(".zip")) {
            throw new IllegalArgumentException("Only INFOS .zip archive URLs are allowed: " + rawUrl);
        }
        boolean onMainHost = uri.getHost().equalsIgnoreCase(infosBaseUri.getHost());
        if (onMainHost && !path.startsWith("/files/")) {
            throw new IllegalArgumentException("Only INFOS /files/.../*.zip URLs are allowed: " + rawUrl);
        }
        return uri;
    }

    private FetchedHtml fetchHtml(URI uri) throws IOException {
        return executeWithRedirects(uri, false, (finalUri, entity) ->
            new FetchedHtml(EntityUtils.toString(entity, StandardCharsets.UTF_8), finalUri)
        );
    }

    private Path downloadZipToTempFile(URI initialUri) throws IOException {
        Path tempFile = Files.createTempFile("infos-import-", ".zip");
        try {
            return executeWithRedirects(initialUri, true, (finalUri, entity) -> {
                try (InputStream in = entity.getContent()) {
                    Files.copy(in, tempFile, StandardCopyOption.REPLACE_EXISTING);
                }
                return tempFile;
            });
        } catch (IOException | RuntimeException e) {
            Files.deleteIfExists(tempFile);
            throw e;
        }
    }

    private <T> T executeWithRedirects(URI initialUri, boolean allowArchiveHosts, ResponseConsumer<T> consumer)
            throws IOException {
        URI current = initialUri;
        for (int hop = 0; hop <= MAX_REDIRECTS; hop++) {
            HttpGet get = new HttpGet(current);
            get.setHeader("User-Agent", "Arena-INFOS-Importer/1.0");
            try (CloseableHttpResponse response = httpClient.execute(get)) {
                int status = response.getStatusLine().getStatusCode();
                if (status == 301 || status == 302 || status == 303 || status == 307 || status == 308) {
                    Header location = response.getFirstHeader("Location");
                    EntityUtils.consumeQuietly(response.getEntity());
                    if (location == null || location.getValue() == null || hop == MAX_REDIRECTS) {
                        throw new IOException("Invalid or excessive redirect from " + current);
                    }
                    URI next = InfosHtmlParser.resolveSafeUri(location.getValue(), current, infosBaseUri, allowArchiveHosts);
                    if (next == null) {
                        throw new IOException("Disallowed redirect target: " + location.getValue());
                    }
                    current = next;
                    continue;
                }
                if (status < 200 || status >= 300 || response.getEntity() == null) {
                    EntityUtils.consumeQuietly(response.getEntity());
                    throw new IOException("INFOS returned HTTP " + status + " for " + current);
                }
                return consumer.consume(current, response.getEntity());
            }
        }
        throw new IOException("Failed to fetch " + initialUri);
    }

    private void cleanupCreatedEntities(CreatedEntities created) {
        synchronized (importTreeLock) {
            try {
                transactionTemplate.execute(status -> {
                    if (created.competitionProblemId != null && competitionProblemRepository.existsById(created.competitionProblemId)) {
                        competitionProblemRepository.deleteById(created.competitionProblemId);
                    }
                    if (created.problemId != null && problemRepository.existsById(created.problemId)) {
                        problemRepository.deleteById(created.problemId);
                    }
                    for (int i = created.newlyCreatedCompetitionIds.size() - 1; i >= 0; i--) {
                        Long compId = created.newlyCreatedCompetitionIds.get(i);
                        competitionRepository.findById(compId).ifPresent(comp -> {
                            if (competitionProblemRepository.findByCompetition(comp).isEmpty()
                                    && competitionRepository.findByParent(comp).isEmpty()) {
                                competitionRepository.deleteById(compId);
                            }
                        });
                    }
                    return null;
                });
                CompetitionService.evictCompetitionTreeCache(cacheManager);
            } catch (Exception cleanupEx) {
                log.error("Failed to roll back DB entities for problem {} after ZIP error", created.problemId, cleanupEx);
            }
        }
        if (created.problemId != null && applicationProperties.getWorkDir() != null) {
            File problemDir = Paths.get(applicationProperties.getWorkDir(), "problems", String.valueOf(created.problemId)).toFile();
            FileUtils.deleteQuietly(problemDir);
        }
    }

    private List<String> sanitizeSubdirPath(List<String> rawPath) {
        if (rawPath == null || rawPath.isEmpty()) {
            return Collections.emptyList();
        }
        List<String> cleaned = rawPath.stream()
            .filter(s -> s != null && !s.trim().isEmpty())
            .map(String::trim)
            .collect(Collectors.toList());
        if (cleaned.size() > MAX_SUBDIR_DEPTH || cleaned.stream().anyMatch(s -> s.length() > MAX_TITLE_LENGTH)) {
            throw new IllegalArgumentException("Invalid subdirPath");
        }
        return cleaned;
    }

    private static CloseableHttpClient createSharedHttpClient() {
        PoolingHttpClientConnectionManager cm = new PoolingHttpClientConnectionManager();
        cm.setMaxTotal(20);
        cm.setDefaultMaxPerRoute(8);
        RequestConfig config = RequestConfig.custom()
            .setConnectTimeout(15_000)
            .setSocketTimeout(60_000)
            .setConnectionRequestTimeout(15_000)
            .build();
        return HttpClients.custom()
            .setConnectionManager(cm)
            .setDefaultRequestConfig(config)
            .disableRedirectHandling()
            .build();
    }

    private static <T> int nextOrder(Collection<T> existing, Function<T, Integer> orderExtractor) {
        return existing.stream()
            .map(orderExtractor)
            .filter(o -> o != null)
            .mapToInt(Integer::intValue)
            .max()
            .orElse(-1) + 1;
    }

    private static String normalizePath(String path) {
        return (path == null || path.isEmpty()) ? "/" : path;
    }

    @FunctionalInterface
    private interface ResponseConsumer<T> {
        T consume(URI finalUri, HttpEntity entity) throws IOException;
    }

    public static final class CompetitionNotFoundException extends RuntimeException {
        private static final long serialVersionUID = 1L;

        public CompetitionNotFoundException(String message) {
            super(message);
        }
    }

    private static final class FetchedHtml {
        final String html;
        final URI finalUri;

        FetchedHtml(String html, URI finalUri) {
            this.html = html;
            this.finalUri = finalUri;
        }
    }

    private static final class CreatedEntities {
        final Long problemId;
        final Long competitionProblemId;
        final Long targetCompetitionId;
        final List<Long> newlyCreatedCompetitionIds;

        CreatedEntities(Long problemId, Long competitionProblemId, Long targetCompetitionId, List<Long> newlyCreatedCompetitionIds) {
            this.problemId = problemId;
            this.competitionProblemId = competitionProblemId;
            this.targetCompetitionId = targetCompetitionId;
            this.newlyCreatedCompetitionIds = newlyCreatedCompetitionIds;
        }
    }
}
