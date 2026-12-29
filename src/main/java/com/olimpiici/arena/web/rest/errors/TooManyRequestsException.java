package com.olimpiici.arena.web.rest.errors;

import org.zalando.problem.AbstractThrowableProblem;
import org.zalando.problem.Status;

public class TooManyRequestsException extends AbstractThrowableProblem {

    private static final long serialVersionUID = 1L;

    public TooManyRequestsException(String title) {
        super(ErrorConstants.DEFAULT_TYPE, title, Status.TOO_MANY_REQUESTS);
    }
}
