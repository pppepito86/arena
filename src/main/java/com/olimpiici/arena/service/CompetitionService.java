package com.olimpiici.arena.service;

import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.time.Period;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.cache.Cache;
import org.springframework.cache.CacheManager;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronizationAdapter;
import org.springframework.transaction.support.TransactionSynchronizationManager;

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
import com.olimpiici.arena.service.dto.SubmissionDTO;
import com.olimpiici.arena.service.mapper.CompetitionMapper;
import com.olimpiici.arena.service.mapper.CompetitionProblemMapper;
import com.olimpiici.arena.service.mapper.ProblemMapper;
import com.olimpiici.arena.service.mapper.SubmissionMapper;
import com.olimpiici.arena.service.util.IntUtil;

/**
 * Service implementation for managing Competition.
 * <p>
 * This service handles the competition hierarchy, problem assignment within
 * competitions, and complex point/standings calculations across the competition tree.
 */
@Service
@Transactional
public class CompetitionService {

    private final Logger log = LoggerFactory.getLogger(CompetitionService.class);

    public static final String COMPETITION_SUBTREE_PROBLEMS_CACHE = "competitionSubtreeProblems";
    public static final String COMPETITION_TREE_STRUCTURE_CACHE = "competitionTreeStructure";
    public static final String STANDINGS_CACHE = "standings";
    public static final String USER_COMPETITION_POINTS_CACHE = "userCompetitionPoints";
    public static final int ALL_TIME_WEEKS_THRESHOLD = 5200;
    public static final int MAX_POINTS_PER_PROBLEM = 100;
    private static final String TREE_STRUCTURE_CACHE_KEY = "tree";

    @Autowired
    private CompetitionRepository competitionRepository;

    @Autowired
    private CompetitionProblemRepository competitionProblemRepository;

    @Autowired
    private SubmissionRepository submissionRepository;

    @Autowired
    private CompetitionMapper competitionMapper;

    @Autowired
    private ProblemMapper problemMapper;

    @Autowired
    private CompetitionProblemMapper competitionProblemMapper;

    @Autowired
    private SubmissionMapper submissionMapper;

    @Autowired
    private UserRepository userRepository;

	@Autowired
    private ProblemRepository problemRepository;

    @Autowired(required = false)
    private CacheManager cacheManager;

	private final int MAX_PROBLEM_COLUMNS = 10;

    /**
     * Save a competition.
     *
     * @param competitionDTO the entity to save
     * @return the persisted entity
     */
    public CompetitionDTO save(CompetitionDTO competitionDTO) {
        log.debug("Request to save Competition : {}", competitionDTO);

        Competition competition = competitionMapper.toEntity(competitionDTO);
        competition = competitionRepository.save(competition);
        evictCompetitionTreeCache(cacheManager);
        return competitionMapper.toDto(competition);
    }

    /**
     * Get all the competitions.
     *
     * @param pageable the pagination information
     * @return the list of entities
     */
    @Transactional(readOnly = true)
    public Page<CompetitionDTO> findAll(Pageable pageable) {
        log.debug("Request to get all Competitions");
        return competitionRepository.findAll(pageable)
            .map(competitionMapper::toDto);
    }

    /**
     * Get one competition by id.
     *
     * @param id the id of the entity
     * @return the entity
     */
    @Transactional(readOnly = true)
    public Optional<CompetitionDTO> findOne(Long id) {
        log.debug("Request to get Competition : {}", id);
        return competitionRepository.findById(id)
            .map(competitionMapper::toDto);
    }

    /**
     * Delete the competition by id.
     *
     * @param id the id of the entity
     */
    public void delete(Long id) {
        log.debug("Request to delete Competition : {}", id);
        competitionRepository.deleteById(id);
        evictCompetitionTreeCache(cacheManager);
    }

	/**
	 * Finds all immediate child competitions for a given parent.
	 *
	 * @param id parent competition ID
	 * @param pageable pagination info
	 * @return page of child competitions
	 */
	public Page<CompetitionDTO> findChildren(Long id, Pageable pageable) {
		log.debug("Request to get all children for Competition {}", id);
		Optional<Competition> parent = competitionRepository.findById(id);
		if (parent.isPresent()) {
	        return competitionRepository.findByParent(parent.get(), pageable)
	            .map(competitionMapper::toDto);
		} else {
			return Page.empty(pageable);
		}
	}

	/**
	 * Generates the breadcrumb path from the root competition to the specified competition.
	 *
	 * @param id the competition ID
	 * @return list of competitions in the path, starting from the root
	 */
	public List<CompetitionDTO> findPathFromRoot(Long id) {
		if (id == null) {
			log.error("findPathFromRoot called for null id");
			return new ArrayList<CompetitionDTO>();
		}
		Optional<CompetitionDTO> res = competitionRepository.findById(id)
				.map(competitionMapper::toDto);
		if (!res.isPresent()) return null;

		CompetitionDTO curr = res.get();
		CompetitionDTO parent;
		List<CompetitionDTO> path = new ArrayList<CompetitionDTO>();
		path.add(curr);

		while (curr.getId() != curr.getParentId() && curr.getParentId() != null) {
			Optional<CompetitionDTO> parentRes = competitionRepository
					.findById(curr.getParentId())
					.map(competitionMapper::toDto);
			if (!parentRes.isPresent()) break;
			parent = parentRes.get();
			path.add(parent);
			curr = parent;
		}

		Collections.reverse(path);
		return path;
	}

	/**
	 * Finds all problems assigned to a specific competition.
	 *
	 * @param id competition ID
	 * @param pageable pagination info
	 * @return page of competition problems
	 */
	public Page<CompetitionProblemDTO> findProblems(Long id, Pageable pageable) {
		log.debug("Request to get all problems for Competition {}", id);
		Competition competition = competitionRepository.findById(id).get();

		Page<CompetitionProblemDTO> problems =
				competitionProblemRepository
				.findByCompetition(competition , pageable)
				.map(problem -> {
					CompetitionProblemDTO dto = competitionProblemMapper.toDto(problem);
					dto.setTitle(problem.getProblem().getTitle());
					return dto;
				});

		return problems;
	}

	/**
	 * Returns the underlying problem definition for a competition problem.
	 */
	public ProblemDTO findProblem(Long competitionProblem) {
		Problem problem = competitionProblemRepository
			.findById(competitionProblem)
			.get()
			.getProblem();

		ProblemDTO dto = problemMapper.toDto(problem);
		return dto;
	}

	/**
	 * Calculates the maximum points achieved by a user for a specific problem.
	 */
	public Integer findPointsForCompetitionProblem(User user, Long competitionProblemId) {
		CompetitionProblem competitionProblem = competitionProblemRepository
				.findById(competitionProblemId).get();
		return findPointsForCompetitionProblem(user, competitionProblem);
	}

	/**
	 * Calculates the maximum points achieved by a user for a specific problem.
	 */
	public Integer findPointsForCompetitionProblem(User user, CompetitionProblem competitionProblem) {
		return submissionRepository
				.findByCompetitionProblemAndUser(competitionProblem, user)
				.stream()
				.map(submission -> submission.getPoints())
				.reduce(0, IntUtil::safeMax);
	}

	/**
	 * Calculates the sum of maximum points achieved by a user across all
	 * problems in a specific competition.
	 */
	public Integer findPointsForCompetition(User user, Long competitionId) {
		Competition competition = competitionRepository.getOne(competitionId);
		return competitionProblemRepository
				.findByCompetition(competition)
				.stream()
				.map(cp -> findPointsForCompetitionProblem(user, cp))
				.reduce(0, IntUtil::safeSum);
	}

	/**
	 * Calculates the total points achievement for a user across the entire platform.
	 */
	public Integer findTotalPoints(User user) {
		return submissionRepository
				.findByUser(user)
				.stream()
				.collect(Collectors.groupingBy(
						Submission::getCompetitionProblem,
						Collectors.mapping(Submission::getPoints,
								Collectors.reducing(0, IntUtil::safeMax))))
				.values()
				.stream()
				.reduce(0, IntUtil::safeSum);
	}

	/**
	 * Cached standings entry point keyed by {@code (competitionId, filter, weeks, offset, pageSize)}.
	 * Uses a short-TTL Ehcache region ({@link #STANDINGS_CACHE}) that is also evicted when
	 * submission scores or competition tree structure change.
	 */
	public Page<UserPoints> findStandingsForWeeks(Long competitionId, Pageable pageable,
			Integer weeks, List<String> filter) {
		int effectiveWeeks = (weeks == null || weeks >= ALL_TIME_WEEKS_THRESHOLD) ? ALL_TIME_WEEKS_THRESHOLD : weeks;
		Object cacheKey = buildStandingsCacheKey(competitionId, filter, effectiveWeeks, pageable);
		Cache cache = cacheManager != null ? cacheManager.getCache(STANDINGS_CACHE) : null;
		if (cache != null) {
			CachedStandingsPage cached = cache.get(cacheKey, CachedStandingsPage.class);
			if (cached != null) {
				return new PageImpl<>(cached.content, pageable, cached.totalElements);
			}
		}

		ZonedDateTime from = ZonedDateTime.now().minus(Period.ofWeeks(effectiveWeeks));
		Page<UserPoints> page = findStandings(competitionId, pageable, from, filter);

		if (cache != null) {
			cache.put(cacheKey, new CachedStandingsPage(
					Collections.unmodifiableList(new ArrayList<>(page.getContent())),
					page.getTotalElements()));
		}
		return page;
	}

	static Object buildStandingsCacheKey(Long competitionId, List<String> filter,
			int effectiveWeeks, Pageable pageable) {
		return Arrays.asList(
				buildSubtreeCacheKey(competitionId, filter),
				effectiveWeeks,
				pageable.getOffset(),
				pageable.getPageSize());
	}

	private static final class CachedStandingsPage {
		final List<UserPoints> content;
		final long totalElements;

		CachedStandingsPage(List<UserPoints> content, long totalElements) {
			this.content = content;
			this.totalElements = totalElements;
		}
	}

	/**
	 *
	 * @param competitionId
	 * @param pageable
	 * @param from Start date for the standings generation.
	 * @param filter If null, no filtering is applied. Otherwise only sumbissions to problems
	 * in competitions with name equal to one of the elements of this list are considered.
	 * For exaple if filter = {'C', 'D'} only submissions for C and D group will be considered.
	 * @return
	 */
	public Page<UserPoints> findStandings(Long competitionId, Pageable pageable,
            ZonedDateTime from, List<String> filter) {
		log.debug("Calculating standings for competition {} from {} with filter {}", competitionId,
			from, filter == null ? "null" : filter.toString());

		List<Object[]> rawStandings;
		int size;
		if (competitionId == 1 && filter == null) {
			// For the root competition with no filters compute standing directly without
			// sending SQL filters for the problems. This is the most commonly requested standings.
			rawStandings = competitionRepository
					.getRootStandings(from, pageable.getOffset(), pageable.getPageSize());
			size = competitionRepository.getRootStandingsSize(from);
		} else {
			List<Long> problems = findAllProblemIdsInSubTree(competitionId, filter);

			if (problems.isEmpty()) {
				return new PageImpl<>(Collections.emptyList(), pageable, 0);
			}

			if (problems.size() <= MAX_PROBLEM_COLUMNS) {
				rawStandings = competitionRepository
						.getStandingsPerProblemForProblems(from, problems,
								pageable.getOffset(), pageable.getPageSize());
			} else {
				rawStandings = competitionRepository
						.getAggregatedStandingsForProblems(from, problems,
								pageable.getOffset(), pageable.getPageSize());
			}

			size = competitionRepository.getAggregatedStandingsSizeForProblems(from, problems);
		}

		List<UserPoints> standings = rawStandings.stream()
				.map(this::parseRawStandingsRow)
				.collect(Collectors.toList());
		return new PageImpl<>(standings, pageable, size);
	}

	/** Standings for a single problem ordered by points desc, then fastest time (ms) asc. */
	@Transactional(readOnly = true)
	public Page<UserPoints> findProblemStandings(Long compProbId, Pageable pageable) {
		log.debug("Calculating standings for competition problem {}", compProbId);
		List<Object[]> rawStandings = competitionRepository.getProblemStandings(
				compProbId, pageable.getOffset(), pageable.getPageSize());
		Integer size = competitionRepository.getProblemStandingsSize(compProbId);
		int total = size != null ? size : 0;

		List<UserPoints> standings = rawStandings.stream()
				.map(this::parseRawProblemStandingsRow)
				.collect(Collectors.toList());
		return new PageImpl<>(standings, pageable, total);
	}

	/** Best points and fastest time (ms) for a user on a problem, or {@code null} if none. */
	@Transactional(readOnly = true)
	public UserPoints findProblemPointsForUser(Long compProbId, Long userId) {
		List<Object[]> raw = competitionRepository.getProblemUserPoints(compProbId, userId);
		return raw.isEmpty() ? null : parseRawProblemStandingsRow(raw.get(0));
	}

	private UserPoints parseRawProblemStandingsRow(Object[] row) {
		Long userId = ((Number) row[0]).longValue();
		String firstName = convertToString(row[1]);
		String lastName = convertToString(row[2]);
		Integer points = row[3] != null ? ((Number) row[3]).intValue() : 0;
		Integer timeInMillis = row[4] != null ? ((Number) row[4]).intValue() : null;

		return new UserPoints(userId, firstName, lastName, points, timeInMillis);
	}

	/**
	 * Gets the points for a specific user within a competition subtree.
	 */
	public UserPoints findPointsForUser(Long competitionId, Long userId, ZonedDateTime from, List<String> filter) {
		if (competitionId == 1 && filter == null) {
			List<Object[]> raw = competitionRepository.getRootUserPoints(from, userId);
			if (raw.isEmpty()) {
				User user = userRepository.findById(userId).get();
				return new UserPoints(userId, user.getFirstName(), user.getLastName(), /*points=*/ 0);
			}
			return parseRawStandingsRow(raw.get(0));
		}

		List<Long> problems = findAllProblemIdsInSubTree(competitionId, filter);
		return findPointsForUser(problems, userId, from, filter);
	}

	/**
	 * Gets a map of maximum points per problem for a user.
	 */
	public Map<Long, Integer> findSimplePointsForUserPerProblem(List<Long> compProblemIds, Long userId) {
		Map<Long, Integer> pointsPerProblem = new HashMap<Long, Integer>();
		if (compProblemIds.isEmpty()) {
			// The SQL query below will crash if the set is empty,
			// so we prevent this by returning early.
			return pointsPerProblem;
		}

		List<Object[]> raw = competitionRepository.getSimpleUserPointsPerProblem(compProblemIds, userId);
		// 0 is the default if a problem is not returned but the SQL query
		for (Long problemId : compProblemIds) {
			pointsPerProblem.put(problemId, 0);
		}

		for (Object[] r : raw) {
			Long problemId = ((BigInteger)r[0]).longValue();
			Integer points = r[1] != null ? ((Number)r[1]).intValue() : 0;
			pointsPerProblem.put(problemId, points);
		}
		return pointsPerProblem;
	}

	/**
	 * Calculates points for a specific user across a list of problems.
	 */
	public UserPoints findPointsForUser(List<Long> compProblemIds, Long userId, ZonedDateTime from, List<String> filter) {
		if (compProblemIds.isEmpty()) {
			User user = userRepository.findById(userId).get();
			return new UserPoints(userId, user.getFirstName(), user.getLastName(), 0);
		}

		List<Object[]> raw = compProblemIds.size() <= MAX_PROBLEM_COLUMNS
				? competitionRepository.getUserPointsPerProblem(from, compProblemIds, userId)
				: competitionRepository.getAggregatedUserPointsForProblems(from, compProblemIds, userId);

		if (raw.isEmpty()) {
			User user = userRepository.findById(userId).get();
			return new UserPoints(userId, user.getFirstName(), user.getLastName(), /*points=*/ 0);
		}

		return parseRawStandingsRow(raw.get(0));
	}

	/**
	 * Maps raw database rows (Object[]) to UserPoints objects.
	 */
	private UserPoints parseRawStandingsRow(Object[] row) {
		Long userId = ((BigInteger)row[0]).longValue();
		String firstName = convertToString(row[1]);
		String lastName = convertToString(row[2]);
		Integer points = row[3] != null ? ((Number)row[3]).intValue() : 0;

		UserPoints userPoints = new UserPoints(userId, firstName, lastName, points);
		if (4 < row.length) {
			userPoints.perProblemJson = convertToString(row[4]);
		}

		return userPoints;
	}

	private String convertToString(Object value) {
		if (value == null) {
			return null;
		}
		if (value instanceof String) {
			return (String) value;
		}
		if (value instanceof byte[]) {
			return new String((byte[]) value, StandardCharsets.UTF_8);
		}
		return value.toString();
	}

	/**
	 * Finds all competitions in the subtree of the given competition.
	 */
	public List<Competition> findAllCompetitionsInSubTree(Competition competition) {
		return findAllCompetitionsInSubTree(competition, null);
	}

	private boolean matchesFilter(String name, List<String> filter) {
		if (filter == null) {
			return true;
		}
		if (name == null) {
			return false;
		}
		for (String f : filter) {
			if (name.equals(f)) {
				return true;
			}
		}
		return false;
	}

	/**
	 * Finds and filters competitions in the subtree.
	 */
	public List<Competition> findAllCompetitionsInSubTree(Competition competition, List<String> filter) {
		List<Competition> matchedRoots = new ArrayList<>();
		if (matchesFilter(competition.getLabel(), filter)) {
			matchedRoots.add(competition);
		} else {
			List<Competition> bfs = Collections.singletonList(competition);
			Set<Long> visited = new HashSet<>();
			if (competition.getId() != null) {
				visited.add(competition.getId());
			}
			// Find highest competitions in the subtree matching the filter using BFS.
			while (!bfs.isEmpty()) {
				List<Competition> next = competitionRepository.findByParentIn(bfs);
				List<Competition> nextBfs = new ArrayList<>();
				for (Competition c : next) {
					if (c.getId() != null && !visited.add(c.getId())) {
						continue;
					}
					if (matchesFilter(c.getLabel(), filter)) {
						matchedRoots.add(c);
					} else {
						nextBfs.add(c);
					}
				}
				bfs = nextBfs;
			}
		}

		// Collect all competitions in the subtrees of matchedRoots without duplicates.
		List<Competition> result = new ArrayList<>(matchedRoots);
		Set<Long> resultIds = new HashSet<>();
		for (Competition c : matchedRoots) {
			if (c.getId() != null) {
				resultIds.add(c.getId());
			}
		}
		List<Competition> bfs = matchedRoots;
		while (!bfs.isEmpty()) {
			List<Competition> next = competitionRepository.findByParentIn(bfs);
			List<Competition> nextBfs = new ArrayList<>();
			for (Competition c : next) {
				if (c.getId() == null || resultIds.add(c.getId())) {
					result.add(c);
					nextBfs.add(c);
				}
			}
			bfs = nextBfs;
		}

		return result;
	}

	/**
	 * Finds all competition problems in the subtree of the given competition.
	 */
	public List<CompetitionProblem> findAllProblemsInSubTree(Competition competition) {
		return findAllProblemsInSubTree(competition, null);
	}

	/**
	 * Finds all competition problems in the filtered subtree of the given competition.
	 */
	public List<CompetitionProblem> findAllProblemsInSubTree(Competition competition, List<String> filter) {
		List<Competition> competitions = findAllCompetitionsInSubTree(competition, filter);
		if (competitions.isEmpty()) {
			return Collections.emptyList();
		}
		List<CompetitionProblem> problems = competitionProblemRepository
			.findByCompetitionIn(competitions);
		return problems;
	}

	/**
	 * Finds all distinct competition problem IDs in the filtered subtree of a competition,
	 * caching the result in Ehcache to avoid repeated tree traversals.
	 */
	@SuppressWarnings("unchecked")
	public List<Long> findAllProblemIdsInSubTree(Long competitionId, List<String> filter) {
		Object cacheKey = buildSubtreeCacheKey(competitionId, filter);
		Cache cache = cacheManager != null ? cacheManager.getCache(COMPETITION_SUBTREE_PROBLEMS_CACHE) : null;
		if (cache != null) {
			List<Long> cached = cache.get(cacheKey, List.class);
			if (cached != null) {
				return cached;
			}
		}

		Competition competition = competitionRepository.getOne(competitionId);
		List<Long> problemIds = Collections.unmodifiableList(new ArrayList<>(
			findAllProblemsInSubTree(competition, filter).stream()
				.map(CompetitionProblem::getId)
				.filter(Objects::nonNull)
				.collect(Collectors.toCollection(LinkedHashSet::new))
		));

		if (cache != null) {
			cache.put(cacheKey, problemIds);
		}
		return problemIds;
	}

	static Object buildSubtreeCacheKey(Long competitionId, List<String> filter) {
		if (filter == null) {
			return Arrays.asList(competitionId, null);
		}
		List<String> normalizedFilter = Collections.unmodifiableList(
			filter.stream()
				.filter(Objects::nonNull)
				.distinct()
				.sorted()
				.collect(Collectors.toList())
		);
		return Arrays.asList(competitionId, normalizedFilter);
	}

	/**
	 * Clears a named cache after the current transaction commits (or immediately if no
	 * transaction is active). Null-safe for unit tests without a CacheManager.
	 */
	public static void evictCacheAfterCommit(CacheManager cacheManager, String cacheName) {
		if (cacheManager == null) {
			return;
		}
		runAfterCommit(() -> {
			Cache cache = cacheManager.getCache(cacheName);
			if (cache != null) {
				cache.clear();
			}
		});
	}

	private static void runAfterCommit(Runnable action) {
		if (TransactionSynchronizationManager.isSynchronizationActive()) {
			TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronizationAdapter() {
				@Override
				public void afterCommit() {
					action.run();
				}
			});
		} else {
			action.run();
		}
	}

	public static void evictCompetitionTreeCache(CacheManager cacheManager) {
		evictCacheAfterCommit(cacheManager, COMPETITION_SUBTREE_PROBLEMS_CACHE);
		evictCacheAfterCommit(cacheManager, COMPETITION_TREE_STRUCTURE_CACHE);
		evictCacheAfterCommit(cacheManager, STANDINGS_CACHE);
		evictCacheAfterCommit(cacheManager, USER_COMPETITION_POINTS_CACHE);
	}

	public static void evictStandingsCache(CacheManager cacheManager) {
		evictCacheAfterCommit(cacheManager, STANDINGS_CACHE);
	}

	public static void evictUserCompetitionPointsCache(CacheManager cacheManager, Long userId) {
		if (cacheManager == null) {
			return;
		}
		if (userId == null) {
			evictCacheAfterCommit(cacheManager, USER_COMPETITION_POINTS_CACHE);
			return;
		}
		runAfterCommit(() -> {
			Cache cache = cacheManager.getCache(USER_COMPETITION_POINTS_CACHE);
			if (cache != null) {
				cache.evict(userId);
			}
		});
	}

	/**
	 * Populates {@code points} and {@code maxPoints} on each competition DTO using the
	 * cached competition tree structure and a single covering-index query per user
	 * (cached per userId in {@link #USER_COMPETITION_POINTS_CACHE}).
	 */
	public void populateCompetitionPoints(List<CompetitionDTO> competitions, Long userId) {
		if (competitions == null || competitions.isEmpty() || userId == null) {
			return;
		}
		CompetitionTreeStructure tree = getCompetitionTreeStructure();
		Map<Long, Integer> userPointsByCompId = findUserPointsPerCompetition(userId, tree);
		for (CompetitionDTO dto : competitions) {
			if (dto.getId() == null) {
				continue;
			}
			int maxPoints = tree.maxPointsByCompId.getOrDefault(dto.getId(), 0);
			int userPoints = userPointsByCompId.getOrDefault(dto.getId(), 0);
			dto.setMaxPoints(maxPoints);
			dto.setPoints(userPoints);
		}
	}

	private CompetitionTreeStructure getCompetitionTreeStructure() {
		Cache cache = cacheManager != null ? cacheManager.getCache(COMPETITION_TREE_STRUCTURE_CACHE) : null;
		if (cache != null) {
			CompetitionTreeStructure cached = cache.get(TREE_STRUCTURE_CACHE_KEY, CompetitionTreeStructure.class);
			if (cached != null) {
				return cached;
			}
		}

		Map<Long, Long> parentByCompId = new HashMap<>();
		for (Object[] row : competitionRepository.findAllIdAndParentId()) {
			if (row[0] == null) {
				continue;
			}
			Long id = ((Number) row[0]).longValue();
			Long parentId = row[1] != null ? ((Number) row[1]).longValue() : null;
			parentByCompId.put(id, parentId);
		}

		Map<Long, Long> compByCpId = new HashMap<>();
		Map<Long, Integer> maxPointsByCompId = new HashMap<>();
		for (Object[] row : competitionProblemRepository.findAllIdAndCompetitionId()) {
			if (row[0] == null || row[1] == null) {
				continue;
			}
			Long cpId = ((Number) row[0]).longValue();
			Long compId = ((Number) row[1]).longValue();
			compByCpId.put(cpId, compId);
			addPointsToAncestors(compId, MAX_POINTS_PER_PROBLEM, parentByCompId, maxPointsByCompId);
		}

		CompetitionTreeStructure tree = new CompetitionTreeStructure(
				Collections.unmodifiableMap(parentByCompId),
				Collections.unmodifiableMap(compByCpId),
				Collections.unmodifiableMap(maxPointsByCompId));
		if (cache != null) {
			cache.put(TREE_STRUCTURE_CACHE_KEY, tree);
		}
		return tree;
	}

	@SuppressWarnings("unchecked")
	private Map<Long, Integer> findUserPointsPerCompetition(Long userId, CompetitionTreeStructure tree) {
		Cache cache = cacheManager != null ? cacheManager.getCache(USER_COMPETITION_POINTS_CACHE) : null;
		if (cache != null) {
			Map<Long, Integer> cached = cache.get(userId, Map.class);
			if (cached != null) {
				return cached;
			}
		}

		Map<Long, Integer> pointsByCompId = new HashMap<>();
		for (Object[] row : submissionRepository.findMaxPointsPerProblemForUser(userId)) {
			if (row[0] == null || row[1] == null) {
				continue;
			}
			int points = ((Number) row[1]).intValue();
			if (points <= 0) {
				continue;
			}
			Long cpId = ((Number) row[0]).longValue();
			Long compId = tree.compByCpId.get(cpId);
			if (compId != null) {
				addPointsToAncestors(compId, points, tree.parentByCompId, pointsByCompId);
			}
		}

		Map<Long, Integer> result = Collections.unmodifiableMap(pointsByCompId);
		if (cache != null) {
			cache.put(userId, result);
		}
		return result;
	}

	private static void addPointsToAncestors(Long startCompId, int points,
			Map<Long, Long> parentByCompId, Map<Long, Integer> accumulator) {
		Set<Long> visited = new HashSet<>();
		Long curr = startCompId;
		while (curr != null && visited.add(curr)) {
			accumulator.merge(curr, points, Integer::sum);
			curr = parentByCompId.get(curr);
		}
	}

	private static final class CompetitionTreeStructure {
		final Map<Long, Long> parentByCompId;
		final Map<Long, Long> compByCpId;
		final Map<Long, Integer> maxPointsByCompId;

		CompetitionTreeStructure(Map<Long, Long> parentByCompId,
				Map<Long, Long> compByCpId,
				Map<Long, Integer> maxPointsByCompId) {
			this.parentByCompId = parentByCompId;
			this.compByCpId = compByCpId;
			this.maxPointsByCompId = maxPointsByCompId;
		}
	}

	/**
	 * Retrieves submissions for all problems in a competition subtree.
	 */
	public Page<SubmissionDTO> findSubmissionsByCompetition(
			Long competitionId, Pageable pageable) {
		Competition competition = competitionRepository.getOne(competitionId);
		List<CompetitionProblem> problems =
				findAllProblemsInSubTree(competition);
		Page<SubmissionDTO> submissions = submissionRepository
			.findByCompetitionProblemIn(problems, pageable)
			.map(submissionMapper::toDto);
		return submissions;
	}

	/**
	 * Retrieves submissions for a user within a competition subtree.
	 */
	public Page<SubmissionDTO> findSubmissionsByCompetitionAndUser(Long userId, Long competitionId,
			Pageable pageable) {
		User user = userRepository.findById(userId).get();
		return findSubmissionsByCompetitionAndUser(user, competitionId, pageable);
	}

	/**
	 * Retrieves submissions for a user within a competition subtree.
	 */
	public Page<SubmissionDTO> findSubmissionsByCompetitionAndUser(User user, Long competitionId, Pageable pageable) {
		Competition competition = competitionRepository.getOne(competitionId);
		List<CompetitionProblem> problems =
				findAllProblemsInSubTree(competition);
		Page<SubmissionDTO> submissions = submissionRepository
			.findByUserAndCompetitionProblemIn(user, problems, pageable)
			.map(submissionMapper::toDto);
		return submissions;
	}

	/**
	 * Synchronizes sub-competitions for a parent competition.
	 * Updates order and parent references, and removes parent links from omitted children.
	 */
	public void updateSubCompetitions(Long parentId, List<CompetitionDTO> newSubCompetitions) {
		Competition parent = competitionRepository.getOne(parentId);
		for (int i = 0; i < newSubCompetitions.size(); i++) {
			newSubCompetitions.get(i).setOrder(i);
		}

		Set<Long> childrenIds = new HashSet<>();
		for (CompetitionDTO dto : newSubCompetitions) {
			childrenIds.add(dto.getId());
			Competition competition = competitionRepository.getOne(dto.getId());
			boolean change = false;


			if (competition.getParent() == null || competition.getParent().getId() != parent.getId()) {
				change = true;
				competition.setParent(parent);
			}

			if (competition.getOrder() != dto.getOrder()) {
				change = true;
				competition.setOrder(dto.getOrder());
			}

			if (change) {
				competitionRepository.save(competition);
			}
		}

		competitionRepository.findByParent(parent, Pageable.unpaged())
			.forEach(comp -> {
				if (!childrenIds.contains(comp.getId())) {
					comp.setParent(null);
					competitionRepository.save(comp);
				}
			});
		evictCompetitionTreeCache(cacheManager);
	}

	/**
	 * Synchronizes sub-problems for a competition.
	 * Handles creation of new CompetitionProblem entries and updates order.
	 */
	public void updateSubProblems(Long parentId, List<CompetitionProblemDTO> newSubProblems) {
		Competition parent = competitionRepository.getOne(parentId);
		for (int i = 0; i < newSubProblems.size(); i++) {
			newSubProblems.get(i).setOrder(i);
		}
		Set<Long> childrenIds = new HashSet<>();
		for (CompetitionProblemDTO dto : newSubProblems) {

			CompetitionProblem cp;
			boolean change = false;
			if (dto.getId() != null) {
				cp = competitionProblemRepository.getOne(dto.getId());
			} else {
				change = true;
				cp = new CompetitionProblem();
				cp.setCompetition(parent);
				Problem problem = problemRepository.getOne(dto.getProblemId());
				cp.setProblem(problem);
			}

			if (cp.getCompetition().getId() != parent.getId()) {
				change = true;
				cp.setCompetition(parent);
			}

			if (cp.getOrder() != dto.getOrder()) {
				change = true;
				cp.setOrder(dto.getOrder());
			}

			if (change) {
				cp = competitionProblemRepository.save(cp);
			}
			childrenIds.add(cp.getId());
		}

		competitionProblemRepository
			.findByCompetition(parent, Pageable.unpaged())
			.forEach(cp -> {
				if (!childrenIds.contains(cp.getId())) {
					cp.setCompetition(null);
					competitionProblemRepository.save(cp);
				}
			});
		evictCompetitionTreeCache(cacheManager);
	}
}
