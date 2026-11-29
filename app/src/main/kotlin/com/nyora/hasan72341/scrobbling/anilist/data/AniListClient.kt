package com.nyora.hasan72341.scrobbling.anilist.data

import com.nyora.hasan72341.mihon.parsers.InternalParsersApi
import com.nyora.hasan72341.mihon.parsers.exception.GraphQLException
import com.nyora.hasan72341.mihon.parsers.util.json.getStringOrNull
import com.nyora.hasan72341.mihon.parsers.util.json.mapJSON
import com.nyora.hasan72341.mihon.parsers.util.parseJson
import com.nyora.hasan72341.scrobbling.NyoraTrackerContract.AniList
import com.nyora.hasan72341.scrobbling.common.domain.model.ScrobblerManga
import com.nyora.hasan72341.scrobbling.common.domain.model.ScrobblerMangaInfo
import com.nyora.hasan72341.scrobbling.common.domain.model.ScrobblerService
import com.nyora.hasan72341.scrobbling.common.domain.model.ScrobblerUser
import com.nyora.hasan72341.tachiyomi.network.await
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject

/**
 * AniList over the wire: sends the generated [NyoraTrackerContract] documents and parses their
 * responses. Holds no Android state, so it runs under plain JVM unit tests; the caller's
 * [OkHttpClient] adds the token.
 */
class AniListClient(private val okHttp: OkHttpClient) {

	/** A list entry as SaveMediaListEntry returns it, with the score in the viewer's own format. */
	class Entry(
		val id: Int,
		val mediaId: Long,
		val status: String,
		val progress: Int,
		val notes: String?,
		val userScore: Float,
	)

	/** The signed-in user and their score format. */
	suspend fun viewer(): Pair<ScrobblerUser, String> {
		val jo = request(AniList.VIEWER).getJSONObject(AniList.VIEWER.root)
		val user = ScrobblerUser(
			id = jo.getLong("id"),
			nickname = jo.getString("name"),
			avatar = jo.getJSONObject("avatar").getStringOrNull("medium"),
			service = ScrobblerService.ANILIST,
		)
		return user to jo.getJSONObject("mediaListOptions").getString("scoreFormat")
	}

	suspend fun search(query: String, page: Int, perPage: Int): List<ScrobblerManga> {
		val data = request(
			AniList.SEARCH,
			AniList.SEARCH.variables("search" to query, "page" to page, "perPage" to perPage, "sort" to listOf("SEARCH_MATCH")),
		).getJSONObject(AniList.SEARCH.root).getJSONArray("media")
		return data.mapJSON { manga(it, query) }
	}

	suspend fun media(id: Long): ScrobblerMangaInfo {
		val json = request(AniList.MEDIA, AniList.MEDIA.variables("id" to id)).getJSONObject(AniList.MEDIA.root)
		return ScrobblerMangaInfo(
			id = json.getLong("id"),
			name = json.getJSONObject("title").getString("userPreferred"),
			cover = json.getJSONObject("coverImage").getString("large"),
			url = json.getString("siteUrl"),
			descriptionHtml = json.getString("description"),
		)
	}

	/** Create or update a list entry; every null argument is left unchanged. */
	suspend fun saveEntry(
		id: Int? = null,
		mediaId: Long? = null,
		progress: Int? = null,
		status: String? = null,
		scoreRaw: Int? = null,
		notes: String? = null,
	): Entry {
		val variables = AniList.SAVE_ENTRY.variables(
			"id" to id, "mediaId" to mediaId, "progress" to progress,
			"status" to status, "scoreRaw" to scoreRaw, "notes" to notes,
		)
		val json = request(AniList.SAVE_ENTRY, variables).getJSONObject(AniList.SAVE_ENTRY.root)
		return Entry(
			id = json.getInt("id"),
			mediaId = json.getLong("mediaId"),
			status = json.getString("status"),
			progress = json.getInt("progress"),
			notes = json.getStringOrNull("notes"),
			userScore = json.getDouble("userScore").toFloat(),
		)
	}

	private fun manga(json: JSONObject, sourceTitle: String): ScrobblerManga {
		val title = json.getJSONObject("title")
		return ScrobblerManga(
			id = json.getLong("id"),
			name = title.getString("userPreferred"),
			altName = title.getStringOrNull("native"),
			cover = json.getJSONObject("coverImage").getString("medium"),
			url = json.getString("siteUrl"),
			isBestMatch = title.keys().asSequence().any { key ->
				title.getStringOrNull(key)?.equals(sourceTitle, ignoreCase = true) == true
			},
		)
	}

	/** POSTs one operation and returns its `data`, throwing on any GraphQL error. */
	@OptIn(InternalParsersApi::class)
	private suspend fun request(operation: AniList.Operation, variables: Map<String, Any> = emptyMap()): JSONObject {
		val body = JSONObject()
			.put("query", operation.document)
			.put("variables", JSONObject().apply { for ((k, v) in variables) put(k, if (v is List<*>) JSONArray(v) else v) })
		val request = Request.Builder()
			.post(body.toString().toRequestBody("application/json; charset=utf-8".toMediaType()))
			.url(AniList.GRAPHQL_URL)
		val json = okHttp.newCall(request.build()).await().parseJson()
		json.optJSONArray("errors")?.let {
			if (it.length() != 0) {
				throw GraphQLException(it)
			}
		}
		return json.getJSONObject("data")
	}
}
