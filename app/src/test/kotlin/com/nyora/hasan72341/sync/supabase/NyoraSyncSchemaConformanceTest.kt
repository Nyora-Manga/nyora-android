package com.nyora.hasan72341.sync.supabase

import com.nyora.hasan72341.scrobbling.common.domain.model.ScrobblingStatus
import com.nyora.hasan72341.sync.NyoraSyncSchema
import com.nyora.hasan72341.sync.NyoraTrackingStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Android's sync rows against the generated sync contract (NyoraSyncSchema.kt, from
 * nyora-engine/sync/nyora-sync.schema.json). Rows are built with JSONObject.put, so this reads the
 * client source: every key it puts must be a server column or a request field, and every table it
 * names must exist. The server silently drops unknown columns, so a typo loses data with no error.
 */
class NyoraSyncSchemaConformanceTest {
	private val source = listOf("src/main", "app/src/main")
		.map { File(it, "kotlin/com/nyora/hasan72341/sync/supabase/SupabaseSync.kt") }
		.first { it.exists() }
		.readText()

	@Test
	fun everyPutKeyIsAServerColumnOrRequestField() {
		val columns = NyoraSyncSchema.TABLES.flatMap { it.columns }.toSet() + "user_id"
		val request = setOf("action", "table", "rows", "since", "columns")
		val keys = Regex("""put\("([a-z_]+)"""").findAll(source).map { it.groupValues[1] }.toSet()
		val unknown = keys - columns - request
		assertTrue("SupabaseSync puts keys the server drops: $unknown", unknown.isEmpty())
	}

	@Test
	fun everyTableNamedIsInTheContract() {
		val tables = Regex(""""(nyora_[a-z_]+)""").findAll(source).map { it.groupValues[1] }.toSet()
		val unknown = tables - NyoraSyncSchema.TABLES.map { it.name }.toSet()
		assertTrue("SupabaseSync names tables the server does not have: $unknown", unknown.isEmpty())
	}

	@Test
	fun trackingStatusesAreTheContractsStatuses() {
		assertEquals(NyoraTrackingStatus.entries.map { it.name }, ScrobblingStatus.entries.map { it.name })
	}

	@Test
	fun malReReadingIsReadingWithIsRereading() {
		assertEquals(NyoraTrackingStatus.READING, NyoraTrackingStatus.fromMal("reading"))
		assertEquals(NyoraTrackingStatus.RE_READING, NyoraTrackingStatus.fromMal("reading", rereading = true))
		assertEquals("REPEATING", NyoraTrackingStatus.RE_READING.anilist)
	}
}
