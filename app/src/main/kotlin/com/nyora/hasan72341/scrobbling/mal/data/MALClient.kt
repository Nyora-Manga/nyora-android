package com.nyora.hasan72341.scrobbling.mal.data

import com.nyora.hasan72341.mihon.parsers.util.json.getStringOrNull
import com.nyora.hasan72341.mihon.parsers.util.json.mapJSONNotNull
import com.nyora.hasan72341.mihon.parsers.util.parseJson
import com.nyora.hasan72341.scrobbling.NyoraTrackerContract.Mal
import com.nyora.hasan72341.scrobbling.common.domain.model.ScrobblerManga
import com.nyora.hasan72341.scrobbling.common.domain.model.ScrobblerMangaInfo
import com.nyora.hasan72341.scrobbling.common.domain.model.ScrobblerService
import com.nyora.hasan72341.scrobbling.common.domain.model.ScrobblerUser
import com.nyora.hasan72341.sync.NyoraTrackingStatus
import com.nyora.hasan72341.tachiyomi.network.await
import okhttp3.FormBody
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject

/**
 * MyAnimeList v2 over the wire: the generated [NyoraTrackerContract] endpoints, fields and update
 * method, and their response parsing. Holds no Android state, so it runs under plain JVM unit tests;
 * the caller's [OkHttpClient] adds the token.
 */
class MALClient(private val okHttp: OkHttpClient) {

	/** A list status as MAL returns it, with re-reading folded into [status] as [STATUS_REREADING]. */
	class ListStatus(val status: String, val chaptersRead: Int, val comments: String, val score: Double)

	suspend fun me(): ScrobblerUser {
		val json = get((Mal.API_URL + Mal.ME_PATH).toHttpUrl())
		return ScrobblerUser(
			id = json.getLong("id"),
			nickname = json.getString("name"),
			avatar = json.getStringOrNull("picture"),
			service = ScrobblerService.MAL,
		)
	}

	suspend fun search(query: String, offset: Int): List<ScrobblerManga> {
		val url = (Mal.API_URL + Mal.SEARCH_PATH).toHttpUrl().newBuilder()
			.addQueryParameter("offset", offset.toString())
			.addQueryParameter("nsfw", "true")
			.addQueryParameter("q", Mal.searchQuery(query))
			.build()
		val response = get(url)
		check(response.has("data")) { "Invalid response: \"$response\"" }
		return response.getJSONArray("data").mapJSONNotNull { manga(it.getJSONObject("node"), query) }
	}

	suspend fun manga(id: Long): ScrobblerMangaInfo {
		val url = (Mal.API_URL + Mal.mangaPath(id)).toHttpUrl().newBuilder()
			.addQueryParameter("fields", Mal.MANGA_FIELDS)
			.build()
		val json = get(url)
		return ScrobblerMangaInfo(
			id = json.getLong("id"),
			name = json.getString("title"),
			cover = json.getJSONObject("main_picture").getString("large"),
			url = Mal.webMangaUrl(json.getLong("id")),
			descriptionHtml = json.getString("synopsis"),
		)
	}

	/**
	 * Create or update the list status of manga [id] with the contract's method. [status] is a
	 * stored status ([STATUS_REREADING] or a MAL status); only non-null fields are sent.
	 */
	suspend fun updateListStatus(
		id: Long,
		status: String? = null,
		chaptersRead: Int? = null,
		score: Int? = null,
		comments: String? = null,
	): ListStatus {
		val body = FormBody.Builder()
		if (status != null) {
			val (wire, rereading) = wireStatus(status)
			body.add("status", wire)
			body.add(Mal.IS_REREADING, rereading.toString())
		}
		if (chaptersRead != null) body.add("num_chapters_read", chaptersRead.toString())
		if (score != null) body.add("score", score.toString())
		if (comments != null) body.add("comments", comments)
		val request = Request.Builder()
			.url(Mal.API_URL + Mal.listStatusPath(id))
			.method(Mal.UPDATE_LIST_STATUS_METHOD, body.build())
			.build()
		val json = okHttp.newCall(request).await().parseJson()
		return ListStatus(
			status = storedStatus(json.getString("status"), json.optBoolean(Mal.IS_REREADING, false)),
			chaptersRead = json.getInt("num_chapters_read"),
			comments = json.getString("comments"),
			score = json.getDouble("score"),
		)
	}

	private suspend fun get(url: okhttp3.HttpUrl): JSONObject =
		okHttp.newCall(Request.Builder().url(url).get().build()).await().parseJson()

	private fun manga(node: JSONObject, sourceTitle: String): ScrobblerManga {
		val title = node.getString("title")
		return ScrobblerManga(
			id = node.getLong("id"),
			name = title,
			altName = null,
			cover = node.optJSONObject("main_picture")?.getStringOrNull("large"),
			url = Mal.webMangaUrl(node.getLong("id")),
			isBestMatch = title.equals(sourceTitle, ignoreCase = true),
		)
	}

	companion object {

		/**
		 * MAL has no re-reading status: it is "reading" with is_rereading set. The local scrobbling
		 * row stores this value for it, the same as the sync contract's re-reading status.
		 */
		val STATUS_REREADING: String = NyoraTrackingStatus.RE_READING.sync

		/** The status a scrobbling row stores for each app status. */
		fun storedStatus(status: NyoraTrackingStatus): String = if (status.malRereading) STATUS_REREADING else status.mal

		/** The stored status for a MAL status and its is_rereading flag. */
		fun storedStatus(wire: String, rereading: Boolean): String =
			NyoraTrackingStatus.fromMal(wire, rereading)?.let(::storedStatus) ?: wire

		/** The MAL status and is_rereading flag to send for a stored status. */
		fun wireStatus(stored: String): Pair<String, Boolean> =
			if (stored == STATUS_REREADING) NyoraTrackingStatus.RE_READING.mal to true else stored to false
	}
}
