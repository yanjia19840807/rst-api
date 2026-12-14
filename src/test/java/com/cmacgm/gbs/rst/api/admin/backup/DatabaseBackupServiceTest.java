package com.cmacgm.gbs.rst.api.admin.backup;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class DatabaseBackupServiceTest {

    @Test
    void quotesIdentifiersAndSequenceLiterals() {
        assertEquals("\"odd\"\"name\"", DatabaseBackupService.quoteIdent("odd\"name"));
        assertEquals(
                "SELECT setval(format('%I.%I', 'public', 'seq''name')::regclass, 4, true);",
                DatabaseBackupService.setvalStatement("seq'name", 4, true));
        assertEquals(
                "SELECT setval(format('%I.%I', 'public', 'unused')::regclass, 1, false);",
                DatabaseBackupService.setvalStatement("unused", 1, false));
    }

    @Test
    void recognizesPostgreSQLOnly() {
        assertTrue(DatabaseBackupService.isPostgreSQL("PostgreSQL"));
        assertFalse(DatabaseBackupService.isPostgreSQL("H2"));
        assertFalse(DatabaseBackupService.isPostgreSQL(null));
    }
}
