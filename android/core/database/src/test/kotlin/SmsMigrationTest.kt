package app.hamsafar.android.core.database

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.File
import java.sql.Connection
import java.sql.DriverManager
import java.sql.SQLException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/**
 * Host-side validation of the exported Room schemas and the explicit 8 -> 9
 * migration. Executes the same generated DDL/SQL as the app against real SQLite
 * (via sqlite-jdbc), including deduplication and fresh-vs-migrated parity.
 */
class SmsMigrationTest {

    @Test
    fun migration8To9DeduplicatesPreservesDataAndMatchesFreshSchema() {
        val schemaDir = locateSchemaDir()
        val v8 = readSchema(File(schemaDir, "8.json"))
        val v9 = readSchema(File(schemaDir, "9.json"))

        DriverManager.getConnection("jdbc:sqlite::memory:").use { migrated ->
            createFromSchema(migrated, v8)
            seedLegacyDuplicates(migrated)
            SMS_MIGRATION_8_9_SQL.forEach { sql -> migrated.exec(sql) }

            // Duplicate legacy rows collapse to one per logical key, while
            // other owners' rows survive untouched.
            assertEquals(1, migrated.count("SELECT COUNT(*) FROM sms_rule_executions WHERE userId='u1'"))
            assertEquals(1, migrated.count("SELECT COUNT(*) FROM sms_rule_executions WHERE userId='u2'"))
            assertEquals(1, migrated.count("SELECT COUNT(*) FROM sms_matches WHERE userId='u1'"))
            assertEquals(1, migrated.count("SELECT COUNT(*) FROM sms_matches WHERE userId='u2'"))
            assertEquals(1, migrated.count("SELECT COUNT(*) FROM sms_notification_deliveries WHERE userId='u1'"))
            assertEquals(1, migrated.count("SELECT COUNT(*) FROM sms_notification_deliveries WHERE userId='u2'"))
            assertEquals(2, migrated.count("SELECT COUNT(*) FROM sms_messages"))
            assertEquals(1, migrated.count("SELECT COUNT(*) FROM sms_rules"))
            assertEquals(1, migrated.count("SELECT COUNT(*) FROM sms_feedback"))
            assertEquals(1, migrated.count("SELECT COUNT(*) FROM sms_pending_proposals"))

            // New composite uniqueness allows the same fingerprint for another
            // owner but rejects duplicates within one owner.
            migrated.exec(
                "INSERT INTO sms_messages VALUES ('m3','u2','fp-1','sender','body',1,2,1,1,'processed',NULL,0,1)"
            )
            expectUniqueViolation(migrated) {
                migrated.exec(
                    "INSERT INTO sms_messages VALUES ('m4','u1','fp-1','sender','body',1,2,1,1,'processed',NULL,0,1)"
                )
            }
            expectUniqueViolation(migrated) {
                migrated.exec(
                    "INSERT INTO sms_rule_executions VALUES ('e9','u1','r1','rec1',1,1,'matched',1.0,NULL,NULL)"
                )
            }
            expectUniqueViolation(migrated) {
                migrated.exec(
                    "INSERT INTO sms_matches VALUES ('mx','u1','r1','rec1','s',1,'{}',1.0,'high',NULL,NULL)"
                )
            }
            expectUniqueViolation(migrated) {
                migrated.exec(
                    "INSERT INTO sms_notification_deliveries VALUES ('dx','u1','match-1','c',0,'pending',1,1)"
                )
            }

            // Fresh install schema and migrated schema must be structurally equal.
            DriverManager.getConnection("jdbc:sqlite::memory:").use { fresh ->
                createFromSchema(fresh, v9)
                assertEquals(snapshot(fresh), snapshot(migrated))
            }
            migrated.exec("INSERT INTO sms_account_state VALUES ('u1',0,1)")
            assertEquals(1, migrated.count("SELECT COUNT(*) FROM sms_account_state"))
        }
    }

    @Test
    fun migration9To10AddsAnalysisTablePreservesDataAndMatchesFreshSchema() {
        val schemaDir = locateSchemaDir()
        val v9 = readSchema(File(schemaDir, "9.json"))
        val v10 = readSchema(File(schemaDir, "10.json"))

        DriverManager.getConnection("jdbc:sqlite::memory:").use { migrated ->
            createFromSchema(migrated, v9)
            migrated.exec(
                "INSERT INTO sms_messages VALUES ('m1','u1','fp-1','sender','body',1,2,1,1,'processed',NULL,0,1)"
            )
            SMS_MIGRATION_9_10_SQL.forEach { sql -> migrated.exec(sql) }

            // Existing rows are preserved and the new table starts empty.
            assertEquals(1, migrated.count("SELECT COUNT(*) FROM sms_messages"))
            assertEquals(0, migrated.count("SELECT COUNT(*) FROM sms_analysis"))

            migrated.exec(
                "INSERT INTO sms_analysis VALUES " +
                    "('a1','u1','m1','delivery',0.78,0.5,'delivery information','{}','local_category_classifier',1,1,0,0)"
            )
            assertEquals(1, migrated.count("SELECT COUNT(*) FROM sms_analysis"))

            // (userId, recordId) is unique per owner but the same record id may
            // be analyzed for a different owner.
            expectUniqueViolation(migrated) {
                migrated.exec(
                    "INSERT INTO sms_analysis VALUES " +
                        "('a2','u1','m1','delivery',0.78,0.5,'x','{}','local_category_classifier',1,1,0,0)"
                )
            }
            migrated.exec(
                "INSERT INTO sms_analysis VALUES " +
                    "('a3','u2','m1','delivery',0.78,0.5,'x','{}','local_category_classifier',1,1,0,0)"
            )
            assertEquals(2, migrated.count("SELECT COUNT(*) FROM sms_analysis"))

            // Fresh install schema and migrated schema must be structurally equal.
            DriverManager.getConnection("jdbc:sqlite::memory:").use { fresh ->
                createFromSchema(fresh, v10)
                assertEquals(snapshot(fresh), snapshot(migrated))
            }
        }
    }

    @Test
    fun importantMessagesViewExcludesDismissedScopesOwnerOrdersAndSurvivesRawPurge() {
        val v10 = readSchema(File(locateSchemaDir(), "10.json"))
        DriverManager.getConnection("jdbc:sqlite::memory:").use { db ->
            createFromSchema(db, v10)
            db.exec("INSERT INTO sms_messages VALUES ('m1','u1','fp-1','Snap','body one',1,1,1,1,'processed',NULL,0,1)")
            db.exec("INSERT INTO sms_messages VALUES ('m2','u1','fp-2','Bank','body two',1,1,1,1,'processed',NULL,0,1)")
            // Visible, visible-with-higher-score, dismissed, and other-owner rows.
            db.exec("INSERT INTO sms_analysis VALUES ('a1','u1','m1','delivery',0.80,0.5,'s','{\"expiryEpochMs\":1}','local',1,10,0,0)")
            db.exec("INSERT INTO sms_analysis VALUES ('a2','u1','m2','banking_transaction',0.95,0.5,'s','{}','local',1,20,0,0)")
            db.exec("INSERT INTO sms_analysis VALUES ('a3','u1','m3','delivery',0.99,0.5,'s','{}','local',1,30,0,1)")
            db.exec("INSERT INTO sms_analysis VALUES ('a4','u2','m1','delivery',0.97,0.5,'s','{}','local',1,40,0,0)")

            val rows = queryImportantMessages(db, "u1", 50)
            // Dismissed (a3) and other-owner (a4) rows are excluded; ordered by score desc.
            assertEquals(2, rows.size)
            assertEquals("a2", rows[0].analysisId)
            assertEquals("a1", rows[1].analysisId)
            assertEquals("Snap", rows[1].sender)
            assertEquals("body one", rows[1].body)
            assertEquals(0, rows[1].isDismissed)

            // Purging the raw body must not drop the sanitized analysis: the
            // LEFT JOIN yields null content, which the UI renders as the
            // "no longer available" placeholder instead of crashing.
            db.exec("DELETE FROM sms_messages WHERE userId='u1'")
            val afterPurge = queryImportantMessages(db, "u1", 50)
            assertEquals(2, afterPurge.size)
            assertNull(afterPurge[0].sender)
            assertNull(afterPurge[0].body)
        }
    }

    @Test
    fun claimSqlIsAtomicUnderConcurrencyAndRecoversOnlyStaleClaims() {
        val dbFile = File.createTempFile("sms-cas-", ".sqlite")
        dbFile.deleteOnExit()
        val url = "jdbc:sqlite:${dbFile.absolutePath}"
        val v9 = readSchema(File(locateSchemaDir(), "9.json"))

        DriverManager.getConnection(url).use { setup ->
            createFromSchema(setup, v9)
            setup.exec("PRAGMA journal_mode=WAL")
            setup.exec(
                "INSERT INTO sms_notification_deliveries VALUES " +
                    "('d1','u1','match-1','sms_monitoring_default',0,'pending',100,100)"
            )
        }

        val gate = CountDownLatch(1)
        val winners = AtomicInteger(0)
        val pool = Executors.newFixedThreadPool(4)
        try {
            val futures = (1..4).map {
                pool.submit {
                    DriverManager.getConnection(url).use { db ->
                        db.exec("PRAGMA busy_timeout=10000")
                        gate.await()
                        if (claim(db, "u1", "d1", "claimed", now = 1_000L, staleBefore = 500L) == 1) {
                            winners.incrementAndGet()
                        }
                    }
                }
            }
            gate.countDown()
            futures.forEach { it.get(15, TimeUnit.SECONDS) }
        } finally {
            pool.shutdownNow()
        }
        assertEquals("exactly one concurrent claim may win", 1, winners.get())

        DriverManager.getConnection(url).use { db ->
            // Fresh claim is owned by the winner; others cannot steal it.
            assertEquals(0, claim(db, "u1", "d1", "claimed", now = 1_100L, staleBefore = 900L))
            // Once the claim is stale, recovery may reclaim exactly once.
            assertEquals(1, claim(db, "u1", "d1", "claimed", now = 2_000L, staleBefore = 1_500L))
            assertEquals(0, claim(db, "u1", "d1", "claimed", now = 2_001L, staleBefore = 1_501L))
            // Terminal delivered rows are never claimable, even when old.
            db.exec("UPDATE sms_notification_deliveries SET status='delivered' WHERE id='d1'")
            assertEquals(0, claim(db, "u1", "d1", "claimed", now = 9_000L, staleBefore = 8_000L))
            // Owner mismatch never claims another owner's row.
            db.exec("UPDATE sms_notification_deliveries SET status='pending', updatedAtEpochMs=100 WHERE id='d1'")
            assertEquals(0, claim(db, "u2", "d1", "claimed", now = 2_000L, staleBefore = 1_500L))
        }
        dbFile.delete()
    }

    private data class ImportantRow(
        val analysisId: String,
        val sender: String?,
        val body: String?,
        val isDismissed: Int,
    )

    /**
     * Executes the exact DAO SQL behind the Important Messages screen (the same
     * constant the Flow/list queries use) against real SQLite, binding the named
     * parameters positionally.
     */
    private fun queryImportantMessages(db: Connection, userId: String, limit: Int): List<ImportantRow> {
        val sql = SMS_IMPORTANT_MESSAGES_SQL.replace(":userId", "?").replace(":limit", "?")
        db.prepareStatement(sql).use { ps ->
            ps.setString(1, userId)
            ps.setInt(2, limit)
            ps.executeQuery().use { rs ->
                val rows = mutableListOf<ImportantRow>()
                while (rs.next()) {
                    rows += ImportantRow(
                        analysisId = rs.getString("analysisId"),
                        sender = rs.getString("sender"),
                        body = rs.getString("body"),
                        isDismissed = rs.getInt("isDismissed"),
                    )
                }
                return rows
            }
        }
    }

    private fun claim(
        db: Connection,
        userId: String,
        deliveryId: String,
        claimedStatus: String,
        now: Long,
        staleBefore: Long,
    ): Int = executeNamedUpdate(
        db,
        SMS_CLAIM_NOTIFICATION_DELIVERY_SQL,
        mapOf(
            "claimedStatus" to claimedStatus,
            "now" to now,
            "userId" to userId,
            "deliveryId" to deliveryId,
            "staleBefore" to staleBefore,
        ),
    )

    private fun executeNamedUpdate(
        db: Connection,
        sql: String,
        params: Map<String, Any>,
    ): Int {
        val ordered = mutableListOf<String>()
        val jdbcSql = Regex(":([A-Za-z][A-Za-z0-9_]*)").replace(sql) { match ->
            ordered += match.groupValues[1]
            "?"
        }
        db.prepareStatement(jdbcSql).use { ps ->
            ordered.forEachIndexed { index, name ->
                val value = params[name] ?: error("Missing SQL parameter :$name")
                when (value) {
                    is Int -> ps.setInt(index + 1, value)
                    is Long -> ps.setLong(index + 1, value)
                    else -> ps.setString(index + 1, value.toString())
                }
            }
            return ps.executeUpdate()
        }
    }

    private fun seedLegacyDuplicates(db: Connection) {
        db.exec(
            "INSERT INTO sms_messages VALUES ('m1','u1','fp-1','sender','body',1,2,1,1,'processed',NULL,0,1)"
        )
        db.exec(
            "INSERT INTO sms_messages VALUES ('m2','u1','fp-2','sender2','body2',1,2,1,1,'processed',NULL,0,1)"
        )
        db.exec(
            "INSERT INTO sms_rules VALUES ('r1','u1','Rule','active',1,'{}',NULL,1,1,1)"
        )
        db.exec(
            "INSERT INTO sms_rule_executions VALUES ('e1','u1','r1','rec1',1,1,'matched',1.0,NULL,NULL)"
        )
        db.exec(
            "INSERT INTO sms_rule_executions VALUES ('e2','u1','r1','rec1',1,1,'matched',1.0,NULL,NULL)"
        )
        db.exec(
            "INSERT INTO sms_rule_executions VALUES ('e3','u2','r1','rec1',1,1,'matched',1.0,NULL,NULL)"
        )
        db.exec(
            "INSERT INTO sms_matches VALUES ('match-1','u1','r1','rec1','sender',1,'{}',1.0,'high',NULL,NULL)"
        )
        db.exec(
            "INSERT INTO sms_matches VALUES ('match-2','u1','r1','rec1','sender',1,'{}',1.0,'high',NULL,NULL)"
        )
        db.exec(
            "INSERT INTO sms_matches VALUES ('match-3','u2','r1','rec1','sender',1,'{}',1.0,'high',NULL,NULL)"
        )
        db.exec(
            "INSERT INTO sms_notification_deliveries VALUES ('d1','u1','match-1','c',1,'delivered',1,1)"
        )
        db.exec(
            "INSERT INTO sms_notification_deliveries VALUES ('d2','u1','match-1','c',2,'pending',1,1)"
        )
        db.exec(
            "INSERT INTO sms_notification_deliveries VALUES ('d3','u2','match-1','c',3,'delivered',1,1)"
        )
        db.exec(
            "INSERT INTO sms_pending_proposals VALUES ('p1','u1','match-1','r1','sum','{}','pending',1,NULL)"
        )
        db.exec(
            "INSERT INTO sms_feedback VALUES ('f1','u1','match-1','r1','useful',NULL,1)"
        )
    }

    private fun expectUniqueViolation(db: Connection, block: () -> Unit) {
        try {
            block()
            fail("Expected UNIQUE constraint violation")
        } catch (expected: SQLException) {
            assertTrue(
                "Expected unique constraint failure, got: ${expected.message}",
                expected.message.orEmpty().contains("UNIQUE", ignoreCase = true),
            )
        }
    }

    private fun createFromSchema(db: Connection, schema: JSONObject) {
        val entities = schema.getJSONObject("database").getJSONArray("entities")
        val tables = mutableListOf<String>()
        val indices = mutableListOf<String>()
        for (i in 0 until entities.length()) {
            val entity = entities.getJSONObject(i)
            val table = entity.getString("tableName")
            tables += expand(entity.getString("createSql"), table)
            val idx = entity.optJSONArray("indices") ?: continue
            for (j in 0 until idx.length()) {
                val index = idx.getJSONObject(j)
                indices += expand(index.getString("createSql"), table)
            }
        }
        tables.forEach { db.exec(it) }
        indices.forEach { db.exec(it) }
    }

    private fun expand(sql: String, table: String): String = sql.replace("\${TABLE_NAME}", table)

    private data class ColumnInfo(
        val name: String,
        val type: String,
        val notNull: Int,
        val defaultValue: String?,
        val primaryKey: Int,
    )

    private data class IndexInfo(val name: String, val unique: Boolean, val columns: List<String>)

    private data class TableInfo(val columns: List<ColumnInfo>, val indices: List<IndexInfo>)

    private fun snapshot(db: Connection): Map<String, TableInfo> {
        val tables = mutableListOf<String>()
        db.prepareStatement(
            "SELECT name FROM sqlite_master WHERE type='table' AND name NOT LIKE 'sqlite_%' ORDER BY name",
        ).use { ps ->
            ps.executeQuery().use { rs ->
                while (rs.next()) tables += rs.getString(1)
            }
        }
        return tables.associateWith { table ->
            val columns = mutableListOf<ColumnInfo>()
            db.prepareStatement("PRAGMA table_info(`$table`)").use { ps ->
                ps.executeQuery().use { rs ->
                    while (rs.next()) {
                        columns += ColumnInfo(
                            name = rs.getString("name"),
                            type = rs.getString("type"),
                            notNull = rs.getInt("notnull"),
                            defaultValue = rs.getString("dflt_value"),
                            primaryKey = rs.getInt("pk"),
                        )
                    }
                }
            }
            val indices = mutableListOf<IndexInfo>()
            db.prepareStatement("PRAGMA index_list(`$table`)").use { ps ->
                ps.executeQuery().use { rs ->
                    while (rs.next()) {
                        if (rs.getString("origin") != "c") continue // explicit SQL indices only
                        val name = rs.getString("name")
                        val unique = rs.getInt("unique") == 1
                        val cols = mutableListOf<String>()
                        db.prepareStatement("PRAGMA index_info(`$name`)").use { ips ->
                            ips.executeQuery().use { irs ->
                                while (irs.next()) cols += irs.getString("name")
                            }
                        }
                        indices += IndexInfo(name, unique, cols)
                    }
                }
            }
            TableInfo(columns, indices.sortedBy { it.name })
        }
    }

    private fun readSchema(file: File): JSONObject {
        assertTrue("Schema file missing: ${file.absolutePath}", file.isFile)
        return JSONObject(file.readText())
    }

    private fun locateSchemaDir(): File {
        val candidates = listOf(
            File("schemas/app.hamsafar.android.core.database.HamsafarDatabase"),
            File("core/database/schemas/app.hamsafar.android.core.database.HamsafarDatabase"),
            File("android/core/database/schemas/app.hamsafar.android.core.database.HamsafarDatabase"),
        )
        return candidates.firstOrNull { File(it, "9.json").isFile }
            ?: error("Could not locate exported Room schema directory from ${File("").absolutePath}")
    }

    private fun Connection.exec(sql: String) {
        createStatement().use { it.execute(sql) }
    }

    private fun Connection.count(sql: String): Int =
        createStatement().use { st ->
            st.executeQuery(sql).use { rs ->
                assertNotNull(rs)
                rs.next()
                rs.getInt(1)
            }
        }
}
