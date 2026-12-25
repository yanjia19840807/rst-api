package com.cmacgm.gbs.rst.api.admin.database;

import java.io.IOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.sql.SQLException;
import java.time.Instant;
import java.util.Objects;
import java.util.Set;

import javax.sql.DataSource;

import com.cmacgm.gbs.rst.api.security.dev.DevIdentityService;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.zaxxer.hikari.HikariDataSource;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Pauses changes while a restore runs and signs everyone out once it has replaced the
 * data. Runs before Spring Security, and reads the shared state from the database, so
 * it works on every server.
 */
@Component
@Order(-200)
@ConditionalOnProperty(name = "app.database.restore-enabled", havingValue = "true")
public class RestoreGuardFilter extends OncePerRequestFilter {

    static final String PAGE = "/api/v1/admin/database";
    private static final Logger log = LoggerFactory.getLogger(RestoreGuardFilter.class);
    private static final Set<String> READS = Set.of("GET", "HEAD", "OPTIONS");
    private static final long REFRESH_NANOS = 1_000_000_000L;

    private final RestoreStore store;
    private final DataSource dataSource;
    private final ObjectProvider<DevIdentityService> identities;
    private final ObjectMapper objectMapper = new ObjectMapper();
    private volatile RestoreStore.Pulse pulse;
    private volatile long readAt;

    /**
     * @param store shared restore state
     * @param dataSource pool whose connections are renewed after a restore
     * @param identities cached URL identities, when that switch is on
     */
    public RestoreGuardFilter(
            RestoreStore store, DataSource dataSource, ObjectProvider<DevIdentityService> identities) {
        this.store = store;
        this.dataSource = dataSource;
        this.identities = identities;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        return !request.getRequestURI().startsWith("/api/");
    }

    @Override
    protected void doFilterInternal(
            HttpServletRequest request, HttpServletResponse response, FilterChain filterChain)
            throws ServletException, IOException {
        RestoreStore.Pulse current = current();
        String path = request.getRequestURI();
        boolean databasePage = path.equals(PAGE) || path.startsWith(PAGE + "/");
        if (current.running() && !databasePage && !READS.contains(request.getMethod())) {
            writePaused(request, response);
            return;
        }
        // The page that started the restore still has to show its result.
        boolean result = path.equals(PAGE) && READS.contains(request.getMethod());
        HttpSession session = result ? null : request.getSession(false);
        if (session != null && outdated(session.getCreationTime(), current.lastFinishedAt())) {
            session.invalidate();
        }
        filterChain.doFilter(request, response);
    }

    static boolean outdated(long sessionCreated, Instant lastFinishedAt) {
        return lastFinishedAt != null && sessionCreated < lastFinishedAt.toEpochMilli();
    }

    private RestoreStore.Pulse current() {
        RestoreStore.Pulse known = pulse;
        if (known != null && System.nanoTime() - readAt < REFRESH_NANOS) {
            return known;
        }
        synchronized (this) {
            if (pulse != null && System.nanoTime() - readAt < REFRESH_NANOS) {
                return pulse;
            }
            RestoreStore.Pulse previous = pulse;
            try {
                pulse = store.pulse();
            } catch (SQLException exception) {
                log.error("Restore state could not be read", exception);
                pulse = previous == null ? RestoreStore.Pulse.NONE : previous;
            }
            readAt = System.nanoTime();
            if (previous != null && !Objects.equals(previous.lastFinishedAt(), pulse.lastFinishedAt())) {
                forgetOldData();
            }
            return pulse;
        }
    }

    private void forgetOldData() {
        identities.ifAvailable(DevIdentityService::clear);
        try {
            if (dataSource.isWrapperFor(HikariDataSource.class)) {
                dataSource.unwrap(HikariDataSource.class).getHikariPoolMXBean().softEvictConnections();
            }
        } catch (SQLException exception) {
            log.warn("Database connections could not be renewed after the restore", exception);
        }
    }

    private void writePaused(HttpServletRequest request, HttpServletResponse response) throws IOException {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(
                HttpStatus.SERVICE_UNAVAILABLE,
                "The database is being restored. Changes are paused. Try again in a few minutes.");
        problem.setTitle("Database restore in progress");
        problem.setType(URI.create("https://rst.cmacgm.com/problems/database-restoring"));
        problem.setInstance(URI.create(request.getRequestURI()));
        response.setStatus(HttpStatus.SERVICE_UNAVAILABLE.value());
        response.setHeader("Retry-After", "60");
        response.setCharacterEncoding(StandardCharsets.UTF_8.name());
        response.setContentType(MediaType.APPLICATION_PROBLEM_JSON_VALUE);
        objectMapper.writeValue(response.getOutputStream(), problem);
    }
}
