package com.olimpiici.arena.web.rest;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Instant;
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
    public void testGetAll_CountsUnsortedSubmissionsAndUsersCorrectly() {
        ZonedDateTime startOfToday = ZonedDateTime.now().truncatedTo(ChronoUnit.DAYS);
        ZonedDateTime todayA = startOfToday.plusMinutes(1);
        ZonedDateTime todayB = startOfToday.plusMinutes(2);
        ZonedDateTime twoDaysAgo = startOfToday.minusDays(2).plusHours(3);
        ZonedDateTime twoMonthsAgo = startOfToday.withDayOfMonth(1).minusMonths(2).plusDays(5);
        ZonedDateTime threeYearsAgo = startOfToday.minusYears(3);

        // Deliberately unsorted (mimics covering-index scan grouped by user_id):
        // recent submissions come BEFORE older ones at the tail of the list.
        when(submissionRepository.findUploadDatesSince(any(ZonedDateTime.class)))
            .thenReturn(Arrays.asList(todayA, twoDaysAgo, todayB, null, twoMonthsAgo, threeYearsAgo));
        when(submissionRepository.count()).thenReturn(6L);
        when(submissionRepository.findQueue()).thenReturn(Collections.emptyList());
        when(submissionRepository.findBadSubmissions()).thenReturn(Collections.emptyList());
        when(submissionRepository.findNumSubmitters(any(), any())).thenReturn(0);
        when(problemRepository.count()).thenReturn(0L);
        when(problemRepository.findAll()).thenReturn(Collections.emptyList());

        User recentUser = new User();
        recentUser.setCreatedDate(startOfToday.plusMinutes(5).toInstant());
        User oldUser = new User();
        oldUser.setCreatedDate(Instant.now().minus(800, ChronoUnit.DAYS));
        User nullDateUser = new User();
        nullDateUser.setCreatedDate(null);
        // Put oldUser at the end so an order-dependent reverse scan would break early.
        when(userRepository.findAll()).thenReturn(Arrays.asList(recentUser, nullDateUser, oldUser));
        when(userRepository.count()).thenReturn(3L);

        Stats stats = statsResource.getAll();

        List<PeriodDelta> daily = stats.submissions.periods.get(0);
        assertThat(daily.get(0).delta).isEqualTo(2); // today: todayA + todayB
        assertThat(daily.get(1).delta).isEqualTo(0); // yesterday
        assertThat(daily.get(2).delta).isEqualTo(1); // 2 days ago

        List<PeriodDelta> monthly = stats.submissions.periods.get(1);
        assertThat(monthly.get(2).delta).isEqualTo(1); // 2 months ago
        long totalMonthly = monthly.stream().mapToLong(p -> p.delta).sum();
        assertThat(totalMonthly).isEqualTo(4); // excludes null and 3-years-ago

        List<PeriodDelta> userMonthly = stats.users.periods.get(0);
        assertThat(userMonthly.get(0).delta).isEqualTo(1); // recentUser counted despite oldUser at tail

        ArgumentCaptor<ZonedDateTime> sinceCaptor = ArgumentCaptor.forClass(ZonedDateTime.class);
        verify(submissionRepository).findUploadDatesSince(sinceCaptor.capture());
        assertThat(sinceCaptor.getValue()).isEqualTo(monthly.get(monthly.size() - 1).timestamp);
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
