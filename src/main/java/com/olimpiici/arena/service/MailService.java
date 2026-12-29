package com.olimpiici.arena.service;

import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

import javax.annotation.PreDestroy;
import javax.mail.MessagingException;
import javax.mail.internet.MimeMessage;

import org.apache.commons.lang3.StringUtils;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.context.MessageSource;
import org.springframework.mail.MailAuthenticationException;
import org.springframework.mail.MailException;
import org.springframework.mail.MailParseException;
import org.springframework.mail.MailPreparationException;
import org.springframework.mail.MailSendException;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.MimeMessageHelper;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;
import org.thymeleaf.context.Context;
import org.thymeleaf.spring5.SpringTemplateEngine;

import com.olimpiici.arena.config.Constants;
import com.olimpiici.arena.domain.User;
import com.sun.mail.smtp.SMTPAddressFailedException;
import com.sun.mail.smtp.SMTPSendFailedException;
import com.sun.mail.smtp.SMTPSenderFailedException;

import io.github.jhipster.config.JHipsterProperties;

/**
 * Service for sending emails.
 * <p>
 * We use the @Async annotation to send emails asynchronously.
 */
@Service
public class MailService {

    static final int DEFAULT_MAX_ATTEMPTS = 3;
    static final long DEFAULT_INITIAL_RETRY_DELAY_MS = 2000L;

    private final Logger log = LoggerFactory.getLogger(MailService.class);

    private static final String USER = "user";

    private static final String BASE_URL = "baseUrl";

    private final JHipsterProperties jHipsterProperties;

    private final JavaMailSender javaMailSender;

    private final MessageSource messageSource;

    private final SpringTemplateEngine templateEngine;

    private final int maxAttempts;

    private final long initialRetryDelayMs;

    private final RetryScheduler retryScheduler;

    private final ScheduledExecutorService ownedRetryExecutor;

    @FunctionalInterface
    interface RetryScheduler {
        void schedule(Runnable task, long delayMs);
    }

    @Autowired
    public MailService(JHipsterProperties jHipsterProperties, JavaMailSender javaMailSender,
            MessageSource messageSource, SpringTemplateEngine templateEngine,
            @Qualifier("taskExecutor") Executor taskExecutor) {
        this.jHipsterProperties = jHipsterProperties;
        this.javaMailSender = javaMailSender;
        this.messageSource = messageSource;
        this.templateEngine = templateEngine;
        this.maxAttempts = DEFAULT_MAX_ATTEMPTS;
        this.initialRetryDelayMs = DEFAULT_INITIAL_RETRY_DELAY_MS;
        this.ownedRetryExecutor = Executors.newSingleThreadScheduledExecutor(runnable -> {
            Thread thread = new Thread(runnable, "arena-MailRetry-1");
            thread.setDaemon(true);
            return thread;
        });
        this.retryScheduler = (task, delayMs) -> ownedRetryExecutor.schedule(() -> {
            try {
                taskExecutor.execute(task);
            } catch (RejectedExecutionException e) {
                log.error("Failed to dispatch scheduled mail retry to taskExecutor", e);
            }
        }, delayMs, TimeUnit.MILLISECONDS);
    }

    MailService(JHipsterProperties jHipsterProperties, JavaMailSender javaMailSender,
            MessageSource messageSource, SpringTemplateEngine templateEngine,
            int maxAttempts, long initialRetryDelayMs, RetryScheduler retryScheduler) {
        this.jHipsterProperties = jHipsterProperties;
        this.javaMailSender = javaMailSender;
        this.messageSource = messageSource;
        this.templateEngine = templateEngine;
        this.maxAttempts = Math.max(1, maxAttempts);
        this.initialRetryDelayMs = Math.max(0L, initialRetryDelayMs);
        this.retryScheduler = retryScheduler;
        this.ownedRetryExecutor = null;
    }

    @PreDestroy
    public void shutdownRetryExecutor() {
        if (ownedRetryExecutor != null) {
            ownedRetryExecutor.shutdownNow();
        }
    }

    @Async
    public void sendEmail(String to, String subject, String content, boolean isMultipart, boolean isHtml) {
        log.debug("Send email[multipart '{}' and html '{}'] to '{}' with subject '{}' and content={}",
            isMultipart, isHtml, to, subject, content);
        sendEmailAttempt(to, subject, content, isMultipart, isHtml, 1, initialRetryDelayMs);
    }

    private void sendEmailAttempt(String to, String subject, String content, boolean isMultipart, boolean isHtml,
            int attempt, long retryDelayMs) {
        log.info("Sending email to '{}' with subject '{}' (attempt {}/{})", to, subject, attempt, maxAttempts);
        MimeMessage mimeMessage;
        try {
            mimeMessage = javaMailSender.createMimeMessage();
            MimeMessageHelper message = new MimeMessageHelper(mimeMessage, isMultipart, StandardCharsets.UTF_8.name());
            message.setTo(to);
            message.setFrom(jHipsterProperties.getMail().getFrom());
            message.setSubject(subject);
            message.setText(content, isHtml);
        } catch (MessagingException | RuntimeException e) {
            log.error("Failed to prepare email to '{}' with subject '{}'", to, subject, e);
            return;
        }

        try {
            javaMailSender.send(mimeMessage);
            log.info("Sent email to '{}' with subject '{}'", to, subject);
        } catch (MailException e) {
            if (attempt < maxAttempts && isRetryable(e)) {
                log.warn("Email to '{}' with subject '{}' failed on attempt {}/{}; retrying in {} ms",
                    to, subject, attempt, maxAttempts, retryDelayMs, e);
                try {
                    long nextDelayMs = retryDelayMs * 2;
                    retryScheduler.schedule(
                        () -> sendEmailAttempt(to, subject, content, isMultipart, isHtml, attempt + 1, nextDelayMs),
                        retryDelayMs);
                } catch (RejectedExecutionException re) {
                    log.error("Could not schedule retry for email to '{}' with subject '{}' after attempt {}/{}",
                        to, subject, attempt, maxAttempts, re);
                }
            } else {
                log.error("Email could not be sent to '{}' with subject '{}' after {} attempt(s)",
                    to, subject, attempt, e);
            }
        } catch (Exception e) {
            log.error("Unexpected error while sending email to '{}' with subject '{}' on attempt {}/{}",
                to, subject, attempt, maxAttempts, e);
        }
    }

    static boolean isRetryable(MailException e) {
        if (e instanceof MailAuthenticationException
            || e instanceof MailParseException
            || e instanceof MailPreparationException) {
            return false;
        }
        if (e instanceof MailSendException) {
            MailSendException sendException = (MailSendException) e;
            for (Exception failed : sendException.getFailedMessages().values()) {
                if (isPermanentSmtpError(failed)) {
                    return false;
                }
            }
        }
        return !isPermanentSmtpError(e);
    }

    private static boolean isPermanentSmtpError(Throwable throwable) {
        Throwable current = throwable;
        for (int depth = 0; current != null && depth < 10; depth++) {
            int returnCode = extractSmtpReturnCode(current);
            if (returnCode >= 500 && returnCode < 600) {
                return true;
            }
            current = current.getCause();
        }
        return false;
    }

    private static int extractSmtpReturnCode(Throwable throwable) {
        if (throwable instanceof SMTPSendFailedException) {
            return ((SMTPSendFailedException) throwable).getReturnCode();
        }
        if (throwable instanceof SMTPAddressFailedException) {
            return ((SMTPAddressFailedException) throwable).getReturnCode();
        }
        if (throwable instanceof SMTPSenderFailedException) {
            return ((SMTPSenderFailedException) throwable).getReturnCode();
        }
        return -1;
    }

    @Async
    public void sendEmailFromTemplate(User user, String templateName, String titleKey) {
        String langKey = StringUtils.isNotBlank(user.getLangKey()) ? user.getLangKey() : Constants.DEFAULT_LANGUAGE;
        Locale locale = Locale.forLanguageTag(langKey);
        Context context = new Context(locale);
        context.setVariable(USER, user);
        context.setVariable(BASE_URL, jHipsterProperties.getMail().getBaseUrl());
        String content = templateEngine.process(templateName, context);
        String subject = messageSource.getMessage(titleKey, null, locale);
        sendEmail(user.getEmail(), subject, content, false, true);
    }

    @Async
    public void sendActivationEmail(User user) {
        log.debug("Sending activation email to '{}'", user.getEmail());
        sendEmailFromTemplate(user, "mail/activationEmail", "email.activation.title");
    }

    @Async
    public void sendCreationEmail(User user) {
        log.debug("Sending creation email to '{}'", user.getEmail());
        sendEmailFromTemplate(user, "mail/creationEmail", "email.activation.title");
    }

    @Async
    public void sendPasswordResetMail(User user) {
        log.debug("Sending password reset email to '{}'", user.getEmail());
        sendEmailFromTemplate(user, "mail/passwordResetEmail", "email.reset.title");
    }
}
