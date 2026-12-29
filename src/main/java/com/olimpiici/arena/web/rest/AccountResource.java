package com.olimpiici.arena.web.rest;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Locale;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicReference;

import javax.servlet.http.HttpServletRequest;
import javax.validation.Valid;

import org.apache.commons.lang3.StringUtils;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import com.codahale.metrics.annotation.Timed;
import com.olimpiici.arena.domain.User;
import com.olimpiici.arena.repository.UserRepository;
import com.olimpiici.arena.security.SecurityUtils;
import com.olimpiici.arena.service.MailService;
import com.olimpiici.arena.service.UserService;
import com.olimpiici.arena.service.dto.PasswordChangeDTO;
import com.olimpiici.arena.service.dto.UserDTO;
import com.olimpiici.arena.service.util.RandomUtil;
import com.olimpiici.arena.web.rest.errors.EmailAlreadyUsedException;
import com.olimpiici.arena.web.rest.errors.EmailNotFoundException;
import com.olimpiici.arena.web.rest.errors.InternalServerErrorException;
import com.olimpiici.arena.web.rest.errors.InvalidActivationKeyException;
import com.olimpiici.arena.web.rest.errors.InvalidPasswordException;
import com.olimpiici.arena.web.rest.errors.LoginAlreadyUsedException;
import com.olimpiici.arena.web.rest.errors.TooManyRequestsException;
import com.olimpiici.arena.web.rest.vm.ActivationKeyVM;
import com.olimpiici.arena.web.rest.vm.KeyAndPasswordVM;
import com.olimpiici.arena.web.rest.vm.ManagedUserVM;
import com.olimpiici.arena.web.rest.vm.ResendActivationVM;

/**
 * REST controller for managing the current user's account.
 */
@RestController
@RequestMapping("/api")
public class AccountResource {

    static final Duration RESEND_COOLDOWN = Duration.ofSeconds(60);
    static final int MAX_RESENDS_PER_IP_PER_WINDOW = 30;
    private static final Duration PRUNE_INTERVAL = Duration.ofSeconds(30);
    private static final int COOLDOWN_PRUNE_THRESHOLD = 1000;
    private static final int MAX_COOLDOWN_ENTRIES = 10000;
    private static final int MAX_IP_LENGTH = 64;

    private final Logger log = LoggerFactory.getLogger(AccountResource.class);

    private final UserRepository userRepository;

    private final UserService userService;

    private final MailService mailService;

    private final Clock clock;

    private final ConcurrentHashMap<String, Instant> resendCooldowns = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<String, IpWindow> resendIpWindows = new ConcurrentHashMap<>();
    private final AtomicReference<Instant> lastPruneTime = new AtomicReference<>(Instant.EPOCH);

    private static final class IpWindow {
        final Instant windowStart;
        final int count;

        IpWindow(Instant windowStart, int count) {
            this.windowStart = windowStart;
            this.count = count;
        }
    }

    @Autowired
    public AccountResource(UserRepository userRepository, UserService userService, MailService mailService) {
        this(userRepository, userService, mailService, Clock.systemUTC());
    }

    AccountResource(UserRepository userRepository, UserService userService, MailService mailService, Clock clock) {
        this.userRepository = userRepository;
        this.userService = userService;
        this.mailService = mailService;
        this.clock = clock;
    }

    /**
     * POST  /register : register the user.
     *
     * @param managedUserVM the managed user View Model
     * @throws InvalidPasswordException 400 (Bad Request) if the password is incorrect
     * @throws EmailAlreadyUsedException 400 (Bad Request) if the email is already used
     * @throws LoginAlreadyUsedException 400 (Bad Request) if the login is already used
     */
    @PostMapping("/register")
    @Timed
    @ResponseStatus(HttpStatus.CREATED)
    public void registerAccount(@Valid @RequestBody ManagedUserVM managedUserVM) {
        if (!checkPasswordLength(managedUserVM.getPassword())) {
            throw new InvalidPasswordException();
        }
        User user = userService.registerUser(managedUserVM, managedUserVM.getPassword());
        mailService.sendActivationEmail(user);
    }

    /**
     * POST  /register/resend-activation : resend the activation email for an unactivated account,
     * reusing its existing activation key. Always returns 200 OK (unless rate-limited) to avoid
     * disclosing whether an email is registered.
     *
     * @param resendActivationVM the email to resend activation for
     * @param request the HTTP request (used for per-IP rate limiting)
     * @throws TooManyRequestsException 429 (Too Many Requests) if called again within the cooldown window
     */
    @PostMapping("/register/resend-activation")
    @Timed
    public void resendActivationEmail(@Valid @RequestBody ResendActivationVM resendActivationVM,
            HttpServletRequest request) {
        String normalizedEmail = resendActivationVM.getEmail().trim().toLowerCase(Locale.ROOT);
        String clientIp = extractClientIp(request);
        Instant now = clock.instant();

        pruneExpiredRateLimitsIfNeeded(now);

        // Per-IP rate limit (classroom-NAT friendly) prevents a single caller from flooding
        // the per-email cooldown map with distinct fake addresses.
        if (resendIpWindows.size() >= MAX_COOLDOWN_ENTRIES && !resendIpWindows.containsKey(clientIp)) {
            throw new TooManyRequestsException("Too many resend requests; please try again later");
        }
        boolean[] ipAllowed = { false };
        resendIpWindows.compute(clientIp, (ip, existing) -> {
            if (existing == null || !now.isBefore(existing.windowStart.plus(RESEND_COOLDOWN))) {
                ipAllowed[0] = true;
                return new IpWindow(now, 1);
            }
            if (existing.count < MAX_RESENDS_PER_IP_PER_WINDOW) {
                ipAllowed[0] = true;
                return new IpWindow(existing.windowStart, existing.count + 1);
            }
            return existing;
        });
        if (!ipAllowed[0]) {
            throw new TooManyRequestsException("Too many resend requests; please try again later");
        }

        if (resendCooldowns.size() >= MAX_COOLDOWN_ENTRIES && !resendCooldowns.containsKey(normalizedEmail)) {
            throw new TooManyRequestsException("Too many resend requests; please try again later");
        }
        boolean[] emailAllowed = { false };
        resendCooldowns.compute(normalizedEmail, (key, lastSent) -> {
            if (lastSent == null || !now.isBefore(lastSent.plus(RESEND_COOLDOWN))) {
                emailAllowed[0] = true;
                return now;
            }
            return lastSent;
        });
        if (!emailAllowed[0]) {
            throw new TooManyRequestsException("Please wait before requesting another activation email");
        }

        userService.findUnactivatedUserByEmailForActivationResend(normalizedEmail)
            .ifPresent(mailService::sendActivationEmail);
    }

    private void pruneExpiredRateLimitsIfNeeded(Instant now) {
        if (resendCooldowns.size() < COOLDOWN_PRUNE_THRESHOLD && resendIpWindows.size() < COOLDOWN_PRUNE_THRESHOLD) {
            return;
        }
        Instant previousPrune = lastPruneTime.get();
        if (now.isBefore(previousPrune.plus(PRUNE_INTERVAL))) {
            return;
        }
        if (lastPruneTime.compareAndSet(previousPrune, now)) {
            Instant cutoff = now.minus(RESEND_COOLDOWN);
            resendCooldowns.entrySet().removeIf(entry -> !entry.getValue().isAfter(cutoff));
            resendIpWindows.entrySet().removeIf(entry -> !entry.getValue().windowStart.isAfter(cutoff));
        }
    }

    private static String extractClientIp(HttpServletRequest request) {
        if (request == null) {
            return "unknown";
        }
        String remoteAddr = request.getRemoteAddr();
        String resolved = remoteAddr;
        if ("127.0.0.1".equals(remoteAddr) || "::1".equals(remoteAddr) || "0:0:0:0:0:0:0:1".equals(remoteAddr)) {
            String forwardedFor = request.getHeader("X-Forwarded-For");
            if (StringUtils.isNotBlank(forwardedFor)) {
                String[] parts = forwardedFor.split(",");
                if (parts.length > 0) {
                    String rightmost = parts[parts.length - 1].trim();
                    if (StringUtils.isNotBlank(rightmost)) {
                        resolved = rightmost;
                    }
                }
            }
        }
        if (StringUtils.isBlank(resolved)) {
            return "unknown";
        }
        return resolved.length() > MAX_IP_LENGTH ? resolved.substring(0, MAX_IP_LENGTH) : resolved;
    }

    /**
     * POST  /activate : activate the registered user.
     *
     * @param activationKeyVM the activation key payload
     * @throws InvalidActivationKeyException 400 (Bad Request) if no user was found for the activation key
     */
    @PostMapping("/activate")
    @Timed
    public void activateAccount(@Valid @RequestBody ActivationKeyVM activationKeyVM) {
        Optional<User> user = userService.activateRegistration(activationKeyVM.getKey().trim());
        if (!user.isPresent()) {
            throw new InvalidActivationKeyException();
        }
    }

    /**
     * GET  /authenticate : check if the user is authenticated, and return its login.
     *
     * @param request the HTTP request
     * @return the login if the user is authenticated
     */
    @GetMapping("/authenticate")
    @Timed
    public String isAuthenticated(HttpServletRequest request) {
        log.debug("REST request to check if the current user is authenticated");
        return request.getRemoteUser();
    }

    /**
     * GET  /account : get the current user.
     *
     * @return the current user
     * @throws RuntimeException 500 (Internal Server Error) if the user couldn't be returned
     */
    @GetMapping("/account")
    @Timed
    public UserDTO getAccount() {
        return userService.getUserWithAuthorities()
            .map(UserDTO::new)
            .orElseThrow(() -> new InternalServerErrorException("User could not be found"));
    }

    /**
     * POST  /account : update the current user information.
     *
     * @param userDTO the current user information
     * @throws EmailAlreadyUsedException 400 (Bad Request) if the email is already used
     * @throws RuntimeException 500 (Internal Server Error) if the user login wasn't found
     */
    @PostMapping("/account")
    @Timed
    public void saveAccount(@Valid @RequestBody UserDTO userDTO) {
        final String userLogin = SecurityUtils.getCurrentUserLogin().orElseThrow(() -> new InternalServerErrorException("Current user login not found"));
        Optional<User> existingUser = userRepository.findOneByEmailIgnoreCase(userDTO.getEmail());
        if (existingUser.isPresent() && (!existingUser.get().getLogin().equalsIgnoreCase(userLogin))) {
            throw new EmailAlreadyUsedException();
        }
        Optional<User> maybeUser = userRepository.findOneByLogin(userLogin);
        if (!maybeUser.isPresent()) {
            throw new InternalServerErrorException("User could not be found");
        }
        userService.updateUser(userDTO.getFirstName(), userDTO.getLastName(), userDTO.getEmail(),
            userDTO.getLangKey(), userDTO.getImageUrl());

        User user = maybeUser.get();
        String newEmail = userDTO.getEmail();
        String oldEmail = user.getEmail();

        // The email changed, so the user has to be activated again.
        if (!newEmail.equals(oldEmail)) {
            // Upate the user object, so it contains the new email.
            user = userRepository.findOneByLogin(userLogin).get();
            user.setActivationKey(RandomUtil.generateActivationKey());
            user.setActivated(false);
            user = userRepository.save(user);

            mailService.sendActivationEmail(user);
        }
    }

    /**
     * POST  /account/change-password : changes the current user's password
     *
     * @param passwordChangeDto current and new password
     * @throws InvalidPasswordException 400 (Bad Request) if the new password is incorrect
     */
    @PostMapping(path = "/account/change-password")
    @Timed
    public void changePassword(@RequestBody PasswordChangeDTO passwordChangeDto) {
        if (!checkPasswordLength(passwordChangeDto.getNewPassword())) {
            throw new InvalidPasswordException();
        }
        userService.changePassword(passwordChangeDto.getCurrentPassword(), passwordChangeDto.getNewPassword());
    }

    /**
     * POST   /account/reset-password/init : Send an email to reset the password of the user
     *
     * @param mail the mail of the user
     * @throws EmailNotFoundException 400 (Bad Request) if the email address is not registered
     */
    @PostMapping(path = "/account/reset-password/init")
    @Timed
    public void requestPasswordReset(@RequestBody String mail) {
       mailService.sendPasswordResetMail(
           userService.requestPasswordReset(mail)
               .orElseThrow(EmailNotFoundException::new)
       );
    }

    /**
     * POST   /account/reset-password/finish : Finish to reset the password of the user
     *
     * @param keyAndPassword the generated key and the new password
     * @throws InvalidPasswordException 400 (Bad Request) if the password is incorrect
     * @throws RuntimeException 500 (Internal Server Error) if the password could not be reset
     */
    @PostMapping(path = "/account/reset-password/finish")
    @Timed
    public void finishPasswordReset(@RequestBody KeyAndPasswordVM keyAndPassword) {
        if (!checkPasswordLength(keyAndPassword.getNewPassword())) {
            throw new InvalidPasswordException();
        }
        Optional<User> user =
            userService.completePasswordReset(keyAndPassword.getNewPassword(), keyAndPassword.getKey());

        if (!user.isPresent()) {
            throw new InternalServerErrorException("No user was found for this reset key");
        }
    }

    private static boolean checkPasswordLength(String password) {
        return !StringUtils.isEmpty(password) &&
            password.length() >= ManagedUserVM.PASSWORD_MIN_LENGTH &&
            password.length() <= ManagedUserVM.PASSWORD_MAX_LENGTH;
    }
}
