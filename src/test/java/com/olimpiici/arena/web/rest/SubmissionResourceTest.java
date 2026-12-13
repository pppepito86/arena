package com.olimpiici.arena.web.rest;

import static org.assertj.core.api.Assertions.assertThat;

import java.lang.reflect.Method;

import org.junit.Test;
import org.springframework.security.access.prepost.PreAuthorize;

import com.olimpiici.arena.security.AuthoritiesConstants;
import com.olimpiici.arena.service.dto.SubmissionDTO;

public class SubmissionResourceTest {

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
}
