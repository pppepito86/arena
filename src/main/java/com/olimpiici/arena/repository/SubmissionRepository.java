package com.olimpiici.arena.repository;

import java.time.ZonedDateTime;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.stream.Stream;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import com.olimpiici.arena.domain.CompetitionProblem;
import com.olimpiici.arena.domain.Submission;
import com.olimpiici.arena.domain.User;


/**
 * Spring Data  repository for the Submission entity.
 */
@SuppressWarnings("unused")
@Repository
public interface SubmissionRepository extends JpaRepository<Submission, Long> {

    @Query("select submission from Submission submission where submission.user.login = ?#{principal.username}")
    List<Submission> findByUserIsCurrentUser();

    @Query("select submission from Submission submission"
        + " left join fetch submission.user"
        + " left join fetch submission.competitionProblem cp"
        + " left join fetch cp.problem"
        + " where submission.verdict='waiting' or submission.verdict='judging'"
        + " order by submission.id desc")
    List<Submission> findQueue();

    @Query("select submission from Submission submission"
        + " where submission.verdict='' and submission.user.id != 4") // Empty verdict and not author solution
    List<Submission> findBadSubmissions();

    @Query("select year(s.uploadDate), month(s.uploadDate), count(s), count(distinct s.user.id) "
        + "from Submission s "
        + "where s.uploadDate >= :since "
        + "group by year(s.uploadDate), month(s.uploadDate)")
    List<Object[]> findMonthlySubmissionAndUserStatsSince(@Param("since") ZonedDateTime since);

    @Query("select year(s.uploadDate), month(s.uploadDate), day(s.uploadDate), count(s), count(distinct s.user.id) "
        + "from Submission s "
        + "where s.uploadDate >= :since "
        + "group by year(s.uploadDate), month(s.uploadDate), day(s.uploadDate)")
    List<Object[]> findDailySubmissionAndUserStatsSince(@Param("since") ZonedDateTime since);

    @Query(
        value =
            " select * from submission" +
            " where upload_date " +
            "   between DATE_SUB(NOW(), INTERVAL ?1 DAY) and DATE_SUB(NOW(), INTERVAL ?2 DAY)",
        nativeQuery = true
    )
    List<Submission> findSubmissionsInPeriod(Integer fromDaysBack, Integer toDaysBack);

    @Query(
        value =
            " select upload_date " +
            " from submission" +
            " where user_id = ?" +
            " order by id desc " +
            " limit 1",
        nativeQuery = true
    )
    Optional<java.sql.Timestamp> findLastByUser(Long userId);

    @Query(
        value =
            " select count(*) " +
            " from submission" +
            " where user_id = ?" +
            " and upload_date > DATE_SUB(NOW(), INTERVAL 1 DAY)",
        nativeQuery = true
    )
    Integer numSubmissionsLastDay(Long userId);

    List<Submission> findByUser(User user);

    Page<Submission> findByUser(User user, Pageable pageable);

    List<Submission> findAllByCompetitionProblem(
    		CompetitionProblem competitionProblem);

    Page<Submission> findByCompetitionProblem(
    		CompetitionProblem competitionProblem, Pageable pageable);

    List<Submission> findByCompetitionProblemAndUser(
    		CompetitionProblem competitionProblem, User user);

    Page<Submission> findByCompetitionProblemAndUser(
    		CompetitionProblem competitionProblem, User user, Pageable pageable);

    Page<Submission> findByUserAndCompetitionProblemIn(
    		User user, Collection<CompetitionProblem> competitionProblem, Pageable pageable);

    List<Submission> findByUserAndCompetitionProblemIn(
    		User user, Collection<CompetitionProblem> competitionProblem);

    Page<Submission> findByCompetitionProblemIn(
    		Collection<CompetitionProblem> competitionProblem, Pageable pageable);

    Stream<Submission> findByCompetitionProblemIn(
    		Collection<CompetitionProblem> competitionProblem);

    List<Submission> findByVerdict(String verdict);

    @Query(
        value =
            " select max(points)" +
            " from submission" +
            " where user_id = :userId" +
            " and competition_problem_id = :competitionProblemId" +
            " and id != :submissionId",
        nativeQuery = true
    )
    Integer findMaxPointsForOtherSubmissions(
            @Param("userId") Long userId,
            @Param("competitionProblemId") Long competitionProblemId,
            @Param("submissionId") Long submissionId);

    @Query(
        value =
            " select competition_problem_id, coalesce(max(points), 0)" +
            " from submission" +
            " where user_id = :userId" +
            " and competition_problem_id is not null" +
            " group by competition_problem_id",
        nativeQuery = true
    )
    List<Object[]> findMaxPointsPerProblemForUser(@Param("userId") Long userId);

    Optional<Submission> findByTagsId(Long tagsId);

    @Query("select s.competitionProblem.problem.id, count(s), "
        + "sum(case when s.user.id in (:excludedUserIds) then 0L else 1L end), max(s.uploadDate) "
        + "from Submission s "
        + "where s.competitionProblem is not null and s.competitionProblem.problem is not null "
        + "group by s.competitionProblem.problem.id")
    List<Object[]> summarizeSubmissionsByProblem(@Param("excludedUserIds") Collection<Long> excludedUserIds);

    @Query("select s.id, s.uploadDate, u.login, p.title from Submission s "
        + "join s.user u "
        + "left join s.competitionProblem cp "
        + "left join cp.problem p "
        + "where s.verdict = '' and u.id <> 4 "
        + "order by s.id desc")
    List<Object[]> findBadSubmissionSummaries();
}
