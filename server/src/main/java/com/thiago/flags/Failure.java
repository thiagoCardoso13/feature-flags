package com.thiago.flags;

import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.ErrorResponseException;

/** A request that cannot be done, answered as an RFC 9457 problem. */
public class Failure extends ErrorResponseException {
    public Failure(HttpStatus status, String detail) {
        super(status, ProblemDetail.forStatusAndDetail(status, detail), null);
    }

    static Failure invalid(String detail) {
        return new Failure(HttpStatus.BAD_REQUEST, detail);
    }

    static Failure notFound(String detail) {
        return new Failure(HttpStatus.NOT_FOUND, detail);
    }
}
