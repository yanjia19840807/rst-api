package com.cmacgm.gbs.rst.api.common.logging;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicReference;

import jakarta.servlet.ServletException;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.slf4j.MDC;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

class RequestIdTests {

    private final RequestIdFilter filter = new RequestIdFilter();

    @AfterEach
    void clear() {
        MDC.clear();
    }

    @Test
    void numbersTheRequestAndClearsAfterwards() throws Exception {
        AtomicReference<String> during = new AtomicReference<>();
        MockHttpServletResponse response = new MockHttpServletResponse();

        filter.doFilter(new MockHttpServletRequest(), response,
                (request, ignored) -> during.set(RequestId.current()));

        assertThat(during.get()).matches("[0-9a-f]{12}");
        assertThat(response.getHeader("X-Request-ID")).isEqualTo(during.get());
        assertThat(RequestId.current()).isNull();
    }

    @Test
    void keepsAProxyNumberButNotOneThatCouldForgeLogLines() {
        assertThat(RequestId.accept("9f86d081884c7d659a2feaa0c55ad015")).isEqualTo("9f86d081884c7d659a2feaa0c55ad015");
        assertThat(RequestId.accept("abc\nERROR forged")).matches("[0-9a-f]{12}");
        assertThat(RequestId.accept("x".repeat(65))).matches("[0-9a-f]{12}");
        assertThat(RequestId.accept(null)).matches("[0-9a-f]{12}");
    }

    @Test
    void clearsTheNumberWhenTheRequestFails() {
        assertThatThrownBy(() -> filter.doFilter(new MockHttpServletRequest(), new MockHttpServletResponse(),
                (request, response) -> {
                    throw new ServletException("broken");
                }))
                .isInstanceOf(ServletException.class);
        assertThat(RequestId.current()).isNull();
    }

    @Test
    void anotherThreadKeepsTheNumber() {
        MDC.put(RequestId.MDC_KEY, "caller");
        AtomicReference<String> seen = new AtomicReference<>();
        Runnable task = RequestId.carry(() -> seen.set(RequestId.current()));
        MDC.clear();

        CompletableFuture.runAsync(task).join();

        assertThat(seen.get()).isEqualTo("caller");
    }
}
