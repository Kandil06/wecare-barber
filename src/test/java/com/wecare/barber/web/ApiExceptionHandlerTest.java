package com.wecare.barber.web;

import org.junit.jupiter.api.Test;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.ProblemDetail;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.web.multipart.MaxUploadSizeExceededException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ApiExceptionHandlerTest {

    private final ApiExceptionHandler handler = new ApiExceptionHandler();

    @Test
    void duplicateRowIsAConflictNotAServerError() {
        ProblemDetail p = handler.handleConflict(
                new DataIntegrityViolationException("duplicate key value violates unique constraint \"uk_reviews_booking\""));
        assertThat(p.getStatus()).isEqualTo(409);
        assertThat(p.getDetail()).doesNotContain("constraint");
    }

    @Test
    void oversizedUploadIs413() {
        assertThat(handler.handleTooLarge(new MaxUploadSizeExceededException(5_000_000)).getStatus()).isEqualTo(413);
    }

    @Test
    void unexpectedErrorsHideTheirDetails() throws Exception {
        ProblemDetail p = handler.handleUnexpected(new IllegalStateException("password=hunter2 at row 7"));
        assertThat(p.getStatus()).isEqualTo(500);
        assertThat(p.getDetail()).doesNotContain("hunter2");
    }

    @Test
    void securityExceptionsAreLeftToSpringSecurity() {
        assertThatThrownBy(() -> handler.handleUnexpected(new AccessDeniedException("no")))
                .isInstanceOf(AccessDeniedException.class);
    }
}
