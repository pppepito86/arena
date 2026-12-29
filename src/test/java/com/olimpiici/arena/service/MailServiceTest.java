package com.olimpiici.arena.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Properties;

import javax.mail.Session;
import javax.mail.internet.InternetAddress;
import javax.mail.internet.MimeMessage;

import org.junit.Before;
import org.junit.Test;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;
import org.springframework.context.MessageSource;
import org.springframework.mail.MailAuthenticationException;
import org.springframework.mail.MailSendException;
import org.springframework.mail.javamail.JavaMailSender;
import org.thymeleaf.spring5.SpringTemplateEngine;
import org.thymeleaf.templateresolver.StringTemplateResolver;

import com.olimpiici.arena.config.Constants;
import com.olimpiici.arena.domain.User;
import com.sun.mail.smtp.SMTPAddressFailedException;
import com.sun.mail.smtp.SMTPSendFailedException;

import io.github.jhipster.config.JHipsterProperties;

public class MailServiceTest {

    @Mock
    private JavaMailSender javaMailSender;

    @Mock
    private MessageSource messageSource;

    private SpringTemplateEngine templateEngine;
    private JHipsterProperties jHipsterProperties;
    private List<Long> scheduledDelays;
    private MailService mailService;

    @Before
    public void setup() {
        MockitoAnnotations.initMocks(this);
        jHipsterProperties = new JHipsterProperties();
        jHipsterProperties.getMail().setFrom("arena@example.com");
        jHipsterProperties.getMail().setBaseUrl("https://arena.olimpiici.com");

        templateEngine = new SpringTemplateEngine();
        templateEngine.setTemplateResolver(new StringTemplateResolver());

        scheduledDelays = new ArrayList<>();
        when(javaMailSender.createMimeMessage())
            .thenAnswer(invocation -> new MimeMessage(Session.getInstance(new Properties())));

        mailService = new MailService(
            jHipsterProperties,
            javaMailSender,
            messageSource,
            templateEngine,
            3,
            1000L,
            (task, delayMs) -> {
                scheduledDelays.add(delayMs);
                task.run();
            }
        );
    }

    @Test
    public void testSendEmail_SucceedsOnFirstAttempt() {
        mailService.sendEmail("user@example.com", "Test Subject", "Hello", false, false);

        verify(javaMailSender, times(1)).send(any(MimeMessage.class));
        assertThat(scheduledDelays).isEmpty();
    }

    @Test
    public void testSendEmail_RetriesTransientFailuresWithExponentialBackoffAndSucceeds() {
        SMTPSendFailedException transient421 = new SMTPSendFailedException("DATA", 421, "421 Temporary System Problem", null, null, null, null);
        doThrow(new MailSendException(Collections.singletonMap("msg1", transient421)))
            .doThrow(new MailSendException("454 Too many login attempts"))
            .doNothing()
            .when(javaMailSender).send(any(MimeMessage.class));

        mailService.sendEmail("user@example.com", "Test Subject", "Hello", false, false);

        verify(javaMailSender, times(3)).send(any(MimeMessage.class));
        assertThat(scheduledDelays).containsExactly(1000L, 2000L);
    }

    @Test
    public void testSendEmail_StopsAfterMaxAttemptsOnPersistentTransientFailure() {
        doThrow(new MailSendException("Connection timed out"))
            .when(javaMailSender).send(any(MimeMessage.class));

        mailService.sendEmail("user@example.com", "Test Subject", "Hello", false, false);

        verify(javaMailSender, times(3)).send(any(MimeMessage.class));
        assertThat(scheduledDelays).containsExactly(1000L, 2000L);
    }

    @Test
    public void testSendEmail_DoesNotRetryAuthenticationFailure() {
        doThrow(new MailAuthenticationException("535 Authentication failed"))
            .when(javaMailSender).send(any(MimeMessage.class));

        mailService.sendEmail("user@example.com", "Test Subject", "Hello", false, false);

        verify(javaMailSender, times(1)).send(any(MimeMessage.class));
        assertThat(scheduledDelays).isEmpty();
    }

    @Test
    public void testSendEmail_DoesNotRetryPermanent5xxSmtpFailure() throws Exception {
        SMTPSendFailedException permanent550 = new SMTPSendFailedException("RCPT", 550, "550 5.1.1 User unknown", null, null, null, null);
        doThrow(new MailSendException(Collections.singletonMap("msg1", permanent550)))
            .when(javaMailSender).send(any(MimeMessage.class));

        mailService.sendEmail("user@example.com", "Test Subject", "Hello", false, false);

        verify(javaMailSender, times(1)).send(any(MimeMessage.class));
        assertThat(scheduledDelays).isEmpty();
    }

    @Test
    public void testSendEmail_RetriesTransient4xxAddressFailureAndSkips5xxAddressFailure() throws Exception {
        InternetAddress addr = new InternetAddress("user@example.com");
        SMTPAddressFailedException transient450 = new SMTPAddressFailedException(addr, "RCPT TO", 450, "450 4.2.1 Try again later");
        doThrow(new MailSendException(Collections.singletonMap("msg1", transient450)))
            .doNothing()
            .when(javaMailSender).send(any(MimeMessage.class));

        mailService.sendEmail("user@example.com", "Test Subject", "Hello", false, false);

        verify(javaMailSender, times(2)).send(any(MimeMessage.class));
        assertThat(scheduledDelays).containsExactly(1000L);

        scheduledDelays.clear();
        SMTPAddressFailedException permanent550 = new SMTPAddressFailedException(addr, "RCPT TO", 550, "550 5.1.1 User unknown");
        doThrow(new MailSendException(Collections.singletonMap("msg2", permanent550)))
            .when(javaMailSender).send(any(MimeMessage.class));

        mailService.sendEmail("user@example.com", "Test Subject", "Hello", false, false);

        verify(javaMailSender, times(3)).send(any(MimeMessage.class));
        assertThat(scheduledDelays).isEmpty();
    }

    @Test
    public void testSendEmail_DoesNotRetryPreparationOrUnexpectedError() {
        mailService.sendEmail(null, "Test Subject", "Hello", false, false);
        verify(javaMailSender, never()).send(any(MimeMessage.class));

        doThrow(new IllegalStateException("Unexpected transport bug"))
            .when(javaMailSender).send(any(MimeMessage.class));
        mailService.sendEmail("user@example.com", "Test Subject", "Hello", false, false);

        verify(javaMailSender, times(1)).send(any(MimeMessage.class));
        assertThat(scheduledDelays).isEmpty();
    }

    @Test
    public void testSendActivationEmail_NullOrBlankLangKeyFallsBackToDefaultLanguage() {
        User nullLangUser = new User();
        nullLangUser.setLogin("student1");
        nullLangUser.setEmail("student1@example.com");
        nullLangUser.setLangKey(null);
        nullLangUser.setActivationKey("12345678901234567890");

        User blankLangUser = new User();
        blankLangUser.setLogin("student2");
        blankLangUser.setEmail("student2@example.com");
        blankLangUser.setLangKey("   ");
        blankLangUser.setActivationKey("09876543210987654321");

        Locale expectedLocale = Locale.forLanguageTag(Constants.DEFAULT_LANGUAGE);
        when(messageSource.getMessage(eq("email.activation.title"), eq(null), eq(expectedLocale)))
            .thenReturn("arena account activation");
        doNothing().when(javaMailSender).send(any(MimeMessage.class));

        mailService.sendActivationEmail(nullLangUser);
        mailService.sendActivationEmail(blankLangUser);

        verify(messageSource, times(2)).getMessage("email.activation.title", null, expectedLocale);
        verify(javaMailSender, times(2)).send(any(MimeMessage.class));
    }
}
