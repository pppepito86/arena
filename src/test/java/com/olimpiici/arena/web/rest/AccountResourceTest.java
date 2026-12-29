package com.olimpiici.arena.web.rest;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;

import org.junit.Before;
import org.junit.Test;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.zalando.problem.Status;

import com.olimpiici.arena.domain.User;
import com.olimpiici.arena.repository.UserRepository;
import com.olimpiici.arena.service.MailService;
import com.olimpiici.arena.service.UserService;
import com.olimpiici.arena.web.rest.errors.ExceptionTranslator;
import com.olimpiici.arena.web.rest.errors.InvalidActivationKeyException;
import com.olimpiici.arena.web.rest.errors.TooManyRequestsException;
import com.olimpiici.arena.web.rest.vm.ActivationKeyVM;
import com.olimpiici.arena.web.rest.vm.ResendActivationVM;

public class AccountResourceTest {

    @Mock
    private UserRepository userRepository;

    @Mock
    private UserService userService;

    @Mock
    private MailService mailService;

    private AtomicReference<Instant> currentInstant;
    private AccountResource accountResource;
    private MockMvc mockMvc;

    @Before
    public void setup() {
        MockitoAnnotations.initMocks(this);
        currentInstant = new AtomicReference<>(Instant.parse("2026-12-29T18:00:00Z"));
        Clock mutableClock = new Clock() {
            @Override
            public ZoneOffset getZone() {
                return ZoneOffset.UTC;
            }

            @Override
            public Clock withZone(java.time.ZoneId zone) {
                return this;
            }

            @Override
            public Instant instant() {
                return currentInstant.get();
            }
        };
        accountResource = new AccountResource(userRepository, userService, mailService, mutableClock);
        mockMvc = MockMvcBuilders.standaloneSetup(accountResource)
            .setControllerAdvice(new ExceptionTranslator())
            .build();
    }

    @Test
    public void testActivateAccount_UnknownKeyThrowsBadRequest() {
        when(userService.activateRegistration("unknown-key")).thenReturn(Optional.empty());

        assertThatThrownBy(() -> accountResource.activateAccount(new ActivationKeyVM("unknown-key")))
            .isInstanceOf(InvalidActivationKeyException.class)
            .hasFieldOrPropertyWithValue("status", Status.BAD_REQUEST);
    }

    @Test
    public void testActivateAccount_RejectsGetAndAcceptsPost() throws Exception {
        User activated = new User();
        activated.setLogin("student1");
        activated.setActivated(true);
        when(userService.activateRegistration("valid-key-1234567890")).thenReturn(Optional.of(activated));

        // Link prefetchers issuing GET must not activate the account.
        mockMvc.perform(get("/api/activate").param("key", "valid-key-1234567890"))
            .andExpect(status().isMethodNotAllowed());
        verify(userService, never()).activateRegistration(any());

        // Blank, whitespace-only, or oversized keys are rejected with 400 Bad Request.
        mockMvc.perform(post("/api/activate")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"key\":\"\"}"))
            .andExpect(status().isBadRequest());
        mockMvc.perform(post("/api/activate")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"key\":\"   \"}"))
            .andExpect(status().isBadRequest());
        mockMvc.perform(post("/api/activate")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"key\":\"123456789012345678901\"}"))
            .andExpect(status().isBadRequest());

        // Unknown key returns 400 Bad Request via ExceptionTranslator.
        when(userService.activateRegistration("unknown-key")).thenReturn(Optional.empty());
        mockMvc.perform(post("/api/activate")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"key\":\"unknown-key\"}"))
            .andExpect(status().isBadRequest());

        // Explicit POST with valid key activates the account.
        mockMvc.perform(post("/api/activate")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"key\":\"valid-key-1234567890\"}"))
            .andExpect(status().isOk());
        verify(userService, times(1)).activateRegistration("valid-key-1234567890");
    }

    @Test
    public void testResendActivationEmail_SendsUsingExistingActivationKey() throws Exception {
        User pending = new User();
        pending.setLogin("student1");
        pending.setEmail("student1@example.com");
        pending.setActivated(false);
        pending.setActivationKey("keep-same-key-123456");

        when(userService.findUnactivatedUserByEmailForActivationResend("student1@example.com"))
            .thenReturn(Optional.of(pending));

        mockMvc.perform(post("/api/register/resend-activation")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"email\":\"Student1@Example.com\"}"))
            .andExpect(status().isOk());

        verify(mailService, times(1)).sendActivationEmail(pending);
        assertThat(pending.getActivationKey()).isEqualTo("keep-same-key-123456");
    }

    @Test
    public void testResendActivationEmail_RejectsInvalidEmailFormat() throws Exception {
        mockMvc.perform(post("/api/register/resend-activation")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"email\":\"not-an-email\"}"))
            .andExpect(status().isBadRequest());

        mockMvc.perform(post("/api/register/resend-activation")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"email\":\"student1@example.com \"}"))
            .andExpect(status().isBadRequest());

        verify(mailService, never()).sendActivationEmail(any());
    }

    @Test
    public void testResendActivationEmail_SilentNoOpAndCooldownOnNonExistentEmail() throws Exception {
        when(userService.findUnactivatedUserByEmailForActivationResend("unknown@example.com"))
            .thenReturn(Optional.empty());

        mockMvc.perform(post("/api/register/resend-activation")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"email\":\"unknown@example.com\"}"))
            .andExpect(status().isOk());

        // Same non-existent email is still rate-limited to prevent email enumeration.
        mockMvc.perform(post("/api/register/resend-activation")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"email\":\"unknown@example.com\"}"))
            .andExpect(status().isTooManyRequests());

        verify(mailService, never()).sendActivationEmail(any());
    }

    @Test
    public void testResendActivationEmail_EnforcesPerEmailCooldown() throws Exception {
        User pending = new User();
        pending.setLogin("student2");
        pending.setEmail("student2@example.com");
        pending.setActivated(false);
        pending.setActivationKey("key-2");

        when(userService.findUnactivatedUserByEmailForActivationResend("student2@example.com"))
            .thenReturn(Optional.of(pending));

        mockMvc.perform(post("/api/register/resend-activation")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"email\":\"student2@example.com\"}"))
            .andExpect(status().isOk());

        // Immediate retry (even with different casing) is throttled with HTTP 429.
        currentInstant.set(currentInstant.get().plusSeconds(30));
        mockMvc.perform(post("/api/register/resend-activation")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"email\":\"STUDENT2@example.com\"}"))
            .andExpect(status().isTooManyRequests());

        // After cooldown elapses, resend succeeds again.
        currentInstant.set(currentInstant.get().plusSeconds(30));
        mockMvc.perform(post("/api/register/resend-activation")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"email\":\"student2@example.com\"}"))
            .andExpect(status().isOk());

        verify(mailService, times(2)).sendActivationEmail(pending);
    }

    @Test
    public void testResendActivationEmail_EnforcesPerIpRateLimit() {
        when(userService.findUnactivatedUserByEmailForActivationResend(any())).thenReturn(Optional.empty());
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setRemoteAddr("127.0.0.1");
        // Client spoofed leftmost IP + X-Real-IP, while reverse proxy appended rightmost real IP.
        request.addHeader("X-Real-IP", "198.51.100.99");
        request.addHeader("X-Forwarded-For", "198.51.100.1, 203.0.113.10");

        for (int i = 0; i < AccountResource.MAX_RESENDS_PER_IP_PER_WINDOW; i++) {
            accountResource.resendActivationEmail(new ResendActivationVM("u" + i + "@example.com"), request);
        }

        // Changing forged X-Real-IP or leftmost X-Forwarded-For must not bypass per-IP rate limit.
        MockHttpServletRequest spoofedRequest = new MockHttpServletRequest();
        spoofedRequest.setRemoteAddr("127.0.0.1");
        spoofedRequest.addHeader("X-Real-IP", "198.51.100.100");
        spoofedRequest.addHeader("X-Forwarded-For", "198.51.100.2, 203.0.113.10");
        assertThatThrownBy(() -> accountResource.resendActivationEmail(new ResendActivationVM("extra@example.com"), spoofedRequest))
            .isInstanceOf(TooManyRequestsException.class)
            .hasFieldOrPropertyWithValue("status", Status.TOO_MANY_REQUESTS);

        // A different client IP is unaffected.
        MockHttpServletRequest otherIpRequest = new MockHttpServletRequest();
        otherIpRequest.setRemoteAddr("127.0.0.1");
        otherIpRequest.addHeader("X-Forwarded-For", "203.0.113.11");
        accountResource.resendActivationEmail(new ResendActivationVM("extra@example.com"), otherIpRequest);
    }
}
