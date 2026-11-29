package com.nyora.hasan72341.scrobbling

import com.nyora.hasan72341.scrobbling.NyoraTrackerContract.AniList
import com.nyora.hasan72341.scrobbling.NyoraTrackerContract.Mal
import com.nyora.hasan72341.scrobbling.anilist.data.AniListClient
import com.nyora.hasan72341.scrobbling.common.domain.model.ScrobblerManga
import com.nyora.hasan72341.scrobbling.common.domain.model.ScrobblerMangaInfo
import com.nyora.hasan72341.scrobbling.common.domain.model.ScrobblerService
import com.nyora.hasan72341.scrobbling.common.domain.model.ScrobblerUser
import com.nyora.hasan72341.scrobbling.common.domain.model.ScrobblingStatus
import com.nyora.hasan72341.scrobbling.mal.data.MALClient
import com.nyora.hasan72341.sync.NyoraTrackingStatus
import kotlinx.coroutines.test.runTest
import okhttp3.HttpUrl
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Android's AniList and MAL wire clients against the generated tracker contract
 * (NyoraTrackerContract.kt, from nyora-engine/sync/nyora-tracker.schema.json): each operation sends
 * exactly the contract's document or endpoint and parses a recorded response. No network.
 */
@Suppress("UNCHECKED_CAST")
class ScrobblerContractClientTest {

	private class Recorded(val method: String, val url: String, val body: String)

	/** Answers every call with the next canned body and records what was sent. */
	private class FakeHttp(vararg bodies: String) : Interceptor {
		val calls = mutableListOf<Recorded>()
		private val queue = ArrayDeque(bodies.toList())
		override fun intercept(chain: Interceptor.Chain): Response {
			val request = chain.request()
			val body = request.body?.let { b -> Buffer().also { b.writeTo(it) }.readUtf8() }.orEmpty()
			calls += Recorded(request.method, request.url.toString(), body)
			return Response.Builder().request(request).protocol(Protocol.HTTP_1_1).code(200).message("OK")
				.body(queue.removeFirst().toResponseBody("application/json".toMediaType())).build()
		}
		fun client(): OkHttpClient = OkHttpClient.Builder().addInterceptor(this).build()
	}

	private fun assertInfo(want: ScrobblerMangaInfo, got: ScrobblerMangaInfo) =
		assertEquals(listOf(want.id, want.name, want.cover, want.url, want.descriptionHtml), listOf(got.id, got.name, got.cover, got.url, got.descriptionHtml))

	private fun Recorded.query(): String = JSONObject(body).getString("query")
	private fun Recorded.variables(): Map<String, Any?> = plain(JSONObject(body).getJSONObject("variables")) as Map<String, Any?>

	/** JSONObject/JSONArray as plain maps and lists, so a whole variables object compares with assertEquals. */
	private fun plain(value: Any?): Any? = when (value) {
		is JSONObject -> value.keys().asSequence().associateWith { plain(value.get(it)) }
		is JSONArray -> (0 until value.length()).map { plain(value.get(it)) }
		JSONObject.NULL -> null
		else -> value
	}

	// ── AniList ─────────────────────────────────────────────────────────────

	@Test
	fun aniListViewer() = runTest {
		val http = FakeHttp("""{"data":{"Viewer":{"id":42,"name":"Fixture","avatar":{"medium":"https://s4.anilist.co/a.png"},"mediaListOptions":{"scoreFormat":"POINT_10"}}}}""")
		val (user, format) = AniListClient(http.client()).viewer()
		val call = http.calls.single()
		assertEquals("POST", call.method)
		assertEquals(AniList.GRAPHQL_URL, call.url.trimEnd('/'))
		assertEquals(AniList.VIEWER.document, call.query())
		assertEquals(emptyMap<String, Any?>(), call.variables())
		assertEquals(ScrobblerUser(42, "Fixture", "https://s4.anilist.co/a.png", ScrobblerService.ANILIST), user)
		assertEquals("POINT_10", format)
	}

	@Test
	fun aniListSearch() = runTest {
		val http = FakeHttp("""{"data":{"Page":{"media":[{"id":30013,"title":{"userPreferred":"One Piece","native":"ワンピース"},"description":"d","status":"RELEASING","format":"MANGA","coverImage":{"medium":"https://s4.anilist.co/c.jpg"},"siteUrl":"https://anilist.co/manga/30013","mediaListEntry":{"id":5}}]}}}""")
		val results = AniListClient(http.client()).search("ワンピース", page = 2, perPage = 10)
		val call = http.calls.single()
		assertEquals(AniList.SEARCH.document, call.query())
		assertEquals(mapOf("search" to "ワンピース", "page" to 2, "perPage" to 10, "sort" to listOf("SEARCH_MATCH")), call.variables())
		assertEquals(listOf(ScrobblerManga(30013, "One Piece", "ワンピース", "https://s4.anilist.co/c.jpg", "https://anilist.co/manga/30013", true)), results)
	}

	@Test
	fun aniListMedia() = runTest {
		val http = FakeHttp("""{"data":{"Media":{"id":30013,"title":{"userPreferred":"One Piece","native":null},"description":"<b>d</b>","status":"RELEASING","format":"MANGA","chapters":null,"volumes":null,"coverImage":{"medium":"m.jpg","large":"l.jpg"},"siteUrl":"https://anilist.co/manga/30013","mediaListEntry":null}}}""")
		val info = AniListClient(http.client()).media(30013)
		val call = http.calls.single()
		assertEquals(AniList.MEDIA.document, call.query())
		assertEquals(mapOf("id" to 30013), call.variables())
		assertInfo(ScrobblerMangaInfo(30013, "One Piece", "l.jpg", "https://anilist.co/manga/30013", "<b>d</b>"), info)
	}

	@Test
	fun aniListSaveByMediaIdThenById() = runTest {
		val entry = """{"data":{"SaveMediaListEntry":{"id":777,"mediaId":30013,"status":"REPEATING","score":85,"userScore":8.5,"progress":12,"progressVolumes":null,"notes":"n","startedAt":{"year":null,"month":null,"day":null},"completedAt":{"year":null,"month":null,"day":null}}}}"""
		val http = FakeHttp(entry, entry, entry)
		val client = AniListClient(http.client())
		client.saveEntry(mediaId = 30013)
		client.saveEntry(id = 777, progress = 12)
		val saved = client.saveEntry(id = 777, scoreRaw = 85, status = "REPEATING", notes = "n")
		for (call in http.calls) assertEquals(AniList.SAVE_ENTRY.document, call.query())
		assertEquals(mapOf("mediaId" to 30013), http.calls[0].variables())
		assertEquals(mapOf("id" to 777, "progress" to 12), http.calls[1].variables())
		assertEquals(mapOf("id" to 777, "status" to "REPEATING", "scoreRaw" to 85, "notes" to "n"), http.calls[2].variables())
		assertEquals(777, saved.id)
		assertEquals(30013L, saved.mediaId)
		assertEquals("REPEATING", saved.status)
		assertEquals(12, saved.progress)
		assertEquals("n", saved.notes)
		assertEquals(8.5f, saved.userScore)
	}

	@Test(expected = com.nyora.hasan72341.mihon.parsers.exception.GraphQLException::class)
	fun aniListErrorsThrow() = runTest {
		AniListClient(FakeHttp("""{"data":null,"errors":[{"message":"Invalid token","status":400}]}""").client()).viewer()
	}

	// ── MyAnimeList ─────────────────────────────────────────────────────────

	@Test
	fun malMe() = runTest {
		val http = FakeHttp("""{"id":9,"name":"fixture","picture":"https://cdn.myanimelist.net/p.jpg"}""")
		assertEquals(ScrobblerUser(9, "fixture", "https://cdn.myanimelist.net/p.jpg", ScrobblerService.MAL), MALClient(http.client()).me())
		assertEquals("GET", http.calls.single().method)
		assertEquals(Mal.API_URL + Mal.ME_PATH, http.calls.single().url)
	}

	@Test
	fun malSearchCapsTheQuery() = runTest {
		val http = FakeHttp("""{"data":[{"node":{"id":13,"title":"One Piece","main_picture":{"medium":"m.jpg","large":"l.jpg"}}}],"paging":{}}""")
		val long = "x".repeat(80)
		val results = MALClient(http.client()).search(long, offset = 20)
		val url = HttpUrl.Builder().scheme("https").host("api.myanimelist.net").addPathSegments("v2/manga")
			.addQueryParameter("offset", "20").addQueryParameter("nsfw", "true")
			.addQueryParameter("q", "x".repeat(Mal.SEARCH_QUERY_MAX_LENGTH)).build()
		assertEquals(url.toString(), http.calls.single().url)
		assertEquals(listOf(ScrobblerManga(13, "One Piece", null, "l.jpg", "https://myanimelist.net/manga/13", false)), results)
	}

	@Test
	fun malMangaUsesTheContractFields() = runTest {
		val http = FakeHttp("""{"id":13,"title":"One Piece","main_picture":{"medium":"m.jpg","large":"l.jpg"},"synopsis":"s","status":"currently_publishing","media_type":"manga","start_date":"1997-07-22","num_volumes":0,"num_chapters":0}""")
		val info = MALClient(http.client()).manga(13)
		val call = http.calls.single()
		assertEquals("${Mal.API_URL}${Mal.mangaPath(13)}?fields=${Mal.MANGA_FIELDS.replace(",", "%2C")}", call.url)
		assertInfo(ScrobblerMangaInfo(13, "One Piece", "l.jpg", "https://myanimelist.net/manga/13", "s"), info)
	}

	@Test
	fun malUpdatePatchesAndKeepsReReading() = runTest {
		val http = FakeHttp(
			"""{"status":"reading","is_rereading":true,"num_volumes_read":0,"num_chapters_read":41,"score":9,"updated_at":"2026-01-01T00:00:00+00:00","priority":0,"num_times_reread":0,"reread_value":0,"tags":[],"comments":"c"}""",
			"""{"status":"reading","is_rereading":false,"num_volumes_read":0,"num_chapters_read":42,"score":9,"updated_at":"2026-01-01T00:00:00+00:00","comments":""}""",
		)
		val client = MALClient(http.client())
		val reread = client.updateListStatus(13, status = MALClient.STATUS_REREADING, score = 9, comments = "c")
		val update = http.calls[0]
		assertEquals("PATCH", update.method)
		assertEquals(Mal.UPDATE_LIST_STATUS_METHOD, update.method)
		assertEquals(Mal.API_URL + Mal.listStatusPath(13), update.url)
		assertEquals("status=reading&is_rereading=true&score=9&comments=c", update.body)
		assertTrue(update.body.split('&').all { it.substringBefore('=') in Mal.UPDATE_LIST_STATUS_FORM })
		assertEquals(MALClient.STATUS_REREADING, reread.status)
		assertEquals(41, reread.chaptersRead)
		assertEquals("c", reread.comments)
		assertEquals(9.0, reread.score, 0.0)

		val progress = client.updateListStatus(13, chaptersRead = 42)
		assertEquals("num_chapters_read=42", http.calls[1].body)
		assertEquals("reading", progress.status)
	}

	@Test
	fun malReReadingMapsThroughTheSyncContract() {
		val stored = ScrobblingStatus.entries.associateWith { MALClient.storedStatus(NyoraTrackingStatus.valueOf(it.name)) }
		assertEquals("rereading", stored[ScrobblingStatus.RE_READING])
		assertEquals("reading", stored[ScrobblingStatus.READING])
		assertEquals(stored.size, stored.values.toSet().size)
		assertEquals("reading" to true, MALClient.wireStatus("rereading"))
		assertEquals("completed" to false, MALClient.wireStatus("completed"))
		assertEquals("rereading", MALClient.storedStatus("reading", rereading = true))
		assertEquals("on_hold", MALClient.storedStatus("on_hold", rereading = false))
		assertNull(NyoraTrackingStatus.fromMal("bogus"))
	}
}
