package com.cmacgm.gbs.rst.api.common.error;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;
import org.springframework.http.ProblemDetail;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.web.bind.MissingServletRequestParameterException;

class GlobalExceptionHandlerTests {

    @Test
    void exposesStackForUnexpectedErrorsWhenEnabled() throws Exception {
        GlobalExceptionHandler handler = new GlobalExceptionHandler(true);
        MockHttpServletRequest request = new MockHttpServletRequest("POST", "/api/v1/exercises");

        ProblemDetail problem = handler.handleUnexpected(new IllegalStateException("boom"), request);

        assertThat(problem.getStatus()).isEqualTo(500);
        assertThat(problem.getDetail()).isEqualTo("IllegalStateException: boom");
        assertThat(problem.getProperties()).containsKey("trace");
        assertThat(String.valueOf(problem.getProperties().get("trace")))
                .contains("IllegalStateException")
                .contains("GlobalExceptionHandlerTests");
    }

    @Test
    void hidesStackWhenDisabled() throws Exception {
        GlobalExceptionHandler handler = new GlobalExceptionHandler(false);
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/v1/exercises");

        ProblemDetail problem = handler.handleUnexpected(new IllegalStateException("boom"), request);

        assertThat(problem.getStatus()).isEqualTo(500);
        assertThat(problem.getDetail()).isEqualTo("An unexpected error occurred.");
        assertThat(problem.getProperties()).isNull();
    }

    @Test
    void leavesFrameworkErrorsUntouched() {
        GlobalExceptionHandler handler = new GlobalExceptionHandler(true);
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/v1/exercises");
        MissingServletRequestParameterException missing =
                new MissingServletRequestParameterException("id", "String");
        AccessDeniedException denied = new AccessDeniedException("no");

        assertThatThrownBy(() -> handler.handleUnexpected(missing, request)).isSameAs(missing);
        assertThatThrownBy(() -> handler.handleUnexpected(denied, request)).isSameAs(denied);
    }
}
