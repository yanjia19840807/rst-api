package com.cmacgm.gbs.rst.api.admin.database.api;

import java.io.IOException;
import java.time.Clock;
import java.time.Duration;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.Locale;

import com.cmacgm.gbs.rst.api.admin.database.BackupKind;
import com.cmacgm.gbs.rst.api.admin.database.DatabaseBackupService;
import com.cmacgm.gbs.rst.api.admin.database.DatabaseEnvironment;
import com.cmacgm.gbs.rst.api.admin.database.DatabaseRestoreService;
import com.cmacgm.gbs.rst.api.admin.database.RestoreStatus;
import com.cmacgm.gbs.rst.api.audit.application.AuditObject;
import com.cmacgm.gbs.rst.api.audit.application.AuditRecorder;
import com.cmacgm.gbs.rst.api.audit.domain.AuditAction;
import com.cmacgm.gbs.rst.api.audit.domain.AuditDetail;
import com.cmacgm.gbs.rst.api.security.RstPrincipal;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.context.request.async.AsyncWebRequest;
import org.springframework.web.context.request.async.StandardServletAsyncWebRequest;
import org.springframework.web.context.request.async.WebAsyncUtils;
import org.springframework.web.servlet.mvc.method.annotation.StreamingResponseBody;

/**
 * Admin backup and restore of the application database.
 */
@RestController
@RequestMapping("/api/v1/admin/database")
@PreAuthorize("hasRole('ADMIN')")
public class DatabaseController {

    private static final DateTimeFormatter FILE_TIME =
            DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss'Z'").withZone(ZoneOffset.UTC);

    private final DatabaseBackupService backups;
    private final DatabaseRestoreService restores;
    private final DatabaseEnvironment environment;
    private final Clock clock;
    private final AuditRecorder audits;

    /**
     * @param backups backup writer
     * @param restores restore runs
     * @param environment name used in the file name
     * @param clock file name time
     * @param audits who downloaded a backup
     */
    public DatabaseController(
            DatabaseBackupService backups,
            DatabaseRestoreService restores,
            DatabaseEnvironment environment,
            Clock clock,
            AuditRecorder audits) {
        this.backups = backups;
        this.restores = restores;
        this.environment = environment;
        this.clock = clock;
        this.audits = audits;
    }

    /**
     * @return environment, version, and restore state
     */
    @GetMapping
    public DatabaseRestoreService.Overview overview() {
        return restores.overview();
    }

    /**
     * Streams schema {@code public} as a compressed {@code psql} script.
     *
     * @param content rows only, or tables and rows
     * @param principal signed-in admin
     * @param request current request, so the stream can outlive the default async timeout
     * @return attachment
     */
    @GetMapping("/backup")
    public ResponseEntity<StreamingResponseBody> backup(
            @RequestParam(defaultValue = "DATA") BackupKind content,
            @AuthenticationPrincipal RstPrincipal principal,
            HttpServletRequest request) {
        backups.requireAvailable(content);
        AsyncWebRequest asyncWebRequest = WebAsyncUtils.getAsyncManager(request).getAsyncWebRequest();
        if (asyncWebRequest instanceof StandardServletAsyncWebRequest servletAsync) {
            servletAsync.setTimeout(Duration.ofMinutes(30).toMillis());
        }
        String actor = principal == null ? "unknown" : principal.realCcgid();
        String filename = "rst-" + environment.name().toLowerCase(Locale.ROOT)
                + (content == BackupKind.DATA ? "-data-" : "-schema-data-")
                + FILE_TIME.format(clock.instant()) + ".sql.gz";
        // The stream runs on another thread without a login, so the event is written first.
        audits.recordCurrent(
                AuditObject.backup(filename),
                AuditAction.DOWNLOAD,
                AuditDetail.ofNote(content == BackupKind.DATA ? "Data only." : "Tables and data."));
        StreamingResponseBody body = output -> backups.write(output, content, actor);
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"" + filename + "\"")
                .header(HttpHeaders.CACHE_CONTROL, "no-store")
                .contentType(MediaType.parseMediaType("application/gzip"))
                .body(body);
    }

    /**
     * Checks a backup file. Nothing is changed.
     *
     * @param request file as the request body
     * @return content and any reason it cannot be restored
     */
    @PostMapping(value = "/restore/inspect", consumes = MediaType.APPLICATION_OCTET_STREAM_VALUE)
    public DatabaseRestoreService.Inspection inspect(HttpServletRequest request) throws IOException {
        return restores.inspect(request.getInputStream());
    }

    /**
     * Replaces every row of this database with the backup.
     *
     * @param confirm typed environment name
     * @param fileName name shown in the history
     * @param principal signed-in admin
     * @param request file as the request body
     * @return running state
     */
    @PostMapping(value = "/restore", consumes = MediaType.APPLICATION_OCTET_STREAM_VALUE)
    @ResponseStatus(HttpStatus.ACCEPTED)
    public RestoreStatus restore(
            @RequestParam String confirm,
            @RequestParam(required = false) String fileName,
            @AuthenticationPrincipal RstPrincipal principal,
            HttpServletRequest request) throws IOException {
        return restores.start(request.getInputStream(), fileName, confirm, principal);
    }

    /**
     * Puts the data from before the last restore back.
     *
     * @param confirm typed environment name
     * @param principal signed-in admin
     * @return finished run
     */
    @PostMapping("/restore/undo")
    public RestoreStatus undo(
            @RequestParam String confirm,
            @AuthenticationPrincipal RstPrincipal principal) {
        return restores.undo(confirm, principal);
    }
}
