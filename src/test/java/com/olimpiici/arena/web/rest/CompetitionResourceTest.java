package com.olimpiici.arena.web.rest;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verifyZeroInteractions;
import static org.mockito.Mockito.when;

import java.util.Arrays;
import java.util.List;
import java.util.Optional;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.AuthorityUtils;
import org.springframework.security.core.context.SecurityContextHolder;

import com.olimpiici.arena.domain.User;
import com.olimpiici.arena.domain.UserPoints;
import com.olimpiici.arena.repository.UserRepository;
import com.olimpiici.arena.security.AuthoritiesConstants;
import com.olimpiici.arena.service.CompetitionService;
import com.olimpiici.arena.service.ProblemService;
import com.olimpiici.arena.service.SubmissionService;

public class CompetitionResourceTest {

    @Mock
    private CompetitionService competitionService;

    @Mock
    private UserRepository userRepository;

    @Mock
    private SubmissionService submissionService;

    @Mock
    private ProblemService problemService;

    private CompetitionResource competitionResource;

    @Before
    public void setup() {
        MockitoAnnotations.initMocks(this);
        competitionResource = new CompetitionResource(
            competitionService, userRepository, submissionService, problemService);
        SecurityContextHolder.clearContext();
    }

    @After
    public void tearDown() {
        SecurityContextHolder.clearContext();
    }

    @Test
    public void testGetProblemStandings_ReturnsOrderedRowsWithPaginationHeaders() {
        Pageable pageable = PageRequest.of(0, 20);
        List<UserPoints> rows = Arrays.asList(
            new UserPoints(10L, "Alice", "Fast", 100, 15),
            new UserPoints(11L, "Bob", "Slow", 100, 90)
        );
        when(competitionService.findProblemStandings(eq(100016L), any(Pageable.class)))
            .thenReturn(new PageImpl<>(rows, pageable, 2));

        ResponseEntity<List<UserPoints>> response =
            competitionResource.getProblemStandings(17L, 100016L, pageable);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getHeaders().getFirst("X-Total-Count")).isEqualTo("2");
        assertThat(response.getBody()).hasSize(2);
        assertThat(response.getBody().get(0).userId).isEqualTo(10L);
        assertThat(response.getBody().get(0).timeInMillis).isEqualTo(15);
        assertThat(response.getBody().get(1).userId).isEqualTo(11L);
        assertThat(response.getBody().get(1).timeInMillis).isEqualTo(90);
    }

    @Test
    public void testGetProblemStandingsForCurrentUser_UnauthenticatedReturnsNoContent() {
        ResponseEntity<UserPoints> response =
            competitionResource.getProblemStandingsForCurrentUser(17L, 100016L);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.NO_CONTENT);
        assertThat(response.getBody()).isNull();
        verifyZeroInteractions(userRepository);
    }

    @Test
    public void testGetProblemStandingsForCurrentUser_AnonymousTokenReturnsNoContentWithoutDbLookup() {
        SecurityContextHolder.getContext().setAuthentication(
            new AnonymousAuthenticationToken(
                "key", "anonymousUser", AuthorityUtils.createAuthorityList(AuthoritiesConstants.ANONYMOUS)));

        ResponseEntity<UserPoints> response =
            competitionResource.getProblemStandingsForCurrentUser(17L, 100016L);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.NO_CONTENT);
        assertThat(response.getBody()).isNull();
        verifyZeroInteractions(userRepository);
    }

    @Test
    public void testGetProblemStandingsForCurrentUser_ReturnsUserPointsOrNoContent() {
        SecurityContextHolder.getContext().setAuthentication(
            new UsernamePasswordAuthenticationToken(
                "alice", "pass", AuthorityUtils.createAuthorityList(AuthoritiesConstants.USER)));
        User alice = new User();
        alice.setId(10L);
        alice.setLogin("alice");
        when(userRepository.findOneByLogin("alice")).thenReturn(Optional.of(alice));

        UserPoints up = new UserPoints(10L, "Alice", "Fast", 100, 15);
        when(competitionService.findProblemPointsForUser(100016L, 10L)).thenReturn(up);

        ResponseEntity<UserPoints> found =
            competitionResource.getProblemStandingsForCurrentUser(17L, 100016L);
        assertThat(found.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(found.getBody().points).isEqualTo(100);
        assertThat(found.getBody().timeInMillis).isEqualTo(15);

        when(competitionService.findProblemPointsForUser(999L, 10L)).thenReturn(null);
        ResponseEntity<UserPoints> missing =
            competitionResource.getProblemStandingsForCurrentUser(17L, 999L);
        assertThat(missing.getStatusCode()).isEqualTo(HttpStatus.NO_CONTENT);
    }
}
