package com.olimpiici.arena.web.rest;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.lang.reflect.Method;
import java.util.Collections;
import java.util.List;
import java.util.Optional;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;

import com.olimpiici.arena.domain.User;
import com.olimpiici.arena.repository.UserRepository;
import com.olimpiici.arena.security.AuthoritiesConstants;
import com.olimpiici.arena.service.ProblemService;
import com.olimpiici.arena.service.SubmissionService;
import com.olimpiici.arena.service.dto.SubmissionDTO;
import com.olimpiici.arena.service.dto.TagDTO;

public class SubmissionResourceTest {

    @Mock
    private SubmissionService submissionService;

    @Mock
    private ProblemService problemService;

    @Mock
    private UserRepository userRepository;

    private SubmissionResource resource;

    @Before
    public void setUp() {
        MockitoAnnotations.initMocks(this);
        resource = new SubmissionResource(submissionService, problemService, userRepository);
    }

    @After
    public void tearDown() {
        SecurityContextHolder.clearContext();
    }

    private void authenticateAs(String login, Long userId, String role) {
        SecurityContextHolder.getContext().setAuthentication(
            new UsernamePasswordAuthenticationToken(
                login,
                "token",
                Collections.singletonList(new SimpleGrantedAuthority(role))
            )
        );
        User user = new User();
        user.setId(userId);
        user.setLogin(login);
        when(userRepository.findOneByLogin(login)).thenReturn(Optional.of(user));
    }

    private SubmissionDTO submission(Long id, Long userId, Integer points, String securityKey) {
        SubmissionDTO dto = new SubmissionDTO();
        dto.setId(id);
        dto.setUserId(userId);
        dto.setPoints(points);
        dto.setSecurityKey(securityKey);
        return dto;
    }

    @Test
    public void testCreateSubmissionRequiresAdminRole() throws Exception {
        Method method = SubmissionResource.class.getMethod("createSubmission", SubmissionDTO.class);
        PreAuthorize preAuthorize = method.getAnnotation(PreAuthorize.class);
        assertThat(preAuthorize).isNotNull();
        assertThat(preAuthorize.value()).contains(AuthoritiesConstants.ADMIN);
    }

    @Test
    public void testRejudgeRequiresAdminRole() throws Exception {
        Method method = SubmissionResource.class.getMethod("rejudge", Long.class);
        PreAuthorize preAuthorize = method.getAnnotation(PreAuthorize.class);
        assertThat(preAuthorize).isNotNull();
        assertThat(preAuthorize.value()).contains(AuthoritiesConstants.ADMIN);
    }

    @Test
    public void testUpdateTagsAllowedForOwnerWith100Points() throws Exception {
        authenticateAs("alice", 10L, AuthoritiesConstants.USER);
        when(submissionService.findOneMetadata(1L)).thenReturn(Optional.of(submission(1L, 10L, 100, "secret")));
        List<TagDTO> tags = Collections.singletonList(new TagDTO());

        ResponseEntity<Void> response = resource.updateTags(1L, tags);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        verify(submissionService).updateTags(1L, tags);
    }

    @Test
    public void testUpdateTagsForbiddenForOwnerBelow100Points() throws Exception {
        authenticateAs("alice", 10L, AuthoritiesConstants.USER);
        when(submissionService.findOneMetadata(1L)).thenReturn(Optional.of(submission(1L, 10L, 80, "secret")));

        ResponseEntity<Void> response = resource.updateTags(1L, Collections.emptyList());

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
        verify(submissionService, never()).updateTags(anyLong(), any());
    }

    @Test
    public void testUpdateTagsForbiddenForUnjudgedSubmission() throws Exception {
        authenticateAs("alice", 10L, AuthoritiesConstants.USER);
        when(submissionService.findOneMetadata(1L)).thenReturn(Optional.of(submission(1L, 10L, null, "secret")));

        ResponseEntity<Void> response = resource.updateTags(1L, Collections.emptyList());

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
        verify(submissionService, never()).updateTags(anyLong(), any());
    }

    @Test
    public void testUpdateTagsForbiddenForOtherUser() throws Exception {
        authenticateAs("bob", 20L, AuthoritiesConstants.USER);
        when(submissionService.findOneMetadata(1L)).thenReturn(Optional.of(submission(1L, 10L, 100, "secret")));

        ResponseEntity<Void> response = resource.updateTags(1L, Collections.emptyList());

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
        verify(submissionService, never()).updateTags(anyLong(), any());
    }

    @Test
    public void testUpdateTagsAllowedForAdminRegardlessOfOwnerOrPoints() throws Exception {
        authenticateAs("admin", 1L, AuthoritiesConstants.ADMIN);
        when(submissionService.findOneMetadata(1L)).thenReturn(Optional.of(submission(1L, 10L, 0, "secret")));
        List<TagDTO> tags = Collections.singletonList(new TagDTO());

        ResponseEntity<Void> response = resource.updateTags(1L, tags);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        verify(submissionService).updateTags(1L, tags);
    }

    @Test
    public void testUpdateTagsNotFoundForUnknownSubmission() throws Exception {
        authenticateAs("alice", 10L, AuthoritiesConstants.USER);
        when(submissionService.findOneMetadata(999L)).thenReturn(Optional.empty());

        ResponseEntity<Void> response = resource.updateTags(999L, Collections.emptyList());

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
        verify(submissionService, never()).updateTags(anyLong(), any());
    }

    @Test
    public void testGetTagsAllowedForOwner() throws Exception {
        authenticateAs("alice", 10L, AuthoritiesConstants.USER);
        when(submissionService.findOneMetadata(1L)).thenReturn(Optional.of(submission(1L, 10L, 100, "secret")));
        List<TagDTO> expected = Collections.singletonList(new TagDTO());
        when(submissionService.findTags(1L)).thenReturn(expected);

        ResponseEntity<List<TagDTO>> response = resource.getTags(1L, "");

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getBody()).isSameAs(expected);
    }

    @Test
    public void testGetTagsAllowedWithValidSecurityKey() throws Exception {
        authenticateAs("bob", 20L, AuthoritiesConstants.USER);
        when(submissionService.findOneMetadata(1L)).thenReturn(Optional.of(submission(1L, 10L, 100, "secret")));
        List<TagDTO> expected = Collections.singletonList(new TagDTO());
        when(submissionService.findTags(1L)).thenReturn(expected);

        ResponseEntity<List<TagDTO>> response = resource.getTags(1L, "secret");

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getBody()).isSameAs(expected);
    }

    @Test
    public void testGetTagsForbiddenForOtherUserWithoutSecurityKey() throws Exception {
        authenticateAs("bob", 20L, AuthoritiesConstants.USER);
        when(submissionService.findOneMetadata(1L)).thenReturn(Optional.of(submission(1L, 10L, 100, "secret")));

        ResponseEntity<List<TagDTO>> response = resource.getTags(1L, "wrong");

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
        verify(submissionService, never()).findTags(anyLong());
    }

    @Test
    public void testGetTagsForbiddenWhenStoredSecurityKeyIsEmpty() throws Exception {
        authenticateAs("bob", 20L, AuthoritiesConstants.USER);
        when(submissionService.findOneMetadata(1L)).thenReturn(Optional.of(submission(1L, 10L, 100, "")));

        ResponseEntity<List<TagDTO>> response = resource.getTags(1L, "");

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
        verify(submissionService, never()).findTags(anyLong());
    }

    @Test
    public void testGetTagsAllowedForAdmin() throws Exception {
        authenticateAs("admin", 1L, AuthoritiesConstants.ADMIN);
        when(submissionService.findOneMetadata(1L)).thenReturn(Optional.of(submission(1L, 10L, 100, "secret")));
        List<TagDTO> expected = Collections.singletonList(new TagDTO());
        when(submissionService.findTags(1L)).thenReturn(expected);

        ResponseEntity<List<TagDTO>> response = resource.getTags(1L, "");

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getBody()).isSameAs(expected);
    }

    @Test
    public void testGetTagsNotFoundForUnknownSubmission() throws Exception {
        authenticateAs("alice", 10L, AuthoritiesConstants.USER);
        when(submissionService.findOneMetadata(999L)).thenReturn(Optional.empty());

        ResponseEntity<List<TagDTO>> response = resource.getTags(999L, "");

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
    }

    @Test
    public void testGetSubmissionReturnsNotFoundForUnknownId() {
        authenticateAs("alice", 10L, AuthoritiesConstants.USER);
        when(submissionService.findOne(999L)).thenReturn(Optional.empty());

        ResponseEntity<SubmissionDTO> response = resource.getSubmission(999L, "");

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
    }

    @Test
    public void testGetSubmissionsByUserRequiresAdminRoleAndReturnsPagedResults() throws Exception {
        Method method = SubmissionResource.class.getMethod("getSubmissionsByUser", Long.class, Pageable.class);
        PreAuthorize preAuthorize = method.getAnnotation(PreAuthorize.class);
        assertThat(preAuthorize).isNotNull();
        assertThat(preAuthorize.value()).contains(AuthoritiesConstants.ADMIN);

        Pageable pageable = PageRequest.of(0, 20);
        when(userRepository.findById(999L)).thenReturn(Optional.empty());
        assertThat(resource.getSubmissionsByUser(999L, pageable).getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);

        User target = new User();
        target.setId(42L);
        target.setLogin("student");
        when(userRepository.findById(42L)).thenReturn(Optional.of(target));
        SubmissionDTO dto = submission(101L, 42L, 100, "k");
        Page<SubmissionDTO> page = new PageImpl<>(Collections.singletonList(dto), pageable, 25);
        when(submissionService.findByUser(target, pageable)).thenReturn(page);

        ResponseEntity<List<SubmissionDTO>> response = resource.getSubmissionsByUser(42L, pageable);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getHeaders().getFirst("X-Total-Count")).isEqualTo("25");
        assertThat(response.getBody()).containsExactly(dto);
    }

    @Test
    public void testGetSubmissionClearsUserLoginForNonAdminOnly() {
        authenticateAs("bob", 20L, AuthoritiesConstants.USER);
        SubmissionDTO shared = submission(1L, 10L, 100, "secret");
        shared.setUserLogin("alice@example.com");
        when(submissionService.findOne(1L)).thenReturn(Optional.of(shared));

        ResponseEntity<SubmissionDTO> nonAdminRes = resource.getSubmission(1L, "secret");
        assertThat(nonAdminRes.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(nonAdminRes.getBody().getUserLogin()).isNull();

        authenticateAs("admin", 1L, AuthoritiesConstants.ADMIN);
        SubmissionDTO forAdmin = submission(2L, 10L, 100, "secret");
        forAdmin.setUserLogin("alice@example.com");
        when(submissionService.findOne(2L)).thenReturn(Optional.of(forAdmin));

        ResponseEntity<SubmissionDTO> adminRes = resource.getSubmission(2L, "");
        assertThat(adminRes.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(adminRes.getBody().getUserLogin()).isEqualTo("alice@example.com");
    }
}
