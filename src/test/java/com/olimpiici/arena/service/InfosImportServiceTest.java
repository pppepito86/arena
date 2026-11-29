package com.olimpiici.arena.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicLong;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.SimpleTransactionStatus;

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
import com.sun.net.httpserver.HttpServer;

public class InfosImportServiceTest {

    @Mock
    private CompetitionRepository competitionRepository;
    @Mock
    private CompetitionProblemRepository competitionProblemRepository;
    @Mock
    private ProblemRepository problemRepository;
    @Mock
    private ProblemService problemService;
    @Mock
    private CompetitionProblemService competitionProblemService;
    @Mock
    private AdminAuditService adminAuditService;
    @Mock
    private ApplicationProperties applicationProperties;
    @Mock
    private PlatformTransactionManager transactionManager;

    private InfosImportService service;
    private HttpServer server;
    private String baseUrl;

    @Before
    public void setUp() throws Exception {
        MockitoAnnotations.initMocks(this);
        when(transactionManager.getTransaction(any(TransactionDefinition.class)))
            .thenAnswer(inv -> new SimpleTransactionStatus());
        when(applicationProperties.getWorkDir()).thenReturn("/tmp/arena-test");

        service = new InfosImportService(
            competitionRepository,
            competitionProblemRepository,
            problemRepository,
            problemService,
            competitionProblemService,
            adminAuditService,
            applicationProperties,
            transactionManager
        );

        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        baseUrl = "http://127.0.0.1:" + server.getAddress().getPort();
    }

    @After
    public void tearDown() {
        if (service != null) {
            service.destroy();
        }
        if (server != null) {
            server.stop(0);
        }
    }

    @Test
    public void testUrlValidation_RejectsNonInfosHostsAndTraversal() {
        assertThatThrownBy(() -> service.validateInfosPageUrl("https://evil.example.com/home"))
            .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> service.validateInfosPageUrl("https://infos.infosbg.com/homefoo"))
            .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> service.validateInfosPageUrl("https://infos.infosbg.com/admin"))
            .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> service.validateInfosZipUrl("https://infos.infosbg.com/files/../etc/passwd.zip"))
            .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> service.validateInfosZipUrl("https://infos.infosbg.com/files/Contests/ETI/2026/A/statements/a.pdf"))
            .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> service.validateInfosZipUrl("https://evil.example.com/files/a.zip"))
            .isInstanceOf(IllegalArgumentException.class);

        assertThat(service.validateInfosPageUrl("http://infos.infosbg.com/home").toString())
            .isEqualTo("https://infos.infosbg.com/home");
        assertThat(service.validateInfosPageUrl("https://infos.infosbg.com").getPath()).isEqualTo("");
        assertThat(service.validateInfosPageUrl("/contests/NOI/2026").toString())
            .isEqualTo("https://infos.infosbg.com/contests/NOI/2026");
        assertThat(service.validateInfosZipUrl("https://infos.infosbg.com/files/Contests/ETI/2026/A/problems/bitmax.zip").getPath())
            .isEqualTo("/files/Contests/ETI/2026/A/problems/bitmax.zip");
        assertThat(service.validateInfosZipUrl("https://infos-archive.infosbg.com/Contests/ETI/2026/A/problems/bitmax.zip").getHost())
            .isEqualTo("infos-archive.infosbg.com");
    }

    @Test
    public void testFetchAnnouncementsAndContestPage_FollowsRedirectsAndParsesLinkedMaterials() throws Exception {
        String homeHtml = "<html><body><article><div class='card'><div class='card-body'>"
            + "<h5 class='card-title'>НОИ 2026</h5>"
            + "<span class='card-text'><span><b>Материали:</b> <a href='/contests/NOI/2026'>тук</a></span></span>"
            + "</div></div></article></body></html>";
        String contestHtml = "<html><body><article><div class='card'><div class='card-body'>"
            + "<h5 class='card-title'>НОИ 2026</h5>"
            + "<span class='card-text'><span class='materials'>"
            + "<a href='/files/Contests/NOI-3/2026/day1/AB/problems/madcows.zip'>madcows</a>"
            + "</span></span></div></div></article></body></html>";

        server.createContext("/home", exchange -> {
            byte[] bytes = homeHtml.getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(200, bytes.length);
            try (OutputStream os = exchange.getResponseBody()) {
                os.write(bytes);
            }
        });
        server.createContext("/contests/NOI/2026", exchange -> {
            byte[] bytes = contestHtml.getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(200, bytes.length);
            try (OutputStream os = exchange.getResponseBody()) {
                os.write(bytes);
            }
        });
        server.start();
        service.configureForTests(baseUrl);

        List<InfosAnnouncementDTO> homeList = service.fetchAnnouncements(null);
        assertThat(homeList).hasSize(1);
        assertThat(homeList.get(0).materialsUrl).isEqualTo(baseUrl + "/contests/NOI/2026");

        List<InfosAnnouncementDTO> contestList = service.fetchContestPage(homeList.get(0).materialsUrl, "НОИ 2026");
        assertThat(contestList).hasSize(1);
        assertThat(contestList.get(0).groups.get(0).label).isEqualTo("AB");
        assertThat(contestList.get(0).groups.get(0).problems.get(0).title).isEqualTo("madcows");
    }

    @Test
    public void testImportProblem_FollowsRedirectReusesGroupCreatesYearSubdirAndDefersAuthorSubmission() throws Exception {
        Map<String, String> entries = new LinkedHashMap<>();
        entries.put("grade.properties", "time=1\nmemory=256\n");
        entries.put("tests/p.01.in", "1\n");
        entries.put("tests/p.01.sol", "1\n");
        byte[] zipBytes = buildZipBytes(entries);

        server.createContext("/files/Contests/ETI/2026/A/problems/bitmax.zip", exchange -> {
            // Percent-encoded Location (like Flask's redirect() to infos-archive.infosbg.com)
            exchange.getResponseHeaders().add("Location", baseUrl + "/storage/bitmax%20%5Bv1%5D.zip");
            exchange.sendResponseHeaders(302, -1);
            exchange.close();
        });
        server.createContext("/storage/", exchange -> {
            if (!"/storage/bitmax%20%5Bv1%5D.zip".equals(exchange.getRequestURI().getRawPath())) {
                exchange.sendResponseHeaders(404, -1);
                exchange.close();
                return;
            }
            exchange.sendResponseHeaders(200, zipBytes.length);
            try (OutputStream os = exchange.getResponseBody()) {
                os.write(zipBytes);
            }
        });
        server.start();
        service.configureForTests(baseUrl);

        Competition parent = new Competition();
        parent.setId(100L);
        parent.setLabel("Есенен турнир");

        Competition existingGroupA = new Competition();
        existingGroupA.setId(101L);
        existingGroupA.setLabel("A");
        existingGroupA.setParent(parent);
        existingGroupA.setOrder(0);

        AtomicLong idGen = new AtomicLong(500L);
        when(competitionRepository.existsById(100L)).thenReturn(true);
        when(competitionRepository.findById(100L)).thenReturn(Optional.of(parent));
        when(competitionRepository.findByParent(parent)).thenReturn(Collections.singletonList(existingGroupA));
        when(competitionRepository.findByParent(existingGroupA)).thenReturn(Collections.emptyList());
        when(competitionRepository.save(any(Competition.class))).thenAnswer(inv -> {
            Competition c = inv.getArgument(0);
            c.setId(102L);
            return c;
        });
        when(competitionProblemRepository.findByCompetition(any(Competition.class))).thenReturn(Collections.emptyList());
        when(problemRepository.save(any(Problem.class))).thenAnswer(inv -> {
            Problem p = inv.getArgument(0);
            p.setId(idGen.incrementAndGet());
            return p;
        });
        when(competitionProblemRepository.save(any(CompetitionProblem.class))).thenAnswer(inv -> {
            CompetitionProblem cp = inv.getArgument(0);
            cp.setId(idGen.incrementAndGet());
            return cp;
        });

        ImportProblemRequest req = new ImportProblemRequest();
        req.competitionId = 100L;
        req.subdirPath = Arrays.asList("a", "2026"); // reuses existing "A", creates "2026" under it
        req.title = "bitmax";
        req.zipUrl = baseUrl + "/files/Contests/ETI/2026/A/problems/bitmax.zip";

        ImportProblemResult result = service.importProblem(req);

        assertThat(result.problemId).isEqualTo(501L);
        assertThat(result.competitionProblemId).isEqualTo(502L);
        assertThat(result.targetCompetitionId).isEqualTo(102L);
        assertThat(result.resolvedPath).isEqualTo("a / 2026");

        // Existing group "A" was reused; only "2026" was created under "A"
        verify(competitionRepository, times(1)).save(any(Competition.class));
        verify(problemService).replaceProblemZip(eq(501L), any());
        verify(competitionProblemService, never()).submitAuthorsIfNeeded(anyLong());
    }

    @Test
    public void testImportProblem_DownloadFailureCreatesNoOrphanDbRows() throws Exception {
        server.createContext("/files/Contests/ETI/2026/A/problems/missing.zip", exchange -> {
            exchange.sendResponseHeaders(404, -1);
            exchange.close();
        });
        server.start();
        service.configureForTests(baseUrl);

        when(competitionRepository.existsById(100L)).thenReturn(true);

        ImportProblemRequest req = new ImportProblemRequest();
        req.competitionId = 100L;
        req.title = "missing";
        req.zipUrl = baseUrl + "/files/Contests/ETI/2026/A/problems/missing.zip";

        assertThatThrownBy(() -> service.importProblem(req))
            .isInstanceOf(IOException.class)
            .hasMessageContaining("HTTP 404");

        verify(problemRepository, never()).save(any(Problem.class));
        verify(competitionProblemRepository, never()).save(any(CompetitionProblem.class));
    }

    @Test
    public void testImportProblem_ExtractionFailureRollsBackCreatedRowsAndNewEmptySubdir() throws Exception {
        Map<String, String> entries = new LinkedHashMap<>();
        entries.put("../escape.txt", "evil");
        byte[] zipBytes = buildZipBytes(entries);

        server.createContext("/files/Contests/ETI/2026/A/problems/evil.zip", exchange -> {
            exchange.sendResponseHeaders(200, zipBytes.length);
            try (OutputStream os = exchange.getResponseBody()) {
                os.write(zipBytes);
            }
        });
        server.start();
        service.configureForTests(baseUrl);

        Competition parent = new Competition();
        parent.setId(100L);
        Competition newYear = new Competition();
        newYear.setId(105L);
        newYear.setLabel("2026");

        when(competitionRepository.existsById(100L)).thenReturn(true);
        when(competitionRepository.findById(100L)).thenReturn(Optional.of(parent));
        when(competitionRepository.findByParent(parent)).thenReturn(Collections.emptyList());
        when(competitionRepository.save(any(Competition.class))).thenReturn(newYear);
        when(competitionRepository.findById(105L)).thenReturn(Optional.of(newYear));
        when(competitionRepository.findByParent(newYear)).thenReturn(Collections.emptyList());
        when(competitionProblemRepository.findByCompetition(newYear)).thenReturn(Collections.emptyList());
        when(problemRepository.save(any(Problem.class))).thenAnswer(inv -> {
            Problem p = inv.getArgument(0);
            p.setId(700L);
            return p;
        });
        when(competitionProblemRepository.save(any(CompetitionProblem.class))).thenAnswer(inv -> {
            CompetitionProblem cp = inv.getArgument(0);
            cp.setId(701L);
            return cp;
        });
        when(competitionProblemRepository.existsById(701L)).thenReturn(true);
        when(problemRepository.existsById(700L)).thenReturn(true);
        doThrow(new IOException("Zip-Slip")).when(problemService).replaceProblemZip(eq(700L), any());

        ImportProblemRequest req = new ImportProblemRequest();
        req.competitionId = 100L;
        req.subdirPath = Collections.singletonList("2026");
        req.title = "evil";
        req.zipUrl = baseUrl + "/files/Contests/ETI/2026/A/problems/evil.zip";

        assertThatThrownBy(() -> service.importProblem(req))
            .isInstanceOf(IOException.class)
            .hasMessageContaining("Zip-Slip");

        verify(competitionProblemRepository).deleteById(701L);
        verify(problemRepository).deleteById(700L);
        verify(competitionRepository).deleteById(105L);
    }

    @Test
    public void testSubmitAuthors_SubmitsPresentSkipsMissingAndDeduplicates() throws Exception {
        when(competitionProblemRepository.existsById(100L)).thenReturn(true);
        when(competitionProblemRepository.existsById(200L)).thenReturn(true);
        when(competitionProblemService.submitAuthorsIfNeeded(100L)).thenReturn(true);
        when(competitionProblemService.submitAuthorsIfNeeded(200L)).thenReturn(false);

        SubmitAuthorsResult res = service.submitAuthors(Arrays.asList(100L, 100L, 200L));

        assertThat(res.submittedCount).isEqualTo(1);
        assertThat(res.skippedCount).isEqualTo(1);
        assertThat(res.errors).isEmpty();
        verify(competitionProblemService, times(1)).submitAuthorsIfNeeded(100L);
        verify(competitionProblemService, times(1)).submitAuthorsIfNeeded(200L);
    }

    private byte[] buildZipBytes(Map<String, String> entries) throws IOException {
        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        try (ZipOutputStream zos = new ZipOutputStream(baos)) {
            for (Map.Entry<String, String> e : entries.entrySet()) {
                zos.putNextEntry(new ZipEntry(e.getKey()));
                zos.write(e.getValue().getBytes(StandardCharsets.UTF_8));
                zos.closeEntry();
            }
        }
        return baos.toByteArray();
    }
}
