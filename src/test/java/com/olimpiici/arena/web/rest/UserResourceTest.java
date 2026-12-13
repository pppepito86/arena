package com.olimpiici.arena.web.rest;

import static org.assertj.core.api.Assertions.assertThat;

import java.lang.reflect.Method;

import org.junit.Test;
import org.springframework.security.access.prepost.PreAuthorize;

import com.olimpiici.arena.security.AuthoritiesConstants;

public class UserResourceTest {

    @Test
    public void testGetUserRequiresAdminRole() throws Exception {
        Method method = UserResource.class.getMethod("getUser", String.class);
        PreAuthorize preAuthorize = method.getAnnotation(PreAuthorize.class);
        assertThat(preAuthorize).isNotNull();
        assertThat(preAuthorize.value()).contains(AuthoritiesConstants.ADMIN);
    }
}
