package com.olimpiici.arena.repository;


import java.util.Collection;
import java.util.List;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import com.olimpiici.arena.domain.Competition;
import com.olimpiici.arena.domain.CompetitionProblem;


/**
 * Spring Data  repository for the CompetitionProblem entity.
 */
@SuppressWarnings("unused")
@Repository
public interface CompetitionProblemRepository extends JpaRepository<CompetitionProblem, Long> {
	Page<CompetitionProblem> findByCompetition(Competition parent, Pageable pageable);

	List<CompetitionProblem> findByCompetition(Competition parent);

	List<CompetitionProblem> findByCompetitionIn(Collection<Competition> parent);

	List<CompetitionProblem> findByProblemId(Long problemId);

	@Query("select p.id, cp.competition.id, cp.id, ccp.id "
		+ "from CompetitionProblem cp "
		+ "join cp.problem p "
		+ "left join p.canonicalCompetitionProblem ccp "
		+ "where p.id in :problemIds and cp.competition is not null "
		+ "order by cp.id asc")
	List<Object[]> findProblemRouteIds(@Param("problemIds") Collection<Long> problemIds);

	@Query(value = "select id, competition_id from competition_problem where competition_id is not null", nativeQuery = true)
	List<Object[]> findAllIdAndCompetitionId();
}
