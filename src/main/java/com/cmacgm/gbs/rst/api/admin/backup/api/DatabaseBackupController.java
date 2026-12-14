package com.cmacgm.gbs.rst.api.admin.backup.api;

import java.time.Duration;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.time.Instant;

import com.cmacgm.gbs.rst.api.admin.backup.DatabaseBackupService;
import com.cmacgm.gbs.rst.api.security.RstPrincipal;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.context.request.async.AsyncWebRequest;
import org.springframework.web.context.request.async.StandardServletAsyncWebRequest;
import org.springframework.web.context.request.async.WebAsyncUtils;
import org.springframework.web.servlet.mvc.method.annotation.StreamingResponseBody;

/**
 * Admin download of a restorable SQL snapshot.
 */
@RestController
@RequestMapping("/api/v1/admin/database-backup")
@PreAuthorize("hasRole('ADMIN')")
public class DatabaseBackupController {

    private static final DateTimeFormatter FILE_TIME =
            DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss'Z'").withZone(ZoneOffset.UTC);

    private final DatabaseBackupService backups;

    /**
     * @param backups snapshot writer
     */
    public DatabaseBackupController(DatabaseBackupService backups) {
        this.backups = backups;
    }

    /**
     * Streams schema {@code public} as a {@code psql} script.
     *
     * @param principal signed-in admin
     * @param request current request, so the stream can outlive the default async timeout
     * @return SQL attachment
     */
    @GetMapping
    public ResponseEntity<StreamingResponseBody> download(
            @AuthenticationPrincipal RstPrincipal principal,
            HttpServletRequest request) {
        backups.requirePostgreSQL();
        AsyncWebRequest asyncWebRequest = WebAsyncUtils.getAsyncManager(request).getAsyncWebRequest();
        if (asyncWebRequest instanceof StandardServletAsyncWebRequest servletAsync) {
            servletAsync.setTimeout(Duration.ofMinutes(30).toMillis());
        }
        String actor = principal == null ? "unknown" : principal.realCcgid();
        String filename = "rst-backup-" + FILE_TIME.format(Instant.now()) + ".sql";
        StreamingResponseBody body = output -> backups.write(output, actor);
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"" + filename + "\"")
                .header(HttpHeaders.CACHE_CONTROL, "no-store")
                .contentType(MediaType.parseMediaType("application/sql"))
                .body(body);
    }
}
