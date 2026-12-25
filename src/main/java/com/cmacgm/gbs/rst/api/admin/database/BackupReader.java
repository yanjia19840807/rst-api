package com.cmacgm.gbs.rst.api.admin.database;

import java.io.BufferedInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.GZIPInputStream;

import com.cmacgm.gbs.rst.api.common.error.ApiException;
import org.springframework.http.HttpStatus;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.json.JsonMapper;

/**
 * Reads the manifest and the table rows of a backup. Every other line is skipped:
 * SQL in an uploaded file is never executed.
 */
final class BackupReader implements AutoCloseable {

    static final String TITLE = "-- RST database backup";
    static final String MANIFEST_PREFIX = "-- rst-manifest: ";
    static final String COMPLETE = "-- RST backup complete";
    static final String END_OF_ROWS = "\\.";

    private static final int MAX_LINE = 256 * 1024 * 1024;
    private static final Pattern COPY =
            Pattern.compile("COPY public\\.\"((?:[^\"]|\"\")+)\" \\((\".+\")\\) FROM stdin;");
    private static final Pattern IDENTIFIER = Pattern.compile("\"((?:[^\"]|\"\")+)\"");
    private static final JsonMapper JSON = JsonMapper.builder().build();

    private final InputStream input;
    private final long maxBytes;
    private final byte[] buffer = new byte[64 * 1024];
    private int position;
    private int limit;
    private long consumed;
    private byte[] line = new byte[8 * 1024];
    private int length;
    private final BackupManifest manifest;

    /**
     * Receives the rows of one file, table by table.
     */
    interface Handler {

        /**
         * @param table table name
         * @param columns columns in row order
         */
        void begin(String table, List<String> columns) throws IOException;

        /**
         * @param bytes one COPY text row with its line feed; reused after the call
         * @param size used bytes
         */
        void row(byte[] bytes, int size) throws IOException;

        void end() throws IOException;
    }

    /** Accepts every row, for a check of the whole file. */
    static final Handler DISCARD = new Handler() {
        @Override
        public void begin(String table, List<String> columns) {
        }

        @Override
        public void row(byte[] bytes, int size) {
        }

        @Override
        public void end() {
        }
    };

    /**
     * @param raw {@code .sql} or {@code .sql.gz} content
     * @param maxBytes largest accepted size after decompression
     */
    BackupReader(InputStream raw, long maxBytes) throws IOException {
        this.maxBytes = maxBytes;
        BufferedInputStream peek = new BufferedInputStream(raw);
        peek.mark(2);
        int first = peek.read();
        int second = peek.read();
        peek.reset();
        this.input = first == 0x1f && second == 0x8b ? new GZIPInputStream(peek, 64 * 1024) : peek;
        this.manifest = readManifest();
    }

    static String json(BackupManifest manifest) {
        return JSON.writeValueAsString(manifest);
    }

    BackupManifest manifest() {
        return manifest;
    }

    /**
     * Hands every table to the handler and checks the file against its manifest.
     */
    void readTables(Handler handler) throws IOException {
        Set<String> seen = new HashSet<>();
        boolean complete = false;
        while (readLine()) {
            if (length == 0) {
                continue;
            }
            complete = lineEquals(COMPLETE);
            if (length < 5 || line[0] != 'C' || line[1] != 'O' || line[2] != 'P' || line[3] != 'Y') {
                continue;
            }
            Matcher copy = COPY.matcher(text());
            if (!copy.matches()) {
                throw invalid("The backup file is damaged.");
            }
            String table = unquote(copy.group(1));
            boolean history = DatabaseSql.HISTORY.equals(table);
            Long expected = manifest.tables().get(table);
            if (!history && (expected == null || !seen.add(table))) {
                throw invalid("The backup file is damaged: unexpected table " + table + ".");
            }
            long rows = readRows(history ? DISCARD : handler, table, identifiers(copy.group(2)));
            if (!history && rows != expected) {
                throw invalid("The backup file is damaged: table " + table + " has " + rows
                        + " rows instead of " + expected + ".");
            }
        }
        if (!complete || seen.size() != manifest.tables().size()) {
            throw invalid("The backup file is incomplete. Download the backup again.");
        }
    }

    private long readRows(Handler handler, String table, List<String> columns) throws IOException {
        handler.begin(table, columns);
        long rows = 0;
        while (readLine()) {
            if (lineEquals(END_OF_ROWS)) {
                handler.end();
                return rows;
            }
            append((byte) '\n');
            handler.row(line, length);
            rows++;
        }
        throw invalid("The backup file is incomplete. Download the backup again.");
    }

    private BackupManifest readManifest() throws IOException {
        if (!readLine() || !lineEquals(TITLE)) {
            throw invalid("This is not an RST backup file.");
        }
        if (!readLine() || !text().startsWith(MANIFEST_PREFIX)) {
            throw invalid("This backup was made by an older version of this page. Restore it with psql.");
        }
        try {
            BackupManifest parsed =
                    JSON.readValue(text().substring(MANIFEST_PREFIX.length()), BackupManifest.class);
            if (parsed == null || parsed.format() != BackupManifest.FORMAT || !parsed.complete()) {
                throw invalid("This backup file format is not supported.");
            }
            return parsed;
        } catch (JacksonException exception) {
            throw invalid("The backup file is damaged.");
        }
    }

    private boolean readLine() throws IOException {
        length = 0;
        boolean any = false;
        while (true) {
            if (position == limit) {
                limit = Math.max(0, input.read(buffer));
                position = 0;
                if (limit == 0) {
                    return any;
                }
                consumed += limit;
                if (consumed > maxBytes) {
                    throw new ApiException(
                            HttpStatus.CONTENT_TOO_LARGE, "backup-too-large", "The backup file is too large.");
                }
            }
            any = true;
            int end = position;
            while (end < limit && buffer[end] != '\n') {
                end++;
            }
            append(buffer, position, end - position);
            boolean found = end < limit;
            position = found ? end + 1 : end;
            if (found) {
                return true;
            }
        }
    }

    private void append(byte[] source, int offset, int size) {
        ensure(size);
        System.arraycopy(source, offset, line, length, size);
        length += size;
    }

    private void append(byte value) {
        ensure(1);
        line[length++] = value;
    }

    private void ensure(int extra) {
        if (length + extra > MAX_LINE) {
            throw invalid("The backup file is damaged.");
        }
        if (length + extra > line.length) {
            line = Arrays.copyOf(line, Math.max(line.length * 2, length + extra));
        }
    }

    private String text() {
        return new String(line, 0, length, StandardCharsets.UTF_8);
    }

    private boolean lineEquals(String expected) {
        if (length != expected.length()) {
            return false;
        }
        for (int i = 0; i < length; i++) {
            if (line[i] != expected.charAt(i)) {
                return false;
            }
        }
        return true;
    }

    private static List<String> identifiers(String list) {
        List<String> names = new ArrayList<>();
        Matcher matcher = IDENTIFIER.matcher(list);
        while (matcher.find()) {
            names.add(unquote(matcher.group(1)));
        }
        return names;
    }

    private static String unquote(String name) {
        return name.replace("\"\"", "\"");
    }

    static ApiException invalid(String detail) {
        return new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, "backup-invalid", detail);
    }

    @Override
    public void close() throws IOException {
        input.close();
    }
}
