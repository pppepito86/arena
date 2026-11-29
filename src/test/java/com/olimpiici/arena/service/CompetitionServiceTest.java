package com.olimpiici.arena.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.junit.Before;
import org.junit.Test;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;
import org.springframework.cache.concurrent.ConcurrentMapCacheManager;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.test.util.ReflectionTestUtils;

import com.olimpiici.arena.domain.Competition;
import com.olimpiici.arena.domain.CompetitionProblem;
import com.olimpiici.arena.domain.Problem;
import com.olimpiici.arena.domain.Submission;
import com.olimpiici.arena.domain.User;
import com.olimpiici.arena.domain.UserPoints;
import com.olimpiici.arena.repository.CompetitionProblemRepository;
import com.olimpiici.arena.repository.CompetitionRepository;
import com.olimpiici.arena.repository.ProblemRepository;
import com.olimpiici.arena.repository.SubmissionRepository;
import com.olimpiici.arena.repository.UserRepository;
import com.olimpiici.arena.service.dto.CompetitionDTO;
import com.olimpiici.arena.service.dto.CompetitionProblemDTO;
import com.olimpiici.arena.service.dto.ProblemDTO;
import com.olimpiici.arena.service.mapper.CompetitionMapper;
import com.olimpiici.arena.service.mapper.CompetitionProblemMapper;
import com.olimpiici.arena.service.mapper.ProblemMapper;
import com.olimpiici.arena.service.mapper.SubmissionMapper;

public class CompetitionServiceTest {

    @Mock
    private CompetitionRepository competitionRepository;
    @Mock
    private CompetitionProblemRepository competitionProblemRepository;
    @Mock
    private SubmissionRepository submissionRepository;
    @Mock
    private CompetitionMapper competitionMapper;
    @Mock
    private ProblemMapper problemMapper;
    @Mock
    private CompetitionProblemMapper competitionProblemMapper;
    @Mock
    private SubmissionMapper submissionMapper;
    @Mock
    private UserRepository userRepository;
    @Mock
    private ProblemRepository problemRepository;

    private CompetitionService competitionService;

    @Before
    public void setup() {
        MockitoAnnotations.initMocks(this);
        competitionService = new CompetitionService();
        ReflectionTestUtils.setField(competitionService, "competitionRepository", competitionRepository);
        ReflectionTestUtils.setField(competitionService, "competitionProblemRepository", competitionProblemRepository);
        ReflectionTestUtils.setField(competitionService, "submissionRepository", submissionRepository);
        ReflectionTestUtils.setField(competitionService, "competitionMapper", competitionMapper);
        ReflectionTestUtils.setField(competitionService, "problemMapper", problemMapper);
        ReflectionTestUtils.setField(competitionService, "competitionProblemMapper", competitionProblemMapper);
        ReflectionTestUtils.setField(competitionService, "submissionMapper", submissionMapper);
        ReflectionTestUtils.setField(competitionService, "userRepository", userRepository);
        ReflectionTestUtils.setField(competitionService, "problemRepository", problemRepository);
    }

    @Test
    public void testFindPathFromRoot() {
        Competition root = new Competition();
        root.setId(1L);
        Competition child = new Competition();
        child.setId(2L);
        child.setParent(root);

        CompetitionDTO rootDto = new CompetitionDTO();
        rootDto.setId(1L);
        CompetitionDTO childDto = new CompetitionDTO();
        childDto.setId(2L);
        childDto.setParentId(1L);

        when(competitionRepository.findById(2L)).thenReturn(Optional.of(child));
        when(competitionRepository.findById(1L)).thenReturn(Optional.of(root));

        when(competitionMapper.toDto(any(Competition.class))).thenReturn(childDto, rootDto);

        List<CompetitionDTO> path = competitionService.findPathFromRoot(2L);

        assertThat(path).hasSize(2);
        assertThat(path.get(0).getId()).isEqualTo(1L);
        assertThat(path.get(1).getId()).isEqualTo(2L);
    }

    @Test
    public void testFindPointsForCompetitionProblem() {
        User user = new User();
        CompetitionProblem cp = new CompetitionProblem();

        Submission s1 = new Submission();
        s1.setPoints(20);
        Submission s2 = new Submission();
        s2.setPoints(50);

        when(submissionRepository.findByCompetitionProblemAndUser(cp, user))
            .thenReturn(Arrays.asList(s1, s2));

        Integer points = competitionService.findPointsForCompetitionProblem(user, cp);

        assertThat(points).isEqualTo(50);
    }

    @Test
    public void testFindTotalPoints() {
        User user = new User();
        CompetitionProblem cp1 = new CompetitionProblem();
        cp1.setId(1L);
        CompetitionProblem cp2 = new CompetitionProblem();
        cp2.setId(2L);

        Submission s1 = new Submission();
        s1.setCompetitionProblem(cp1);
        s1.setPoints(30);

        Submission s2 = new Submission();
        s2.setCompetitionProblem(cp2);
        s2.setPoints(40);

        when(submissionRepository.findByUser(user)).thenReturn(Arrays.asList(s1, s2));

        Integer total = competitionService.findTotalPoints(user);

        assertThat(total).isEqualTo(70);
    }

    @Test
    public void testFindStandings_RootOptimized() {
        ZonedDateTime from = ZonedDateTime.now();
        Pageable pageable = PageRequest.of(0, 10);

        Object[] row = new Object[] { BigInteger.valueOf(1L), "Fn", "Ln", BigDecimal.valueOf(100.0), "{}" };
        List<Object[]> rawList = new ArrayList<>();
        rawList.add(row);

        when(competitionRepository.getRootStandings(from, 0, 10))
            .thenReturn(rawList);
        when(competitionRepository.getRootStandingsSize(from)).thenReturn(1);

        Page<UserPoints> standings = competitionService.findStandings(1L, pageable, from, null);

        assertThat(standings.getTotalElements()).isEqualTo(1);
        assertThat(standings.getContent().get(0).userId).isEqualTo(1L);
        assertThat(standings.getContent().get(0).points).isEqualTo(100);
    }

    @Test
    public void testFindStandings_HandlesByteArrays() {
        // This test simulates the case where the DB driver returns byte arrays (e.g., MySQL JSON or BLOB)
        // instead of Strings, which was causing ClassCastException.
        ZonedDateTime from = ZonedDateTime.now();
        Pageable pageable = PageRequest.of(0, 10);

        byte[] fnBytes = "FnBytes".getBytes(java.nio.charset.StandardCharsets.UTF_8);
        byte[] lnBytes = "LnBytes".getBytes(java.nio.charset.StandardCharsets.UTF_8);
        byte[] jsonBytes = "{\"1\":10}".getBytes(java.nio.charset.StandardCharsets.UTF_8);

        Object[] row = new Object[] {
            BigInteger.valueOf(1L),
            fnBytes,
            lnBytes,
            BigDecimal.valueOf(100.0),
            jsonBytes
        };
        List<Object[]> rawList = new ArrayList<>();
        rawList.add(row);

        when(competitionRepository.getRootStandings(from, 0, 10))
            .thenReturn(rawList);
        when(competitionRepository.getRootStandingsSize(from)).thenReturn(1);

        Page<UserPoints> standings = competitionService.findStandings(1L, pageable, from, null);

        assertThat(standings.getTotalElements()).isEqualTo(1);
        UserPoints up = standings.getContent().get(0);
        assertThat(up.userId).isEqualTo(1L);
        assertThat(up.firstName).isEqualTo("FnBytes");
        assertThat(up.lastName).isEqualTo("LnBytes");
        assertThat(up.points).isEqualTo(100);
        assertThat(up.perProblemJson).isEqualTo("{\"1\":10}");
    }

    @Test
    public void testFindAllCompetitionsInSubTree() {
        Competition root = new Competition();
        root.setId(1L);
        root.setLabel("Root");

        Competition child = new Competition();
        child.setId(2L);
        child.setLabel("Child");

        when(competitionRepository.findByParentIn(anyList()))
            .thenReturn(new ArrayList<>(Arrays.asList(child)))
            .thenReturn(new ArrayList<>())
            .thenReturn(new ArrayList<>());

        List<Competition> result = competitionService.findAllCompetitionsInSubTree(root);

        assertThat(result).contains(root, child);
    }

    @Test
    public void testUpdateSubCompetitions() {
        Competition parent = new Competition();
        parent.setId(1L);
        when(competitionRepository.getOne(1L)).thenReturn(parent);

        CompetitionDTO childDto = new CompetitionDTO();
        childDto.setId(2L);

        Competition child = new Competition();
        child.setId(2L);
        when(competitionRepository.getOne(2L)).thenReturn(child);

        when(competitionRepository.findByParent(eq(parent), any(Pageable.class)))
            .thenReturn(new PageImpl<>(Arrays.asList(child)));

        competitionService.updateSubCompetitions(1L, Arrays.asList(childDto));

        assertThat(child.getParent()).isEqualTo(parent);
        assertThat(child.getOrder()).isEqualTo(0);
        verify(competitionRepository).save(child);
    }

    @Test
    public void testFindProblems() {
        Competition competition = new Competition();
        competition.setId(1L);
        when(competitionRepository.findById(1L)).thenReturn(Optional.of(competition));

        Problem problem = new Problem();
        problem.setTitle("Problem Title");
        CompetitionProblem cp = new CompetitionProblem();
        cp.setProblem(problem);

        when(competitionProblemRepository.findByCompetition(eq(competition), any(Pageable.class)))
            .thenReturn(new PageImpl<>(Arrays.asList(cp)));

        CompetitionProblemDTO cpDto = new CompetitionProblemDTO();
        when(competitionProblemMapper.toDto(cp)).thenReturn(cpDto);

        Page<CompetitionProblemDTO> result = competitionService.findProblems(1L, PageRequest.of(0, 10));

        assertThat(result.getContent()).hasSize(1);
        assertThat(result.getContent().get(0).getTitle()).isEqualTo("Problem Title");
    }

    @Test
    public void testFindSimplePointsForUserPerProblem() {
        List<Long> cpIds = Arrays.asList(1L, 2L);
        Object[] row = new Object[] { BigInteger.valueOf(1L), 100 };
        List<Object[]> rawList = new ArrayList<>();
        rawList.add(row);

        when(competitionRepository.getSimpleUserPointsPerProblem(cpIds, 10L))
            .thenReturn(rawList);

        Map<Long, Integer> result = competitionService.findSimplePointsForUserPerProblem(cpIds, 10L);

        assertThat(result).hasSize(2);
        assertThat(result.get(1L)).isEqualTo(100);
        assertThat(result.get(2L)).isEqualTo(0); // Default value
    }

    @Test
    public void testFindStandings_HandlesNullPoints() {
        ZonedDateTime from = ZonedDateTime.now();
        Pageable pageable = PageRequest.of(0, 10);

        Object[] row = new Object[] { BigInteger.valueOf(7L), "Waiting", "User", null, "{}" };
        List<Object[]> rawList = new ArrayList<>();
        rawList.add(row);

        when(competitionRepository.getRootStandings(from, 0, 10))
            .thenReturn(rawList);
        when(competitionRepository.getRootStandingsSize(from)).thenReturn(1);

        Page<UserPoints> standings = competitionService.findStandings(1L, pageable, from, null);

        assertThat(standings.getContent()).hasSize(1);
        assertThat(standings.getContent().get(0).userId).isEqualTo(7L);
        assertThat(standings.getContent().get(0).points).isEqualTo(0);
    }

    @Test
    public void testFindSimplePointsForUserPerProblem_HandlesNullPoints() {
        List<Long> cpIds = Arrays.asList(1L);
        Object[] row = new Object[] { BigInteger.valueOf(1L), null };
        List<Object[]> rawList = new ArrayList<>();
        rawList.add(row);

        when(competitionRepository.getSimpleUserPointsPerProblem(cpIds, 10L))
            .thenReturn(rawList);

        Map<Long, Integer> result = competitionService.findSimplePointsForUserPerProblem(cpIds, 10L);

        assertThat(result.get(1L)).isEqualTo(0);
    }

    @Test
    public void testUpdateSubProblems() {
        Competition parent = new Competition();
        parent.setId(1L);
        when(competitionRepository.getOne(1L)).thenReturn(parent);

        CompetitionProblemDTO cpDto = new CompetitionProblemDTO();
        cpDto.setId(100L);

        CompetitionProblem cp = new CompetitionProblem();
        cp.setId(100L);
        cp.setCompetition(parent); // Ensure competition is set to avoid NPE
        when(competitionProblemRepository.getOne(100L)).thenReturn(cp);
        when(competitionProblemRepository.save(any(CompetitionProblem.class))).thenReturn(cp);

        when(competitionProblemRepository.findByCompetition(eq(parent), any(Pageable.class)))
            .thenReturn(new PageImpl<>(Arrays.asList(cp)));

        competitionService.updateSubProblems(1L, Arrays.asList(cpDto));

        assertThat(cp.getOrder()).isEqualTo(0);
        verify(competitionProblemRepository).save(cp);
    }

    @Test
    public void testFindPointsForUser_RootFastPath() {
        ZonedDateTime from = ZonedDateTime.now();
        Object[] row = new Object[] { BigInteger.valueOf(10L), "Alice", "Smith", BigDecimal.valueOf(250.0) };
        when(competitionRepository.getRootUserPoints(from, 10L))
            .thenReturn(Collections.singletonList(row));

        UserPoints up = competitionService.findPointsForUser(1L, 10L, from, null);

        assertThat(up.userId).isEqualTo(10L);
        assertThat(up.points).isEqualTo(250);
    }

    @Test
    public void testFindStandings_EmptySubtreeReturnsEmptyPage() {
        Competition comp = new Competition();
        comp.setId(42L);
        comp.setLabel("Empty");
        when(competitionRepository.getOne(42L)).thenReturn(comp);
        when(competitionRepository.findByParentIn(anyList())).thenReturn(Collections.emptyList());
        when(competitionProblemRepository.findByCompetitionIn(anyList())).thenReturn(Collections.emptyList());

        Page<UserPoints> page = competitionService.findStandings(42L, PageRequest.of(0, 10), ZonedDateTime.now(), null);

        assertThat(page.getTotalElements()).isEqualTo(0);
        assertThat(page.getContent()).isEmpty();
    }

    @Test
    public void testFindAllCompetitionsInSubTree_UnfilteredNoDuplicates() {
        Competition root = new Competition();
        root.setId(1L);
        root.setLabel("Root");
        Competition child = new Competition();
        child.setId(2L);
        child.setLabel("Year");
        Competition grandChild = new Competition();
        grandChild.setId(3L);
        grandChild.setLabel("A");

        when(competitionRepository.findByParentIn(Collections.singletonList(root)))
            .thenReturn(Collections.singletonList(child));
        when(competitionRepository.findByParentIn(Collections.singletonList(child)))
            .thenReturn(Collections.singletonList(grandChild));
        when(competitionRepository.findByParentIn(Collections.singletonList(grandChild)))
            .thenReturn(Collections.emptyList());

        List<Competition> result = competitionService.findAllCompetitionsInSubTree(root, null);

        assertThat(result).containsExactly(root, child, grandChild);
    }

    @Test
    public void testFindAllCompetitionsInSubTree_FilteredStopsAtMatchAndHandlesNullLabel() {
        Competition root = new Competition();
        root.setId(1L);
        root.setLabel("Root");
        Competition groupA = new Competition();
        groupA.setId(2L);
        groupA.setLabel("A");
        Competition nestedA = new Competition();
        nestedA.setId(3L);
        nestedA.setLabel("A");
        Competition nullLabel = new Competition();
        nullLabel.setId(4L);
        nullLabel.setLabel(null);

        when(competitionRepository.findByParentIn(Collections.singletonList(root)))
            .thenReturn(Arrays.asList(groupA, nullLabel));
        when(competitionRepository.findByParentIn(Collections.singletonList(nullLabel)))
            .thenReturn(Collections.emptyList());
        when(competitionRepository.findByParentIn(Collections.singletonList(groupA)))
            .thenReturn(Collections.singletonList(nestedA));
        when(competitionRepository.findByParentIn(Collections.singletonList(nestedA)))
            .thenReturn(Collections.emptyList());

        List<Competition> result = competitionService.findAllCompetitionsInSubTree(root, Collections.singletonList("A"));

        assertThat(result).containsExactly(groupA, nestedA);
    }

    @Test
    public void testFindAllProblemIdsInSubTree_CachesAndEvictsOnMutation() {
        ConcurrentMapCacheManager cacheManager =
            new ConcurrentMapCacheManager(CompetitionService.COMPETITION_SUBTREE_PROBLEMS_CACHE);
        ReflectionTestUtils.setField(competitionService, "cacheManager", cacheManager);

        Competition root = new Competition();
        root.setId(1L);
        root.setLabel("Root");
        Competition groupA = new Competition();
        groupA.setId(2L);
        groupA.setLabel("A");
        CompetitionProblem cp = new CompetitionProblem();
        cp.setId(101L);

        when(competitionRepository.getOne(1L)).thenReturn(root);
        when(competitionRepository.findByParentIn(Collections.singletonList(root)))
            .thenReturn(Collections.singletonList(groupA));
        when(competitionRepository.findByParentIn(Collections.singletonList(groupA)))
            .thenReturn(Collections.emptyList());
        when(competitionProblemRepository.findByCompetitionIn(Collections.singletonList(groupA)))
            .thenReturn(Collections.singletonList(cp));

        List<Long> first = competitionService.findAllProblemIdsInSubTree(1L, Arrays.asList("B", "A"));
        List<Long> second = competitionService.findAllProblemIdsInSubTree(1L, Arrays.asList("A", "B"));

        assertThat(first).containsExactly(101L);
        assertThat(second).containsExactly(101L);
        verify(competitionProblemRepository, times(1)).findByCompetitionIn(anyList());

        // Mutation evicts cache
        competitionService.delete(99L);

        List<Long> afterEvict = competitionService.findAllProblemIdsInSubTree(1L, Arrays.asList("A", "B"));
        assertThat(afterEvict).containsExactly(101L);
        verify(competitionProblemRepository, times(2)).findByCompetitionIn(anyList());
    }

    @Test
    public void testBuildSubtreeCacheKey_DoesNotCollideNullEmptyBlankOrCommas() {
        Object keyNull = CompetitionService.buildSubtreeCacheKey(2L, null);
        Object keyEmpty = CompetitionService.buildSubtreeCacheKey(2L, Collections.emptyList());
        Object keyBlank = CompetitionService.buildSubtreeCacheKey(2L, Arrays.asList("", ""));
        Object keyComma = CompetitionService.buildSubtreeCacheKey(2L, Arrays.asList("A,B", "C"));
        Object keySplit = CompetitionService.buildSubtreeCacheKey(2L, Arrays.asList("A", "B", "C"));
        Object keyReordered = CompetitionService.buildSubtreeCacheKey(2L, Arrays.asList("C", "A", "B"));

        assertThat(keyNull).isNotEqualTo(keyEmpty);
        assertThat(keyNull).isNotEqualTo(keyBlank);
        assertThat(keyEmpty).isNotEqualTo(keyBlank);
        assertThat(keyComma).isNotEqualTo(keySplit);
        assertThat(keySplit).isEqualTo(keyReordered);
    }

    @Test
    public void testFindStandings_CachesPagesAndEvictsOnScoreOrTreeChange() {
        ConcurrentMapCacheManager cacheManager = new ConcurrentMapCacheManager(
            CompetitionService.COMPETITION_SUBTREE_PROBLEMS_CACHE,
            CompetitionService.STANDINGS_CACHE);
        ReflectionTestUtils.setField(competitionService, "cacheManager", cacheManager);

        Pageable page0 = PageRequest.of(0, 20);
        Object[] row = new Object[] { BigInteger.valueOf(1L), "Fn", "Ln", BigDecimal.valueOf(100.0) };
        when(competitionRepository.getRootStandings(any(ZonedDateTime.class), eq(0L), eq(20L)))
            .thenReturn(Collections.singletonList(row));
        when(competitionRepository.getRootStandingsSize(any(ZonedDateTime.class))).thenReturn(1);

        // null weeks and >= 5200 weeks normalize to the same all-time cache entry
        Page<UserPoints> first = competitionService.findStandingsForWeeks(1L, page0, null, null);
        Page<UserPoints> second = competitionService.findStandingsForWeeks(1L, page0, 5200, null);

        assertThat(first.getTotalElements()).isEqualTo(1);
        assertThat(second.getContent().get(0).points).isEqualTo(100);
        verify(competitionRepository, times(1)).getRootStandings(any(ZonedDateTime.class), eq(0L), eq(20L));

        // Blank filter must not collide with unfiltered null cache entry
        Object keyNull = CompetitionService.buildStandingsCacheKey(1L, null, CompetitionService.ALL_TIME_WEEKS_THRESHOLD, page0);
        Object keyBlank = CompetitionService.buildStandingsCacheKey(1L, Arrays.asList("", ""), CompetitionService.ALL_TIME_WEEKS_THRESHOLD, page0);
        assertThat(keyNull).isNotEqualTo(keyBlank);

        // Evicting standings cache triggers recomputation
        CompetitionService.evictStandingsCache(cacheManager);
        competitionService.findStandingsForWeeks(1L, page0, null, null);
        verify(competitionRepository, times(2)).getRootStandings(any(ZonedDateTime.class), eq(0L), eq(20L));

        // Evicting competition tree cache also evicts standings cache
        CompetitionService.evictCompetitionTreeCache(cacheManager);
        competitionService.findStandingsForWeeks(1L, page0, null, null);
        verify(competitionRepository, times(3)).getRootStandings(any(ZonedDateTime.class), eq(0L), eq(20L));
    }

    @Test
    public void testPopulateCompetitionPoints_RollsUpTreeCachesPerUserAndEvictsSelectively() {
        ConcurrentMapCacheManager cacheManager = new ConcurrentMapCacheManager(
            CompetitionService.COMPETITION_SUBTREE_PROBLEMS_CACHE,
            CompetitionService.COMPETITION_TREE_STRUCTURE_CACHE,
            CompetitionService.STANDINGS_CACHE,
            CompetitionService.USER_COMPETITION_POINTS_CACHE);
        ReflectionTestUtils.setField(competitionService, "cacheManager", cacheManager);

        // Tree: LTI (10) -> GroupA (20) -> 2019A (30) [cp1, cp2]
        //               -> GroupB (21) -> 2019B (31) [cp3]
        //       Empty (40) -> no problems
        when(competitionRepository.findAllIdAndParentId()).thenReturn(Arrays.asList(
            new Object[] { BigInteger.valueOf(10L), null },
            new Object[] { BigInteger.valueOf(20L), BigInteger.valueOf(10L) },
            new Object[] { BigInteger.valueOf(21L), BigInteger.valueOf(10L) },
            new Object[] { BigInteger.valueOf(30L), BigInteger.valueOf(20L) },
            new Object[] { BigInteger.valueOf(31L), BigInteger.valueOf(21L) },
            new Object[] { BigInteger.valueOf(40L), null }
        ));
        when(competitionProblemRepository.findAllIdAndCompetitionId()).thenReturn(Arrays.asList(
            new Object[] { BigInteger.valueOf(101L), BigInteger.valueOf(30L) },
            new Object[] { BigInteger.valueOf(102L), BigInteger.valueOf(30L) },
            new Object[] { BigInteger.valueOf(103L), BigInteger.valueOf(31L) }
        ));
        when(submissionRepository.findMaxPointsPerProblemForUser(7L)).thenReturn(Arrays.asList(
            new Object[] { BigInteger.valueOf(101L), 100 },
            new Object[] { BigInteger.valueOf(102L), 100 },
            new Object[] { BigInteger.valueOf(103L), 50 }
        ));
        when(submissionRepository.findMaxPointsPerProblemForUser(8L)).thenReturn(Collections.emptyList());

        CompetitionDTO lti = new CompetitionDTO(); lti.setId(10L);
        CompetitionDTO groupA = new CompetitionDTO(); groupA.setId(20L);
        CompetitionDTO year2019A = new CompetitionDTO(); year2019A.setId(30L);
        CompetitionDTO year2019B = new CompetitionDTO(); year2019B.setId(31L);
        CompetitionDTO empty = new CompetitionDTO(); empty.setId(40L);
        List<CompetitionDTO> dtos = Arrays.asList(lti, groupA, year2019A, year2019B, empty);

        competitionService.populateCompetitionPoints(dtos, 7L);

        assertThat(year2019A.getPoints()).isEqualTo(200);
        assertThat(year2019A.getMaxPoints()).isEqualTo(200);
        assertThat(groupA.getPoints()).isEqualTo(200);
        assertThat(groupA.getMaxPoints()).isEqualTo(200);
        assertThat(year2019B.getPoints()).isEqualTo(50);
        assertThat(year2019B.getMaxPoints()).isEqualTo(100);
        assertThat(lti.getPoints()).isEqualTo(250);
        assertThat(lti.getMaxPoints()).isEqualTo(300);
        assertThat(empty.getPoints()).isEqualTo(0);
        assertThat(empty.getMaxPoints()).isEqualTo(0);

        // Second call hits both tree & user caches
        competitionService.populateCompetitionPoints(dtos, 7L);
        verify(competitionRepository, times(1)).findAllIdAndParentId();
        verify(submissionRepository, times(1)).findMaxPointsPerProblemForUser(7L);

        // Populate user 8, then evict ONLY user 7
        competitionService.populateCompetitionPoints(Collections.singletonList(lti), 8L);
        CompetitionService.evictUserCompetitionPointsCache(cacheManager, 7L);

        competitionService.populateCompetitionPoints(Collections.singletonList(lti), 7L);
        competitionService.populateCompetitionPoints(Collections.singletonList(lti), 8L);
        verify(submissionRepository, times(2)).findMaxPointsPerProblemForUser(7L);
        verify(submissionRepository, times(1)).findMaxPointsPerProblemForUser(8L);
        verify(competitionRepository, times(1)).findAllIdAndParentId();

        // Tree mutation clears both tree structure and all user progress caches
        CompetitionService.evictCompetitionTreeCache(cacheManager);
        competitionService.populateCompetitionPoints(Collections.singletonList(lti), 8L);
        verify(competitionRepository, times(2)).findAllIdAndParentId();
        verify(submissionRepository, times(2)).findMaxPointsPerProblemForUser(8L);
    }

    @Test
    public void testFindProblemStandings() {
        Pageable pageable = PageRequest.of(0, 20);
        List<Object[]> raw = Arrays.asList(
            new Object[] { BigInteger.valueOf(10L), "Alice", "Fast", 100, 42 },
            new Object[] { BigInteger.valueOf(11L), "Bob", "Untimed", 100, null }
        );
        when(competitionRepository.getProblemStandings(55L, 0L, 20L)).thenReturn(raw);
        when(competitionRepository.getProblemStandingsSize(55L)).thenReturn(2);

        Page<UserPoints> page = competitionService.findProblemStandings(55L, pageable);

        assertThat(page.getTotalElements()).isEqualTo(2);
        assertThat(page.getContent()).hasSize(2);
        assertThat(page.getContent().get(0).userId).isEqualTo(10L);
        assertThat(page.getContent().get(0).firstName).isEqualTo("Alice");
        assertThat(page.getContent().get(0).points).isEqualTo(100);
        assertThat(page.getContent().get(0).timeInMillis).isEqualTo(42);
        assertThat(page.getContent().get(1).userId).isEqualTo(11L);
        assertThat(page.getContent().get(1).points).isEqualTo(100);
        assertThat(page.getContent().get(1).timeInMillis).isNull();
    }

    @Test
    public void testFindProblemPointsForUser() {
        Object[] row = new Object[] { BigInteger.valueOf(10L), "Alice", "Fast", 100, 42 };
        when(competitionRepository.getProblemUserPoints(55L, 10L))
            .thenReturn(Collections.singletonList(row));
        when(competitionRepository.getProblemUserPoints(55L, 99L))
            .thenReturn(Collections.emptyList());

        UserPoints found = competitionService.findProblemPointsForUser(55L, 10L);
        assertThat(found).isNotNull();
        assertThat(found.userId).isEqualTo(10L);
        assertThat(found.points).isEqualTo(100);
        assertThat(found.timeInMillis).isEqualTo(42);

        assertThat(competitionService.findProblemPointsForUser(55L, 99L)).isNull();
    }
}
