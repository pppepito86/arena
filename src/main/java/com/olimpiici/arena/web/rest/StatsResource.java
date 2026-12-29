package com.olimpiici.arena.web.rest;

import java.time.Instant;
import java.time.LocalDate;
import java.time.Period;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;
import java.util.stream.Collectors;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.olimpiici.arena.domain.CompetitionProblem;
import com.olimpiici.arena.domain.Problem;
import com.olimpiici.arena.domain.Submission;
import com.olimpiici.arena.domain.User;
import com.olimpiici.arena.repository.ProblemRepository;
import com.olimpiici.arena.repository.SubmissionRepository;
import com.olimpiici.arena.repository.UserRepository;
import com.olimpiici.arena.service.dto.Stats;
import com.olimpiici.arena.service.dto.Stats.Metric;
import com.olimpiici.arena.service.dto.Stats.PeriodDelta;
import com.olimpiici.arena.service.dto.Stats.Queue;
import com.olimpiici.arena.service.dto.Stats.QueuedSubmission;

/**
 * REST controller for getting the audit events.
 */
@RestController
@RequestMapping("/management/stats")
public class StatsResource {

    private static final Logger log = LoggerFactory.getLogger(StatsResource.class);

    private static final int DAILY_HISTORY_MONTHS = 5;
    private static final int MONTHLY_HISTORY_MONTHS = 60;

    private final SubmissionRepository submissionRepository;

    private final ProblemRepository problemRepository;

    private final UserRepository userRepository;

    public StatsResource(SubmissionRepository submissionRepository,
    ProblemRepository problemRepository,
            UserRepository userRepository) {
        this.submissionRepository = submissionRepository;
        this.problemRepository = problemRepository;
        this.userRepository = userRepository;
    }

    @GetMapping
    public Stats getAll() {
		Runtime r = Runtime.getRuntime();
		long memStart = r.totalMemory() - r.freeMemory();
		long timeStart = System.nanoTime();

        ZonedDateTime nowUtc = ZonedDateTime.now(ZoneOffset.UTC);
        Stats stats = new Stats();
        stats.users = collectUserStats(nowUtc);
        populateSubmissionAndActiveUserStats(stats, nowUtc);
        stats.problems.total = problemRepository.count();
        stats.problems.submitable = problemRepository.findAll().stream()
            .filter(p -> p.getVersion() != null && p.getVersion() > 0)
            .count();
        stats.queue = collectQueueStats();
        stats.badSubmissionIds = submissionRepository.findBadSubmissions().stream()
            .map(s -> s.getId())
            .collect(Collectors.toList());

        long memEnd = r.totalMemory() - r.freeMemory();
        long timeEnd = System.nanoTime();
        log.debug("stats request finished in " + (timeEnd - timeStart)/1e9 + " s  "
        		+ (memEnd - memStart) / (1024 * 1024) + " MB mem");

        return stats;
    }

    @GetMapping("/queue")
    public Queue getQueue() {
        return collectQueueStats();
    }

    private Metric collectUserStats(ZonedDateTime nowUtc) {
        Metric m = new Metric();
        m.total = userRepository.count();

        List<PeriodDelta> periods = getPeriodsOfMonths(nowUtc, MONTHLY_HISTORY_MONTHS);
        List<User> users = userRepository.findAll();
        collectStats(users, u -> u.getCreatedDate(), periods);
        m.periods.add(periods);
        return m;
    }

    private void populateSubmissionAndActiveUserStats(Stats stats, ZonedDateTime nowUtc) {
        stats.submissions = new Metric();
        stats.submissions.total = submissionRepository.count();
        stats.activeUsers = new Metric();

        ZonedDateTime startOfToday = nowUtc.truncatedTo(ChronoUnit.DAYS);
        LocalDate today = startOfToday.toLocalDate();
        int dailyDays = (int) ChronoUnit.DAYS.between(startOfToday.minusMonths(DAILY_HISTORY_MONTHS), startOfToday);

        List<PeriodDelta> dailySubmissions = getPeriodsOfDays(startOfToday, dailyDays);
        List<PeriodDelta> dailyActiveUsers = getPeriodsOfDays(startOfToday, dailyDays);
        List<PeriodDelta> monthlySubmissions = getPeriodsOfMonths(nowUtc, MONTHLY_HISTORY_MONTHS);
        List<PeriodDelta> monthlyActiveUsers = getPeriodsOfMonths(nowUtc, MONTHLY_HISTORY_MONTHS);

        ZonedDateTime oldestDaily = dailySubmissions.get(dailySubmissions.size() - 1).timestamp;
        for (Object[] row : submissionRepository.findDailySubmissionAndUserStatsSince(oldestDaily)) {
            LocalDate day = LocalDate.of(
                ((Number) row[0]).intValue(),
                ((Number) row[1]).intValue(),
                ((Number) row[2]).intValue());
            long idx = ChronoUnit.DAYS.between(day, today);
            if (idx >= 0 && idx < dailySubmissions.size()) {
                dailySubmissions.get((int) idx).delta = ((Number) row[3]).longValue();
                dailyActiveUsers.get((int) idx).delta = ((Number) row[4]).longValue();
            }
        }

        int nowYear = today.getYear();
        int nowMonth = today.getMonthValue();
        ZonedDateTime oldestMonthly = monthlySubmissions.get(monthlySubmissions.size() - 1).timestamp;
        for (Object[] row : submissionRepository.findMonthlySubmissionAndUserStatsSince(oldestMonthly)) {
            int idx = (nowYear - ((Number) row[0]).intValue()) * 12 + (nowMonth - ((Number) row[1]).intValue());
            if (idx >= 0 && idx < monthlySubmissions.size()) {
                monthlySubmissions.get(idx).delta = ((Number) row[2]).longValue();
                monthlyActiveUsers.get(idx).delta = ((Number) row[3]).longValue();
            }
        }

        stats.submissions.periods.add(dailySubmissions);
        stats.submissions.periods.add(monthlySubmissions);
        stats.activeUsers.periods.add(monthlyActiveUsers);
        stats.activeUsers.periods.add(dailyActiveUsers);
    }

    private Queue collectQueueStats() {
        Queue queue = new Queue();
        List<Submission> submissionsInQueue = submissionRepository.findQueue();
        queue.submissionIds = submissionsInQueue.stream()
            .map(s -> s.getId())
            .collect(Collectors.toList());

        // Show currently judging submissions first, then waiting submissions oldest-first (FIFO)
        List<QueuedSubmission> queuedSubmissions = new ArrayList<>(submissionsInQueue.size());
        for (int i = submissionsInQueue.size() - 1; i >= 0; i--) {
            Submission s = submissionsInQueue.get(i);
            if ("judging".equals(s.getVerdict())) {
                queuedSubmissions.add(toQueuedSubmission(s));
            }
        }
        for (int i = submissionsInQueue.size() - 1; i >= 0; i--) {
            Submission s = submissionsInQueue.get(i);
            if (!"judging".equals(s.getVerdict())) {
                queuedSubmissions.add(toQueuedSubmission(s));
            }
        }
        queue.submissions = queuedSubmissions;

        queue.ageMins = 0;

        if (!submissionsInQueue.isEmpty()) {
            queue.ageMins = -1;
            for (int i = submissionsInQueue.size() - 1; i >= 0; i--) {
                ZonedDateTime oldestSubmitTime = submissionsInQueue.get(i).getUploadDate();
                if (oldestSubmitTime != null) {
                    queue.ageMins = (int) ChronoUnit.MINUTES.between(oldestSubmitTime, ZonedDateTime.now());
                    break;
                }
            }
        }

        return queue;
    }

    private QueuedSubmission toQueuedSubmission(Submission s) {
        QueuedSubmission item = new QueuedSubmission();
        item.id = s.getId();
        item.verdict = s.getVerdict();
        item.author = formatAuthor(s.getUser());
        CompetitionProblem cp = s.getCompetitionProblem();
        Problem problem = cp != null ? cp.getProblem() : null;
        item.problemName = problem != null ? problem.getTitle() : null;
        return item;
    }

    private String formatAuthor(User user) {
        if (user == null) {
            return null;
        }
        String first = user.getFirstName() != null ? user.getFirstName().trim() : "";
        String last = user.getLastName() != null ? user.getLastName().trim() : "";
        String fullName = (first + " " + last).trim();
        if (!fullName.isEmpty()) {
            return fullName;
        }
        return user.getLogin();
    }

    /**
     * If today is 12-12-2021 the functions returns periods starting at 01-12-2021,
     * 01-11-2021, etc up to "last" months ago (UTC).
     */
    private List<PeriodDelta> getPeriodsOfMonths(ZonedDateTime nowUtc, int last) {
        List<PeriodDelta> periods = new ArrayList<>(last + 1);
        ZonedDateTime beginningOfMonth = nowUtc
            .toLocalDate()
            .withDayOfMonth(1)
            .atStartOfDay(ZoneOffset.UTC);

        for (int i = 0; i <= last; i++) {
            ZonedDateTime beginning = beginningOfMonth.minus(Period.ofMonths(i));
            String name = beginning.getMonth().name().substring(0, 3);
            periods.add(new PeriodDelta(name, beginning));
        }
        return periods;
    }

    /**
     * Returns a list of periods up to "last" day ago (UTC).
     * The first element is the beginning of the current day.
     */
    private List<PeriodDelta> getPeriodsOfDays(ZonedDateTime beginningOfDay, int last) {
        List<PeriodDelta> periods = new ArrayList<>(last + 1);

        for (int i = 0; i <= last; i++) {
            ZonedDateTime beginning = beginningOfDay.minus(Period.ofDays(i));
            String name = beginning.getDayOfMonth() + " " + beginning.getMonth().name().substring(0, 3);
            periods.add(new PeriodDelta(name, beginning));
        }
        return periods;
    }

    private static <T> List<PeriodDelta> collectStats(List<T> entities,
    		Function<T, Instant> getTime,
    		List<PeriodDelta> periods) {
        if (periods.isEmpty()) {
            return periods;
        }
        Instant[] periodStarts = new Instant[periods.size()];
        for (int i = 0; i < periods.size(); i++) {
            periodStarts[i] = periods.get(i).timestamp.toInstant();
        }
        Instant oldest = periodStarts[periodStarts.length - 1];

        for (T entity : entities) {
            if (entity == null) {
                continue;
            }
            Instant time = getTime.apply(entity);
            if (time == null || time.isBefore(oldest)) {
                continue;
            }
            for (int p = 0; p < periodStarts.length; p++) {
                if (!time.isBefore(periodStarts[p])) {
                    periods.get(p).delta++;
                    break;
                }
            }
        }
        return periods;
    }
}
