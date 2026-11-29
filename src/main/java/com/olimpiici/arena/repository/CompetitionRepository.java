package com.olimpiici.arena.repository;

import java.time.ZonedDateTime;
import java.util.Collection;
import java.util.List;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import com.olimpiici.arena.domain.Competition;


/**
 * Spring Data repository for the Competition entity.
 * This interface handles database operations for competitions, including custom
 * complex queries for calculating user standings and rankings.
 */
@SuppressWarnings("unused")
@Repository
public interface CompetitionRepository extends JpaRepository<Competition, Long> {

	/**
	 * Finds sub-competitions belonging to a specific parent competition, with support for pagination.
	 */
	Page<Competition> findByParent(Competition parent, Pageable pageable);

	/**
	 * Finds all sub-competitions belonging to a specific parent competition.
	 */
	List<Competition> findByParent(Competition parent);

	/**
	 * Finds all sub-competitions that belong to any of the provided parent competitions.
	 */
	List<Competition> findByParentIn(Collection<Competition> parent);

	/**
	 * Returns lightweight [id, parent_id] pairs for all competitions in the tree.
	 */
	@Query(value = "select id, parent_id from competition", nativeQuery = true)
	List<Object[]> findAllIdAndParentId();

	/**
	 * Calculates the overall user standings (rankings) across the entire platform
	 * for a time window starting at {@code timeSince}.
	 * Uses single-pass conditional aggregation over the covering index
	 * {@code idx_submission_user_cp_date_pts}.
	 *
	 * @param timeSince The starting point in time for calculating point deltas.
	 * @param pageOffset Pagination offset.
	 * @param pageSize Number of records per page.
	 * @return A list of objects containing user ID, names, and total points gained.
	 */
	@Query(
		value =
			" select per_problem.user_id, "
			+ "     jhi_user.first_name,"
			+ "     jhi_user.last_name, "
			+ "     coalesce(sum(per_problem.delta_points), 0) as total_points"
			+ " from ("
			+ "     select user_id,"
			+ "            competition_problem_id,"
			+ "            coalesce(max(points), 0) - coalesce(max(case when upload_date < :timeSince then points end), 0) as delta_points"
			+ "     from submission"
			+ "     where user_id != 4"     // Not the author
			+ "       and user_id != 2032"  // Not Pesho Orgov
			+ "     group by user_id, competition_problem_id"
			+ " ) as per_problem"
			+ " join jhi_user"
			+ " on jhi_user.id = per_problem.user_id"
			+ " group by per_problem.user_id, jhi_user.first_name, jhi_user.last_name"
			+ " order by total_points desc"
			+ " limit :pageOffset, :pageSize ;",
		nativeQuery = true
	)
	List<Object[]> getRootStandings(@Param("timeSince") ZonedDateTime timeSince, @Param("pageOffset") long pageOffset, @Param("pageSize") long pageSize);

	/**
	 * Gets the total number of unique users who have made at least one submission
	 * since the specified time. This is used for calculating the number of pages
	 * in the global standings.
	 */
	@Query(
		value =
			"select count(distinct user_id)"
			+ " from submission"
			+ " where user_id != 4 " // Not the author
			+ " and user_id != 2032"  // Not Pesho Orgov
			+ " and upload_date > :timeSince ;",
		nativeQuery = true
	)
	Integer getRootStandingsSize(@Param("timeSince") ZonedDateTime timeSince);

	/**
	 * Calculates overall points gained by a single user across the entire platform
	 * since {@code timeSince} without passing a list of all competition problem IDs.
	 */
	@Query(
		value =
			" select per_problem.user_id, "
			+ "     jhi_user.first_name,"
			+ "     jhi_user.last_name, "
			+ "     coalesce(sum(per_problem.delta_points), 0) as total_points"
			+ " from ("
			+ "     select user_id,"
			+ "            competition_problem_id,"
			+ "            coalesce(max(points), 0) - coalesce(max(case when upload_date < :timeSince then points end), 0) as delta_points"
			+ "     from submission"
			+ "     where user_id = :userId"
			+ "       and user_id != 4"     // Not the author
			+ "       and user_id != 2032"  // Not Pesho Orgov
			+ "     group by user_id, competition_problem_id"
			+ " ) as per_problem"
			+ " join jhi_user"
			+ " on jhi_user.id = per_problem.user_id"
			+ " group by per_problem.user_id, jhi_user.first_name, jhi_user.last_name ;",
		nativeQuery = true
	)
	List<Object[]> getRootUserPoints(@Param("timeSince") ZonedDateTime timeSince, @Param("userId") Long userId);

	/**
	 * Internal query snippet that calculates point deltas for a specific set of problems
	 * in a single pass with predicates pushed inside the GROUP BY.
	 */
	String tableWithStandingsPerProblem =
			  " ("
			+ "     select user_id,"
			+ "            competition_problem_id,"
			+ "            coalesce(max(points), 0) - coalesce(max(case when upload_date < :timeSince then points end), 0) as delta_points"
			+ "     from submission"
			+ "     where competition_problem_id in :problemIds"
			+ "       and user_id != 4"     // Not the author
			+ "       and user_id != 2032"  // Not Pesho Orgov
			+ "     group by competition_problem_id, user_id"
			+ " ) as per_problem"
			+ " join jhi_user"
			+ " on jhi_user.id = per_problem.user_id";

	/**
	 * Internal query snippet for a single user's point deltas across a set of problems.
	 */
	String tableWithUserStandingsPerProblem =
			  " ("
			+ "     select user_id,"
			+ "            competition_problem_id,"
			+ "            coalesce(max(points), 0) - coalesce(max(case when upload_date < :timeSince then points end), 0) as delta_points"
			+ "     from submission"
			+ "     where user_id = :userId"
			+ "       and competition_problem_id in :problemIds"
			+ "       and user_id != 4"     // Not the author
			+ "       and user_id != 2032"  // Not Pesho Orgov
			+ "     group by user_id, competition_problem_id"
			+ " ) as per_problem"
			+ " join jhi_user"
			+ " on jhi_user.id = per_problem.user_id";

	String aggregatedSelectPrefix =
			  " select per_problem.user_id, "
			+ "     jhi_user.first_name,"
			+ "     jhi_user.last_name, "
			+ "     coalesce(sum(per_problem.delta_points), 0) as total_points"
			+ " from";

	String perProblemSelectPrefix =
			  " select per_problem.user_id, "
			+ "     jhi_user.first_name,"
			+ "     jhi_user.last_name, "
			+ "     coalesce(sum(per_problem.delta_points), 0) as total_points,"
			// Here we use CONCAT('', json) as a hack to convert to a variable length string.
			// The alternatives are to use
			//    - CONVERT(json, CHAR) which works in MySQL but H2 (in unit tests) truncates to a single string
			//    - CONVERT(json, VARCHAR) which works only in H2, and is not valid syntax in MySQL
			+ "     CONCAT('',"
			+ "         JSON_OBJECTAGG("
			+ "             per_problem.competition_problem_id, "
			+ "             per_problem.delta_points"
			+ "         )"
			+ "     ) as problems"
			+ " from";

	String groupByUserClause =
			" group by per_problem.user_id, jhi_user.first_name, jhi_user.last_name";

	/**
	 * Calculates user standings for a specific subset of problems since {@code timeSince}.
	 */
	@Query(
		value = aggregatedSelectPrefix + tableWithStandingsPerProblem
			+ groupByUserClause
			+ " order by total_points desc"
			+ " limit :pageOffset , :pageSize ;",
		nativeQuery = true
	)
	List<Object[]> getAggregatedStandingsForProblems(@Param("timeSince") ZonedDateTime timeSince, @Param("problemIds") List<Long> problemIds, @Param("pageOffset") long pageOffset, @Param("pageSize") long pageSize);

	/**
	 * Gets the total number of unique users who submitted solutions to the
	 * specified problems since the given time.
	 */
	@Query(
		value =
			"select count(distinct user_id)"
			+ " from submission"
			+ " where user_id != 4 " // Not the author
			+ " and user_id != 2032"  // Not Pesho Orgov
			+ " and upload_date > :timeSince"
			+ " and competition_problem_id in :problemIds ;",
		nativeQuery = true
	)
	Integer getAggregatedStandingsSizeForProblems(@Param("timeSince") ZonedDateTime timeSince, @Param("problemIds") List<Long> problemIds);

	/**
	 * Calculates the total points gained by a specific user for a specific set of problems since {@code timeSince}.
	 */
	@Query(
		value = aggregatedSelectPrefix + tableWithUserStandingsPerProblem
			+ groupByUserClause + " ;",
		nativeQuery = true
	)
	List<Object[]> getAggregatedUserPointsForProblems(@Param("timeSince") ZonedDateTime timeSince, @Param("problemIds") List<Long> problemIds, @Param("userId") Long userId);

	/**
	 * Calculates detailed standings for a set of problems since {@code timeSince},
	 * including a breakdown of points for each individual problem formatted as a JSON string.
	 */
	@Query(
		value = perProblemSelectPrefix + tableWithStandingsPerProblem
			+ groupByUserClause
			+ " order by total_points desc"
			+ " limit :pageOffset , :pageSize ;",
		nativeQuery = true
	)
	List<Object[]> getStandingsPerProblemForProblems(@Param("timeSince") ZonedDateTime timeSince, @Param("problemIds") List<Long> problemIds, @Param("pageOffset") long pageOffset, @Param("pageSize") long pageSize);

	/**
	 * Gets the detailed point breakdown (including per-problem scores) for a
	 * single specific user across a set of problems since {@code timeSince}.
	 */
	@Query(
		value = perProblemSelectPrefix + tableWithUserStandingsPerProblem
			+ groupByUserClause + " ;",
		nativeQuery = true
	)
	List<Object[]> getUserPointsPerProblem(@Param("timeSince") ZonedDateTime timeSince, @Param("problemIds") List<Long> problemIds, @Param("userId") Long userId);

	/**
	 * Retrieves the maximum points achieved by a specific user for each problem
	 * in a provided list. This is a simpler version that doesn't calculate
	 * time-based deltas.
	 *
	 * @param compProblemIds List of competition problems to check.
	 * @param userId ID of the user.
	 * @return List of pairs [competition_problem_id, max_points].
	 */
	@Query(
			value = "select competition_problem_id, coalesce(max(points), 0)"
					+ " from submission"
					+ " where user_id = :userId "
					+ " and competition_problem_id in :compProblemIds"
					+ " group by competition_problem_id;",
			nativeQuery = true
		)
	List<Object[]> getSimpleUserPointsPerProblem(@Param("compProblemIds") List<Long> compProblemIds, @Param("userId") Long userId);

	String problemStandingsPrefix =
			" select best.user_id, u.first_name, u.last_name, best.max_points,"
			+ "      coalesce("
			+ "          min(case when s.time_in_millis >= 0 then s.time_in_millis end),"
			+ "          max(case when s.time_in_millis < 0 then s.time_in_millis end)"
			+ "      ) as best_time"
			+ " from ("
			+ "     select user_id, max(points) as max_points"
			+ "     from submission"
			+ "     where competition_problem_id = :compProbId"
			+ "       and points > 0"
			+ "       and user_id != 4 and user_id != 2032";

	String problemStandingsSuffix =
			"     group by user_id"
			+ " ) as best"
			+ " join jhi_user u on u.id = best.user_id"
			+ " left join submission s"
			+ "   on s.competition_problem_id = :compProbId"
			+ "  and s.user_id = best.user_id"
			+ "  and s.points = best.max_points"
			+ " group by best.user_id, u.first_name, u.last_name, best.max_points";

	/** Standings for a single problem, ordered by max points desc then fastest max-score time (ms) asc. */
	@Query(
		value = "select * from (" + problemStandingsPrefix + problemStandingsSuffix + ") as ranked"
			+ " order by ranked.max_points desc,"
			+ "          case when ranked.best_time is null then 2 when ranked.best_time < 0 then 1 else 0 end asc,"
			+ "          abs(ranked.best_time) asc, ranked.user_id asc"
			+ " limit :pageOffset, :pageSize ;",
		nativeQuery = true
	)
	List<Object[]> getProblemStandings(
			@Param("compProbId") Long compProbId,
			@Param("pageOffset") long pageOffset,
			@Param("pageSize") long pageSize);

	/** Number of unique non-excluded users with positive points on a single problem. */
	@Query(
		value = "select count(distinct user_id) from submission"
			+ " where competition_problem_id = :compProbId and points > 0 and user_id != 4 and user_id != 2032 ;",
		nativeQuery = true
	)
	Integer getProblemStandingsSize(@Param("compProbId") Long compProbId);

	/** Single user's max points and fastest max-score time (ms) for a single problem. */
	@Query(
		value = problemStandingsPrefix + " and user_id = :userId" + problemStandingsSuffix + " ;",
		nativeQuery = true
	)
	List<Object[]> getProblemUserPoints(@Param("compProbId") Long compProbId, @Param("userId") Long userId);
}
