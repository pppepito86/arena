package com.olimpiici.arena.repository;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.ZonedDateTime;
import java.util.Arrays;
import java.util.List;

import javax.persistence.EntityManager;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.junit4.SpringRunner;

import com.olimpiici.arena.domain.Competition;
import com.olimpiici.arena.domain.CompetitionProblem;
import com.olimpiici.arena.domain.Problem;
import com.olimpiici.arena.domain.Submission;
import com.olimpiici.arena.domain.User;

@RunWith(SpringRunner.class)
@DataJpaTest
@ActiveProfiles("test")
public class CompetitionRepositoryIntTest {

    @Autowired
    private CompetitionRepository competitionRepository;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private ProblemRepository problemRepository;

    @Autowired
    private CompetitionProblemRepository competitionProblemRepository;

    @Autowired
    private SubmissionRepository submissionRepository;

    @Autowired
    private EntityManager em;

    private User user1;
    private User user2;
    private User user3;

    private CompetitionProblem cp1;
    private CompetitionProblem cp2;
    private ZonedDateTime now;
    private ZonedDateTime past;

    public static String jsonObjectAgg(String key, String value) {
        return String.format("{\"%s\":%s}", key, value);
    }

    @Before
    public void init() {
        // Clean up in reverse order of dependencies
        submissionRepository.deleteAll();
        competitionProblemRepository.deleteAll();
        problemRepository.deleteAll();
        competitionRepository.deleteAll();
        userRepository.deleteAll();

        em.createNativeQuery("CREATE ALIAS IF NOT EXISTS JSON_OBJECTAGG FOR \"com.olimpiici.arena.repository.CompetitionRepositoryIntTest.jsonObjectAgg\"").executeUpdate();

        now = ZonedDateTime.now();
        past = now.minusDays(1);
        ZonedDateTime wayPast = past.minusDays(1);
        ZonedDateTime afterPast = past.plusHours(1);

        // Native inserts to control IDs for exclusion testing
        insertUser(1L, "user1", "Fn1", "Ln1");
        insertUser(2L, "user2", "Fn2", "Ln2");
        insertUser(3L, "user3", "Fn3", "Ln3");
        insertUser(4L, "author_excluded", "Author", "Excluded");
        insertUser(2032L, "pesho_excluded", "Pesho", "Excluded");
        insertUser(6L, "user6_paged", "Fn6", "Ln6");

        user1 = userRepository.findById(1L).get();
        user2 = userRepository.findById(2L).get();
        user3 = userRepository.findById(3L).get();

        Competition competition = new Competition();
        competition.setLabel("Comp1");
        competitionRepository.saveAndFlush(competition);

        Problem p1 = new Problem();
        p1.setTitle("Problem 1");
        problemRepository.saveAndFlush(p1);

        Problem p2 = new Problem();
        p2.setTitle("Problem 2");
        problemRepository.saveAndFlush(p2);

        cp1 = new CompetitionProblem();
        cp1.setCompetition(competition);
        cp1.setProblem(p1);
        competitionProblemRepository.saveAndFlush(cp1);

        cp2 = new CompetitionProblem();
        cp2.setCompetition(competition);
        cp2.setProblem(p2);
        competitionProblemRepository.saveAndFlush(cp2);

        // --- Data Setup ---

        // User 1: cp1 improvement (20 -> 50). Delta = 30.
        createSubmission(user1, cp1, 20, wayPast);
        createSubmission(user1, cp1, 50, afterPast);

        // User 2: cp1 new submission (40). Delta = 40.
        createSubmission(user2, cp1, 40, afterPast);

        // User 3: cp1 no improvement (30 -> 30). Delta = 0.
        createSubmission(user3, cp1, 30, wayPast);
        createSubmission(user3, cp1, 25, afterPast);

        // User 4 (EXCLUDED): cp1 improvement (10 -> 100). Delta ignored.
        User user4 = userRepository.findById(4L).get();
        createSubmission(user4, cp1, 10, wayPast);
        createSubmission(user4, cp1, 100, afterPast);

        // User 2032 (EXCLUDED): cp1 (delta 100) ignored.
        User user2032 = userRepository.findById(2032L).get();
        createSubmission(user2032, cp1, 100, afterPast);

        // User 6: cp2 submission (10).
        User user6 = userRepository.findById(6L).get();
        createSubmission(user6, cp2, 10, afterPast);
    }

    private void insertUser(Long id, String login, String firstName, String lastName) {
        em.createNativeQuery("INSERT INTO jhi_user (id, login, password_hash, activated, created_by, first_name, last_name) " +
            "VALUES (?, ?, 'passwordpasswordpasswordpasswordpasswordpasswordpasswordpass', true, 'system', ?, ?)")
            .setParameter(1, id)
            .setParameter(2, login)
            .setParameter(3, firstName)
            .setParameter(4, lastName)
            .executeUpdate();
    }

    private void createSubmission(User user, CompetitionProblem cp, int points, ZonedDateTime date) {
        Submission s = new Submission();
        s.setUser(user);
        s.setCompetitionProblem(cp);
        s.setPoints(points);
        s.setUploadDate(date);
        submissionRepository.saveAndFlush(s);
    }

    private void assertRow(Object[] row, Long expectedId, String expectedFn, String expectedLn, Double expectedPoints) {
        assertThat(row[0].toString()).isEqualTo(expectedId.toString());
        assertThat(row[1]).isEqualTo(expectedFn);
        assertThat(row[2]).isEqualTo(expectedLn);
        assertThat(Double.valueOf(row[3].toString())).isEqualTo(expectedPoints);
    }

    @Test
    public void testGetRootStandings_FiltersExclusionsAndCalculatesDeltas() {
        List<Object[]> standings = competitionRepository.getRootStandings(past, 0, 10);

        assertThat(standings).hasSize(4);

        // Row 0: User 2 (40 pts)
        assertRow(standings.get(0), 2L, "Fn2", "Ln2", 40.0);

        // Row 1: User 1 (30 pts)
        assertRow(standings.get(1), 1L, "Fn1", "Ln1", 30.0);

        // Row 2: User 6 (10 pts)
        assertRow(standings.get(2), 6L, "Fn6", "Ln6", 10.0);

        // Row 3: User 3 (0 pts)
        assertRow(standings.get(3), 3L, "Fn3", "Ln3", 0.0);
    }

    @Test
    public void testGetRootStandings_Pagination() {
        List<Object[]> page1 = competitionRepository.getRootStandings(past, 0, 1);
        assertThat(page1).hasSize(1);
        assertRow(page1.get(0), 2L, "Fn2", "Ln2", 40.0);

        List<Object[]> page2 = competitionRepository.getRootStandings(past, 1, 1);
        assertThat(page2).hasSize(1);
        assertRow(page2.get(0), 1L, "Fn1", "Ln1", 30.0);
    }

    @Test
    public void testGetRootStandingsSize_OnlyCountsRecentSubmissions() {
        Integer size = competitionRepository.getRootStandingsSize(past);
        assertThat(size).isEqualTo(4);
    }

    @Test
    public void testGetAggregatedStandingsForProblems_FiltersByProblem() {
        List<Long> onlyCp2 = Arrays.asList(cp2.getId());
        List<Object[]> standings = competitionRepository.getAggregatedStandingsForProblems(past, onlyCp2, 0, 10);

        assertThat(standings).hasSize(1);
        assertRow(standings.get(0), 6L, "Fn6", "Ln6", 10.0);
    }

    @Test
    public void testGetAggregatedUserPointsForProblems() {
        List<Long> allCps = Arrays.asList(cp1.getId(), cp2.getId());
        List<Object[]> points = competitionRepository.getAggregatedUserPointsForProblems(past, allCps, user1.getId());

        assertThat(points).hasSize(1);
        assertRow(points.get(0), 1L, "Fn1", "Ln1", 30.0);
    }

    @Test
    public void testGetSimpleUserPointsPerProblem_NoDelta() {
        List<Long> allCps = Arrays.asList(cp1.getId(), cp2.getId());
        List<Object[]> points = competitionRepository.getSimpleUserPointsPerProblem(allCps, user1.getId());

        assertThat(points).hasSize(1);
        assertThat(points.get(0)[0].toString()).isEqualTo(cp1.getId().toString());
        assertThat(points.get(0)[1].toString()).isEqualTo("50");
    }

    @Test
    public void testGetStandingsPerProblemForProblems_DetailedJson() {
        List<Long> allCps = Arrays.asList(cp1.getId(), cp2.getId());
        List<Object[]> standings = competitionRepository.getStandingsPerProblemForProblems(past, allCps, 0, 10);

        assertThat(standings).hasSize(4);
        // User 1 is at index 1
        assertRow(standings.get(1), 1L, "Fn1", "Ln1", 30.0);
        String json = standings.get(1)[4].toString();
        assertThat(json).contains("\"" + cp1.getId() + "\":30");
    }

    @Test
    public void testGetUserPointsPerProblem() {
        List<Long> allCps = Arrays.asList(cp1.getId(), cp2.getId());
        List<Object[]> result = competitionRepository.getUserPointsPerProblem(past, allCps, user1.getId());

        assertThat(result).hasSize(1);
        assertRow(result.get(0), 1L, "Fn1", "Ln1", 30.0);
        assertThat(result.get(0)[4].toString()).contains("\"" + cp1.getId() + "\":30");
    }

    @Test
    public void testExclusions_ExplicitlyCheckIds4And2032() {
        List<Object[]> standings = competitionRepository.getRootStandings(past, 0, 100);
        for (Object[] row : standings) {
            long id = Long.parseLong(row[0].toString());
            assertThat(id).isNotEqualTo(4L);
            assertThat(id).isNotEqualTo(2032L);
        }
    }

    @Test
    public void testStandings_NullPointsSubmissionReturnsZeroInsteadOfNull() {
        insertUser(7L, "waiting_user", "Wait", "Ing");
        User waitingUser = userRepository.findById(7L).get();

        Submission pending = new Submission();
        pending.setUser(waitingUser);
        pending.setCompetitionProblem(cp1);
        pending.setPoints(null);
        pending.setVerdict("waiting");
        pending.setUploadDate(now);
        submissionRepository.saveAndFlush(pending);

        List<Long> allCps = Arrays.asList(cp1.getId(), cp2.getId());

        List<Object[]> rootStandings = competitionRepository.getRootStandings(past, 0, 100);
        Object[] waitingRootRow = rootStandings.stream()
            .filter(r -> "7".equals(r[0].toString()))
            .findFirst()
            .orElseThrow(AssertionError::new);
        assertRow(waitingRootRow, 7L, "Wait", "Ing", 0.0);

        List<Object[]> aggUser = competitionRepository.getAggregatedUserPointsForProblems(past, allCps, 7L);
        assertThat(aggUser).hasSize(1);
        assertRow(aggUser.get(0), 7L, "Wait", "Ing", 0.0);

        List<Object[]> perProbUser = competitionRepository.getUserPointsPerProblem(past, allCps, 7L);
        assertThat(perProbUser).hasSize(1);
        assertRow(perProbUser.get(0), 7L, "Wait", "Ing", 0.0);
        assertThat(perProbUser.get(0)[4].toString()).contains("\"" + cp1.getId() + "\":0");
    }

    @Test
    public void testRootUserPoints_CalculatesDeltaAndFiltersExclusions() {
        List<Object[]> rootWindowed = competitionRepository.getRootUserPoints(past, user1.getId());
        assertThat(rootWindowed).hasSize(1);
        assertRow(rootWindowed.get(0), 1L, "Fn1", "Ln1", 30.0);

        // Excluded users return empty
        assertThat(competitionRepository.getRootUserPoints(past, 4L)).isEmpty();
        assertThat(competitionRepository.getRootUserPoints(past, 2032L)).isEmpty();
    }

    @Test
    public void testFindMaxPointsForOtherSubmissions() {
        List<Submission> user1Subs = submissionRepository.findByCompetitionProblemAndUser(cp1, user1);
        Submission sub20 = user1Subs.stream().filter(s -> Integer.valueOf(20).equals(s.getPoints())).findFirst().get();
        Submission sub50 = user1Subs.stream().filter(s -> Integer.valueOf(50).equals(s.getPoints())).findFirst().get();

        // Excluding the 50-pt submission leaves max 20; excluding the 20-pt submission leaves max 50
        assertThat(submissionRepository.findMaxPointsForOtherSubmissions(user1.getId(), cp1.getId(), sub50.getId()))
            .isEqualTo(20);
        assertThat(submissionRepository.findMaxPointsForOtherSubmissions(user1.getId(), cp1.getId(), sub20.getId()))
            .isEqualTo(50);

        // User 2 only has one submission on cp1 -> excluding it returns null
        Submission user2Only = submissionRepository.findByCompetitionProblemAndUser(cp1, user2).get(0);
        assertThat(submissionRepository.findMaxPointsForOtherSubmissions(user2.getId(), cp1.getId(), user2Only.getId()))
            .isNull();
    }

    @Test
    public void testTreeTopologyAndUserMaxPointsQueries() {
        List<Object[]> comps = competitionRepository.findAllIdAndParentId();
        assertThat(comps).hasSize(1);
        assertThat(((Number) comps.get(0)[0]).longValue()).isNotNull();

        List<Object[]> cps = competitionProblemRepository.findAllIdAndCompetitionId();
        assertThat(cps).hasSize(2);

        List<Object[]> user1Max = submissionRepository.findMaxPointsPerProblemForUser(user1.getId());
        assertThat(user1Max).hasSize(1);
        assertThat(((Number) user1Max.get(0)[0]).longValue()).isEqualTo(cp1.getId());
        assertThat(((Number) user1Max.get(0)[1]).intValue()).isEqualTo(50);
    }

    private void createSubmissionWithTime(User user, CompetitionProblem cp, Integer points, Integer timeInMillis, ZonedDateTime date) {
        Submission s = new Submission();
        s.setUser(user);
        s.setCompetitionProblem(cp);
        s.setPoints(points);
        s.setTimeInMillis(timeInMillis);
        s.setUploadDate(date);
        submissionRepository.saveAndFlush(s);
    }

    @Test
    public void testGetProblemStandings_OrdersByPointsDescThenSpeedAscAndUsesBestScoreTime() {
        // Fresh problem cp3 to test speed ordering in isolation
        Competition competition = competitionRepository.findAll().get(0);
        Problem p3 = new Problem();
        p3.setTitle("Problem 3");
        problemRepository.saveAndFlush(p3);
        CompetitionProblem cp3 = new CompetitionProblem();
        cp3.setCompetition(competition);
        cp3.setProblem(p3);
        competitionProblemRepository.saveAndFlush(cp3);

        insertUser(10L, "fast100", "Fast", "Hundred");
        insertUser(11L, "slow100", "Slow", "Hundred");
        insertUser(12L, "zeroMs100", "Zero", "Ms");
        insertUser(13L, "nullTime100", "Null", "Time");
        insertUser(14L, "mid50", "Mid", "Fifty");
        insertUser(15L, "nullPts", "Null", "Pts");

        User u10 = userRepository.findById(10L).get();
        User u11 = userRepository.findById(11L).get();
        User u12 = userRepository.findById(12L).get();
        User u13 = userRepository.findById(13L).get();
        User u14 = userRepository.findById(14L).get();
        User u15 = userRepository.findById(15L).get();
        User u4 = userRepository.findById(4L).get();
        User u2032 = userRepository.findById(2032L).get();

        // u10: fast low-score submission (20 pts, 5 ms) should NOT count as speed for their 100-pt score!
        // Best 100-pt submissions: 200 ms and 120 ms -> speed should be 120 ms.
        createSubmissionWithTime(u10, cp3, 20, 5, now);
        createSubmissionWithTime(u10, cp3, 100, 200, now);
        createSubmissionWithTime(u10, cp3, 100, 120, now);

        // u11: 100 pts at 250 ms (slower than u10)
        createSubmissionWithTime(u11, cp3, 100, 250, now);

        // u12: 100 pts at 0 ms (fastest!)
        createSubmissionWithTime(u12, cp3, 100, 0, now);

        // u13: 100 pts with NULL time (should come AFTER all timed 100-pt users)
        createSubmissionWithTime(u13, cp3, 100, null, now);

        // u14: 50 pts with 10 ms (lower points -> after all 100-pt users despite fast time)
        createSubmissionWithTime(u14, cp3, 50, 10, now);

        // u15: NULL points and 0 points -> excluded from standings
        createSubmissionWithTime(u15, cp3, null, null, now);
        createSubmissionWithTime(u15, cp3, 0, 0, now);

        // Excluded users on cp3
        createSubmissionWithTime(u4, cp3, 100, 1, now);
        createSubmissionWithTime(u2032, cp3, 100, 1, now);

        // Submission on cp1 should not affect cp3 standings
        createSubmissionWithTime(u14, cp1, 100, 1, now);

        assertThat(competitionRepository.getProblemStandingsSize(cp3.getId())).isEqualTo(5);

        List<Object[]> standings = competitionRepository.getProblemStandings(cp3.getId(), 0, 10);
        assertThat(standings).hasSize(5);

        // Expected order: u12 (100, 0), u10 (100, 120), u11 (100, 250), u13 (100, null), u14 (50, 10)
        assertThat(((Number) standings.get(0)[0]).longValue()).isEqualTo(12L);
        assertThat(((Number) standings.get(0)[3]).intValue()).isEqualTo(100);
        assertThat(((Number) standings.get(0)[4]).intValue()).isEqualTo(0);

        assertThat(((Number) standings.get(1)[0]).longValue()).isEqualTo(10L);
        assertThat(((Number) standings.get(1)[3]).intValue()).isEqualTo(100);
        assertThat(((Number) standings.get(1)[4]).intValue()).isEqualTo(120);

        assertThat(((Number) standings.get(2)[0]).longValue()).isEqualTo(11L);
        assertThat(((Number) standings.get(2)[3]).intValue()).isEqualTo(100);
        assertThat(((Number) standings.get(2)[4]).intValue()).isEqualTo(250);

        assertThat(((Number) standings.get(3)[0]).longValue()).isEqualTo(13L);
        assertThat(((Number) standings.get(3)[3]).intValue()).isEqualTo(100);
        assertThat(standings.get(3)[4]).isNull();

        assertThat(((Number) standings.get(4)[0]).longValue()).isEqualTo(14L);
        assertThat(((Number) standings.get(4)[3]).intValue()).isEqualTo(50);
        assertThat(((Number) standings.get(4)[4]).intValue()).isEqualTo(10);

        // Pagination
        List<Object[]> page2 = competitionRepository.getProblemStandings(cp3.getId(), 1, 2);
        assertThat(page2).hasSize(2);
        assertThat(((Number) page2.get(0)[0]).longValue()).isEqualTo(10L);
        assertThat(((Number) page2.get(1)[0]).longValue()).isEqualTo(11L);

        // Single user query
        List<Object[]> u10Row = competitionRepository.getProblemUserPoints(cp3.getId(), 10L);
        assertThat(u10Row).hasSize(1);
        assertThat(((Number) u10Row.get(0)[3]).intValue()).isEqualTo(100);
        assertThat(((Number) u10Row.get(0)[4]).intValue()).isEqualTo(120);

        // Excluded, zero-point, & non-submitted users return empty
        assertThat(competitionRepository.getProblemUserPoints(cp3.getId(), 4L)).isEmpty();
        assertThat(competitionRepository.getProblemUserPoints(cp3.getId(), 2032L)).isEmpty();
        assertThat(competitionRepository.getProblemUserPoints(cp3.getId(), 15L)).isEmpty();
        assertThat(competitionRepository.getProblemUserPoints(cp3.getId(), user1.getId())).isEmpty();
    }

    @Test
    public void testGetProblemStandings_OrdersLegacyNegativeTimeAfterPositiveAndIgnoresZeroPoints() {
        Competition competition = competitionRepository.findAll().get(0);
        Problem p4 = new Problem();
        p4.setTitle("Problem 4");
        problemRepository.saveAndFlush(p4);
        CompetitionProblem cp4 = new CompetitionProblem();
        cp4.setCompetition(competition);
        cp4.setProblem(p4);
        competitionProblemRepository.saveAndFlush(cp4);

        insertUser(20L, "partialPos", "Pos", "Partial");
        insertUser(21L, "partialNeg", "Neg", "Partial");
        insertUser(22L, "zeroCe", "Zero", "Ce");

        User u20 = userRepository.findById(20L).get();
        User u21 = userRepository.findById(21L).get();
        User u22 = userRepository.findById(22L).get();

        // u20: 50 pts finished in 800 ms (non-TL) + legacy -300 ms TL -> prefers non-TL 800 ms
        createSubmissionWithTime(u20, cp4, 50, 800, now);
        createSubmissionWithTime(u20, cp4, 50, -300, now);

        // u21: 50 pts with only legacy -500 ms and -1000 ms TL -> best is -500 ms, sorted AFTER u20's 800 ms
        createSubmissionWithTime(u21, cp4, 50, -500, now);
        createSubmissionWithTime(u21, cp4, 50, -1000, now);

        // u22: 0 pts (e.g. CE / WA) -> excluded from standings
        createSubmissionWithTime(u22, cp4, 0, 0, now);

        List<Object[]> standings = competitionRepository.getProblemStandings(cp4.getId(), 0, 10);
        assertThat(standings).hasSize(2);

        // Expected: u20 (50, 800), u21 (50, -500)
        assertThat(((Number) standings.get(0)[0]).longValue()).isEqualTo(20L);
        assertThat(((Number) standings.get(0)[4]).intValue()).isEqualTo(800);

        assertThat(((Number) standings.get(1)[0]).longValue()).isEqualTo(21L);
        assertThat(((Number) standings.get(1)[4]).intValue()).isEqualTo(-500);
    }

    @Test
    public void testFindProblemRouteIds_ReturnsScalarRouteRowsAndCanonicalId() {
        Competition comp1 = competitionRepository.findAll().get(0);
        Competition comp2 = new Competition();
        comp2.setLabel("Comp 2");
        competitionRepository.saveAndFlush(comp2);

        Problem pWithCanonical = new Problem();
        pWithCanonical.setTitle("Canonical Problem");
        problemRepository.saveAndFlush(pWithCanonical);

        CompetitionProblem cpFirst = new CompetitionProblem();
        cpFirst.setCompetition(comp1);
        cpFirst.setProblem(pWithCanonical);
        competitionProblemRepository.saveAndFlush(cpFirst);

        CompetitionProblem cpSecond = new CompetitionProblem();
        cpSecond.setCompetition(comp2);
        cpSecond.setProblem(pWithCanonical);
        competitionProblemRepository.saveAndFlush(cpSecond);

        pWithCanonical.setCanonicalCompetitionProblem(cpSecond);
        problemRepository.saveAndFlush(pWithCanonical);

        Problem pNoCanonical = new Problem();
        pNoCanonical.setTitle("Fresh Problem");
        problemRepository.saveAndFlush(pNoCanonical);

        CompetitionProblem cpFresh = new CompetitionProblem();
        cpFresh.setCompetition(comp1);
        cpFresh.setProblem(pNoCanonical);
        competitionProblemRepository.saveAndFlush(cpFresh);

        // Orphan CP with null competition must be excluded.
        CompetitionProblem cpOrphan = new CompetitionProblem();
        cpOrphan.setCompetition(null);
        cpOrphan.setProblem(pNoCanonical);
        competitionProblemRepository.saveAndFlush(cpOrphan);

        List<Object[]> rows = competitionProblemRepository.findProblemRouteIds(
            Arrays.asList(pWithCanonical.getId(), pNoCanonical.getId()));

        assertThat(rows).hasSize(3);
        assertThat(rows.get(0)).containsExactly(pWithCanonical.getId(), comp1.getId(), cpFirst.getId(), cpSecond.getId());
        assertThat(rows.get(1)).containsExactly(pWithCanonical.getId(), comp2.getId(), cpSecond.getId(), cpSecond.getId());
        assertThat(rows.get(2)).containsExactly(pNoCanonical.getId(), comp1.getId(), cpFresh.getId(), null);
    }

    @Test
    public void testSubmissionStatsAggregationQueries_GroupByDayAndMonthAndCountDistinctUsers() {
        submissionRepository.deleteAll();
        em.flush();

        ZonedDateTime day1 = ZonedDateTime.of(2025, 3, 15, 10, 0, 0, 0, java.time.ZoneOffset.UTC);
        ZonedDateTime day1Later = ZonedDateTime.of(2025, 3, 15, 18, 0, 0, 0, java.time.ZoneOffset.UTC);
        ZonedDateTime day2 = ZonedDateTime.of(2025, 3, 16, 12, 0, 0, 0, java.time.ZoneOffset.UTC);
        ZonedDateTime earlierMonth = ZonedDateTime.of(2024, 11, 5, 9, 0, 0, 0, java.time.ZoneOffset.UTC);

        // Two submissions by user1 and one by user2 on day1, plus one with null user
        saveSubmission(user1, cp1, day1);
        saveSubmission(user1, cp1, day1Later);
        saveSubmission(user2, cp1, day1Later);
        saveSubmission(null, cp1, day1Later);
        // One submission by user1 on day2 (same month as day1)
        saveSubmission(user1, cp1, day2);
        // One older submission before cutoff
        saveSubmission(user3, cp1, earlierMonth);
        em.flush();

        ZonedDateTime since = ZonedDateTime.of(2025, 3, 1, 0, 0, 0, 0, java.time.ZoneOffset.UTC);

        List<Object[]> daily = submissionRepository.findDailySubmissionAndUserStatsSince(since);
        assertThat(daily).hasSize(2);
        assertThat(daily)
            .anySatisfy(row -> assertThat(row).containsExactly(2025, 3, 15, 4L, 2L))
            .anySatisfy(row -> assertThat(row).containsExactly(2025, 3, 16, 1L, 1L));

        List<Object[]> monthly = submissionRepository.findMonthlySubmissionAndUserStatsSince(since);
        assertThat(monthly).hasSize(1);
        assertThat(monthly.get(0)).containsExactly(2025, 3, 5L, 2L);
    }

    private void saveSubmission(User user, CompetitionProblem cp, ZonedDateTime uploadDate) {
        Submission s = new Submission();
        s.setUser(user);
        s.setCompetitionProblem(cp);
        s.setUploadDate(uploadDate);
        s.setVerdict("OK");
        submissionRepository.save(s);
    }
}
