package com.olimpiici.arena.web.rest;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Instant;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.time.temporal.ChronoUnit;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import org.junit.Before;
import org.junit.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;

import com.olimpiici.arena.domain.CompetitionProblem;
import com.olimpiici.arena.domain.Problem;
import com.olimpiici.arena.domain.Submission;
import com.olimpiici.arena.domain.User;
import com.olimpiici.arena.repository.ProblemRepository;
import com.olimpiici.arena.repository.SubmissionRepository;
import com.olimpiici.arena.repository.UserRepository;
import com.olimpiici.arena.service.dto.Stats;
import com.olimpiici.arena.service.dto.Stats.PeriodDelta;
import com.olimpiici.arena.service.dto.Stats.Queue;
import com.olimpiici.arena.service.dto.Stats.QueuedSubmission;

public class StatsResourceTest {

    @Mock
    private SubmissionRepository submissionRepository;

    @Mock
    private ProblemRepository problemRepository;

    @Mock
    private UserRepository userRepository;

    private StatsResource statsResource;

    @Before
    public void setup() {
        MockitoAnnotations.initMocks(this);
        statsResource = new StatsResource(submissionRepository, problemRepository, userRepository);
    }

    @Test
    public void testGetQueue_OrdersJudgingFirstThenOldestWaitingAndMapsDetails() {
        // findQueue() returns newest-first (ORDER BY id DESC)
        Submission newestWaiting = buildSubmission(103L, "waiting", "Ivan", "Petrov", "ivanp", "Triangle", ZonedDateTime.now().minusMinutes(1));
        Submission judging = buildSubmission(102L, "judging", null, null, "coder42", "Graphs", ZonedDateTime.now().minusMinutes(3));
        Submission oldestWaiting = buildSubmission(101L, "waiting", "Maria", null, "maria", "DP Task", ZonedDateTime.now().minusMinutes(5));

        when(submissionRepository.findQueue()).thenReturn(Arrays.asList(newestWaiting, judging, oldestWaiting));

        Queue queue = statsResource.getQueue();

        assertThat(queue.submissionIds).containsExactly(103L, 102L, 101L);
        assertThat(queue.ageMins).isGreaterThanOrEqualTo(5);
        assertThat(queue.submissions).hasSize(3);

        QueuedSubmission first = queue.submissions.get(0);
        assertThat(first.id).isEqualTo(102L);
        assertThat(first.verdict).isEqualTo("judging");
        assertThat(first.author).isEqualTo("coder42");
        assertThat(first.problemName).isEqualTo("Graphs");

        QueuedSubmission second = queue.submissions.get(1);
        assertThat(second.id).isEqualTo(101L);
        assertThat(second.verdict).isEqualTo("waiting");
        assertThat(second.author).isEqualTo("Maria");
        assertThat(second.problemName).isEqualTo("DP Task");

        QueuedSubmission third = queue.submissions.get(2);
        assertThat(third.id).isEqualTo(103L);
        assertThat(third.verdict).isEqualTo("waiting");
        assertThat(third.author).isEqualTo("Ivan Petrov");
        assertThat(third.problemName).isEqualTo("Triangle");
    }

    @Test
    public void testGetQueue_HandlesMissingAssociationsAndEmptyQueue() {
        when(submissionRepository.findQueue()).thenReturn(Collections.emptyList());

        Queue emptyQueue = statsResource.getQueue();
        assertThat(emptyQueue.submissionIds).isEmpty();
        assertThat(emptyQueue.submissions).isEmpty();
        assertThat(emptyQueue.ageMins).isEqualTo(0);

        Submission orphan = new Submission();
        orphan.setId(200L);
        orphan.setVerdict("waiting");
        when(submissionRepository.findQueue()).thenReturn(Collections.singletonList(orphan));

        Queue queue = statsResource.getQueue();
        assertThat(queue.submissions).hasSize(1);
        assertThat(queue.submissions.get(0).id).isEqualTo(200L);
        assertThat(queue.submissions.get(0).author).isNull();
        assertThat(queue.submissions.get(0).problemName).isNull();
        assertThat(queue.ageMins).isEqualTo(-1);

        Submission timed = buildSubmission(201L, "waiting", "Ana", null, "ana", "Sort", ZonedDateTime.now().minusMinutes(7));
        when(submissionRepository.findQueue()).thenReturn(Arrays.asList(timed, orphan));

        Queue mixedQueue = statsResource.getQueue();
        assertThat(mixedQueue.ageMins).isGreaterThanOrEqualTo(7);
    }

    @Test
    public void testGetAll_AggregatesFiveMonthDailyAndFiveYearMonthlyStats() {
        ZonedDateTime startOfToday = ZonedDateTime.now(ZoneOffset.UTC).truncatedTo(ChronoUnit.DAYS);
        LocalDate today = startOfToday.toLocalDate();
        LocalDate fourMonthsAgo = today.minusMonths(4);
        LocalDate outOfRangeDay = today.minusMonths(6);
        YearMonth currentMonth = YearMonth.from(startOfToday);
        YearMonth threeYearsAgoMonth = currentMonth.minusYears(3);
        YearMonth sixYearsAgoMonth = currentMonth.minusYears(6);

        when(submissionRepository.findDailySubmissionAndUserStatsSince(any(ZonedDateTime.class)))
            .thenReturn(Arrays.asList(
                new Object[] { today.getYear(), today.getMonthValue(), today.getDayOfMonth(), 12L, 4L },
                new Object[] { fourMonthsAgo.getYear(), fourMonthsAgo.getMonthValue(), fourMonthsAgo.getDayOfMonth(), 7L, 3L },
                new Object[] { outOfRangeDay.getYear(), outOfRangeDay.getMonthValue(), outOfRangeDay.getDayOfMonth(), 99L, 50L }
            ));
        when(submissionRepository.findMonthlySubmissionAndUserStatsSince(any(ZonedDateTime.class)))
            .thenReturn(Arrays.asList(
                new Object[] { currentMonth.getYear(), currentMonth.getMonthValue(), 120L, 30L },
                new Object[] { threeYearsAgoMonth.getYear(), threeYearsAgoMonth.getMonthValue(), 80L, 25L },
                new Object[] { sixYearsAgoMonth.getYear(), sixYearsAgoMonth.getMonthValue(), 500L, 100L }
            ));
        when(submissionRepository.count()).thenReturn(200L);
        when(submissionRepository.findQueue()).thenReturn(Collections.emptyList());
        when(submissionRepository.findBadSubmissions()).thenReturn(Collections.emptyList());
        when(problemRepository.count()).thenReturn(0L);
        when(problemRepository.findAll()).thenReturn(Collections.emptyList());

        User recentUser = new User();
        recentUser.setCreatedDate(startOfToday.plusMinutes(5).toInstant());
        User oldUser = new User();
        oldUser.setCreatedDate(startOfToday.minusYears(3).toInstant());
        User veryOldUser = new User();
        veryOldUser.setCreatedDate(Instant.now().minus(2500, ChronoUnit.DAYS));
        User nullDateUser = new User();
        nullDateUser.setCreatedDate(null);
        when(userRepository.findAll()).thenReturn(Arrays.asList(recentUser, nullDateUser, oldUser, veryOldUser));
        when(userRepository.count()).thenReturn(4L);

        Stats stats = statsResource.getAll();

        List<PeriodDelta> dailySub = stats.submissions.periods.get(0);
        List<PeriodDelta> dailyUsers = stats.activeUsers.periods.get(1);
        int expectedDailySize = (int) ChronoUnit.DAYS.between(startOfToday.minusMonths(5), startOfToday) + 1;
        assertThat(dailySub).hasSize(expectedDailySize);
        assertThat(dailyUsers).hasSize(expectedDailySize);
        assertThat(dailySub.get(0).delta).isEqualTo(12L);
        assertThat(dailyUsers.get(0).delta).isEqualTo(4L);
        int fourMonthsAgoOffset = (int) ChronoUnit.DAYS.between(fourMonthsAgo, today);
        assertThat(dailySub.get(fourMonthsAgoOffset).delta).isEqualTo(7L);
        assertThat(dailyUsers.get(fourMonthsAgoOffset).delta).isEqualTo(3L);
        assertThat(dailySub.stream().mapToLong(p -> p.delta).sum()).isEqualTo(19L);
        assertThat(dailyUsers.stream().mapToLong(p -> p.delta).sum()).isEqualTo(7L);

        List<PeriodDelta> monthlySub = stats.submissions.periods.get(1);
        List<PeriodDelta> monthlyUsers = stats.activeUsers.periods.get(0);
        assertThat(monthlySub).hasSize(61);
        assertThat(monthlyUsers).hasSize(61);
        assertThat(monthlySub.get(0).delta).isEqualTo(120L);
        assertThat(monthlyUsers.get(0).delta).isEqualTo(30L);
        assertThat(monthlySub.get(36).delta).isEqualTo(80L);
        assertThat(monthlyUsers.get(36).delta).isEqualTo(25L);
        assertThat(monthlySub.stream().mapToLong(p -> p.delta).sum()).isEqualTo(200L);
        assertThat(monthlyUsers.stream().mapToLong(p -> p.delta).sum()).isEqualTo(55L);

        List<PeriodDelta> userMonthly = stats.users.periods.get(0);
        assertThat(userMonthly).hasSize(61);
        assertThat(userMonthly.get(0).delta).isEqualTo(1L);
        assertThat(userMonthly.stream().mapToLong(p -> p.delta).sum()).isEqualTo(2L);

        ArgumentCaptor<ZonedDateTime> dailySince = ArgumentCaptor.forClass(ZonedDateTime.class);
        verify(submissionRepository).findDailySubmissionAndUserStatsSince(dailySince.capture());
        assertThat(dailySince.getValue()).isEqualTo(dailySub.get(dailySub.size() - 1).timestamp);

        ArgumentCaptor<ZonedDateTime> monthlySince = ArgumentCaptor.forClass(ZonedDateTime.class);
        verify(submissionRepository).findMonthlySubmissionAndUserStatsSince(monthlySince.capture());
        assertThat(monthlySince.getValue()).isEqualTo(monthlySub.get(monthlySub.size() - 1).timestamp);
    }

    private Submission buildSubmission(
        Long id,
        String verdict,
        String firstName,
        String lastName,
        String login,
        String problemTitle,
        ZonedDateTime uploadDate
    ) {
        User user = new User();
        user.setLogin(login);
        user.setFirstName(firstName);
        user.setLastName(lastName);

        Problem problem = new Problem();
        problem.setTitle(problemTitle);

        CompetitionProblem cp = new CompetitionProblem();
        cp.setProblem(problem);

        Submission s = new Submission();
        s.setId(id);
        s.setVerdict(verdict);
        s.setUser(user);
        s.setCompetitionProblem(cp);
        s.setUploadDate(uploadDate);
        return s;
    }
}
