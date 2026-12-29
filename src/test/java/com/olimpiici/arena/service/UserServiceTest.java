package com.olimpiici.arena.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Instant;
import java.util.Collections;
import java.util.Optional;

import org.junit.Before;
import org.junit.Test;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;
import org.springframework.cache.Cache;
import org.springframework.cache.CacheManager;
import org.springframework.security.crypto.password.PasswordEncoder;

import com.olimpiici.arena.domain.User;
import com.olimpiici.arena.repository.AuthorityRepository;
import com.olimpiici.arena.repository.UserRepository;
import com.olimpiici.arena.service.dto.UserDTO;
import com.olimpiici.arena.web.rest.errors.LoginAlreadyUsedException;

public class UserServiceTest {

    @Mock
    private UserRepository userRepository;

    @Mock
    private PasswordEncoder passwordEncoder;

    @Mock
    private AuthorityRepository authorityRepository;

    @Mock
    private CacheManager cacheManager;

    @Mock
    private Cache cache;

    private UserService userService;

    @Before
    public void setup() {
        MockitoAnnotations.initMocks(this);
        when(cacheManager.getCache(any())).thenReturn(cache);
        userService = new UserService(userRepository, passwordEncoder, authorityRepository, cacheManager);
    }

    @Test
    public void testRegisterUser_DoesNotDeleteAdminDeactivatedUser() {
        User deactivated = new User();
        deactivated.setId(42L);
        deactivated.setLogin("banneduser");
        deactivated.setEmail("banned@example.com");
        deactivated.setActivated(false);
        deactivated.setActivationKey(null);

        UserDTO dto = new UserDTO();
        dto.setLogin("banneduser");
        dto.setEmail("new@example.com");

        when(userRepository.findOneByLogin("banneduser")).thenReturn(Optional.of(deactivated));

        assertThatThrownBy(() -> userService.registerUser(dto, "secret123"))
            .isInstanceOf(LoginAlreadyUsedException.class);

        verify(userRepository, never()).delete(any());
    }

    @Test
    public void testRegisterUser_DoesNotDeleteNonRemovableUnactivatedUser() {
        User withSubmissions = new User();
        withSubmissions.setId(43L);
        withSubmissions.setLogin("emailchanger");
        withSubmissions.setEmail("old@example.com");
        withSubmissions.setActivated(false);
        withSubmissions.setActivationKey("some-key");

        UserDTO dto = new UserDTO();
        dto.setLogin("emailchanger");
        dto.setEmail("other@example.com");

        when(userRepository.findOneByLogin("emailchanger")).thenReturn(Optional.of(withSubmissions));
        when(userRepository.isRemovableNotActivatedUser(43L)).thenReturn(false);

        assertThatThrownBy(() -> userService.registerUser(dto, "secret123"))
            .isInstanceOf(LoginAlreadyUsedException.class);

        verify(userRepository, never()).delete(any());
    }

    @Test
    public void testRemoveNotActivatedUsers_DeletesOnlyRemovableCandidates() {
        User removable = new User();
        removable.setId(99L);
        removable.setLogin("abandoned");
        removable.setEmail("abandoned@example.com");

        when(userRepository.findAllRemovableNotActivatedUsers(any(Instant.class)))
            .thenReturn(Collections.singletonList(removable));

        userService.removeNotActivatedUsers();

        verify(userRepository).delete(removable);
    }

    @Test
    public void testFindUnactivatedUserByEmailForActivationResend_ReusesExistingKeyWithoutModifyingOrDeleting() {
        User pending = new User();
        pending.setId(101L);
        pending.setLogin("student1");
        pending.setEmail("student1@example.com");
        pending.setActivated(false);
        pending.setActivationKey("existing-key-1234567");

        when(userRepository.findOneByEmailIgnoreCase("student1@example.com")).thenReturn(Optional.of(pending));

        Optional<User> result = userService.findUnactivatedUserByEmailForActivationResend("  student1@example.com ");

        assertThat(result).isPresent();
        assertThat(result.get().getActivationKey()).isEqualTo("existing-key-1234567");
        verify(userRepository, never()).delete(any());
        verify(userRepository, never()).save(any());
    }

    @Test
    public void testFindUnactivatedUserByEmailForActivationResend_IgnoresActivatedAndAdminDeactivatedUsers() {
        User activated = new User();
        activated.setId(102L);
        activated.setEmail("active@example.com");
        activated.setActivated(true);
        activated.setActivationKey(null);

        User adminDeactivated = new User();
        adminDeactivated.setId(103L);
        adminDeactivated.setEmail("banned@example.com");
        adminDeactivated.setActivated(false);
        adminDeactivated.setActivationKey(null);

        when(userRepository.findOneByEmailIgnoreCase("active@example.com")).thenReturn(Optional.of(activated));
        when(userRepository.findOneByEmailIgnoreCase("banned@example.com")).thenReturn(Optional.of(adminDeactivated));
        when(userRepository.findOneByEmailIgnoreCase("missing@example.com")).thenReturn(Optional.empty());

        assertThat(userService.findUnactivatedUserByEmailForActivationResend("active@example.com")).isEmpty();
        assertThat(userService.findUnactivatedUserByEmailForActivationResend("banned@example.com")).isEmpty();
        assertThat(userService.findUnactivatedUserByEmailForActivationResend("missing@example.com")).isEmpty();
        assertThat(userService.findUnactivatedUserByEmailForActivationResend(null)).isEmpty();
        assertThat(userService.findUnactivatedUserByEmailForActivationResend("   ")).isEmpty();

        User blankKeyUser = new User();
        blankKeyUser.setId(104L);
        blankKeyUser.setEmail("blankkey@example.com");
        blankKeyUser.setActivated(false);
        blankKeyUser.setActivationKey("   ");
        when(userRepository.findOneByEmailIgnoreCase("blankkey@example.com")).thenReturn(Optional.of(blankKeyUser));
        assertThat(userService.findUnactivatedUserByEmailForActivationResend("blankkey@example.com")).isEmpty();
    }

    @Test
    public void testUpdateUser_ClearsActivationKeyWhenAdminChangesActivationState() {
        User existing = new User();
        existing.setId(200L);
        existing.setLogin("student");
        existing.setEmail("student@example.com");
        existing.setActivated(true);
        existing.setActivationKey("leftover-key-1234567");

        when(userRepository.findById(200L)).thenReturn(Optional.of(existing));

        UserDTO deactivateDto = new UserDTO();
        deactivateDto.setId(200L);
        deactivateDto.setLogin("student");
        deactivateDto.setEmail("student@example.com");
        deactivateDto.setActivated(false);
        deactivateDto.setAuthorities(Collections.emptySet());

        userService.updateUser(deactivateDto);

        assertThat(existing.getActivated()).isFalse();
        assertThat(existing.getActivationKey()).isNull();
    }
}
