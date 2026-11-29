package com.nyora.hasan72341.scrobbling.anilist.data

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import okhttp3.FormBody
import okhttp3.OkHttpClient
import okhttp3.Request
import com.nyora.hasan72341.R
import com.nyora.hasan72341.core.db.MangaDatabase
import com.nyora.hasan72341.tachiyomi.network.await
import com.nyora.hasan72341.mihon.parsers.util.json.getStringOrNull
import com.nyora.hasan72341.mihon.parsers.util.parseJson
import com.nyora.hasan72341.mihon.parsers.util.toIntUp
import com.nyora.hasan72341.scrobbling.NyoraTrackerContract.AniList
import com.nyora.hasan72341.scrobbling.common.data.ScrobblerRepository
import com.nyora.hasan72341.scrobbling.common.data.ScrobblerStorage
import com.nyora.hasan72341.scrobbling.common.data.ScrobblingEntity
import com.nyora.hasan72341.scrobbling.common.domain.model.ScrobblerManga
import com.nyora.hasan72341.scrobbling.common.domain.model.ScrobblerMangaInfo
import com.nyora.hasan72341.scrobbling.common.domain.model.ScrobblerService
import com.nyora.hasan72341.scrobbling.common.domain.model.ScrobblerType
import com.nyora.hasan72341.scrobbling.common.domain.model.ScrobblerUser
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.roundToInt

private const val REDIRECT_URI = "nyora://anilist-auth"
private const val MANGA_PAGE_SIZE = 10
private const val KEY_SCORE_FORMAT = "score_format"

@Singleton
class AniListRepository @Inject constructor(
	@ApplicationContext context: Context,
	@ScrobblerType(ScrobblerService.ANILIST) private val okHttp: OkHttpClient,
	@ScrobblerType(ScrobblerService.ANILIST) private val storage: ScrobblerStorage,
	private val db: MangaDatabase,
) : ScrobblerRepository {

	private val clientId = context.getString(R.string.anilist_clientId)
	private val clientSecret = context.getString(R.string.anilist_clientSecret)
	private val client = AniListClient(okHttp)

	override val oauthUrl: String
		get() = "${AniList.OAUTH_AUTHORIZE_URL}?client_id=$clientId&" +
			"redirect_uri=${REDIRECT_URI}&response_type=code"

	override val isAuthorized: Boolean
		get() = storage.accessToken != null

	override suspend fun authorize(code: String?) {
		// AniList's registered client (46413) is a confidential authorization-code
		// app: it issues a client secret and rejects the implicit grant with
		// "unsupported_grant_type". Exchange the `code` from the redirect for a
		// token. A null code (silent refresh) can't be honoured here, so the user
		// re-authenticates.
		val authCode = requireNotNull(code) {
			"AniList sign-in returned no authorization code; sign in again"
		}
		val body = FormBody.Builder()
			.add("client_id", clientId)
			.add("client_secret", clientSecret)
			.add("grant_type", "authorization_code")
			.add("redirect_uri", REDIRECT_URI)
			.add("code", authCode)
			.build()
		val request = Request.Builder()
			.post(body)
			.url(AniList.OAUTH_TOKEN_URL)
		val response = okHttp.newCall(request.build()).await().parseJson()
		storage.accessToken = response.getString("access_token")
		storage.refreshToken = response.getStringOrNull("refresh_token")
	}

	override suspend fun loadUser(): ScrobblerUser {
		val (user, scoreFormat) = client.viewer()
		storage[KEY_SCORE_FORMAT] = scoreFormat
		return user.also { storage.user = it }
	}

	override val cachedUser: ScrobblerUser?
		get() {
			return storage.user
		}

	override suspend fun unregister(mangaId: String) {
		return db.getScrobblingDao().delete(ScrobblerService.ANILIST.id, mangaId)
	}

	override fun logout() {
		storage.clear()
	}

	override suspend fun findManga(query: String, offset: Int): List<ScrobblerManga> {
		val page = (offset / MANGA_PAGE_SIZE.toFloat()).toIntUp() + 1
		return client.search(query, page, MANGA_PAGE_SIZE)
	}

	override suspend fun createRate(mangaId: String, scrobblerMangaId: Long) {
		saveRate(client.saveEntry(mediaId = scrobblerMangaId), mangaId)
	}

	override suspend fun updateRate(rateId: Int, mangaId: String, chapter: Int) {
		saveRate(client.saveEntry(id = rateId, progress = chapter), mangaId)
	}

	override suspend fun updateRate(rateId: Int, mangaId: String, rating: Float, status: String?, comment: String?) {
		val entry = client.saveEntry(id = rateId, scoreRaw = (rating * 100f).roundToInt(), status = status, notes = comment)
		saveRate(entry, mangaId)
	}

	override suspend fun getMangaInfo(id: Long): ScrobblerMangaInfo = client.media(id)

	private suspend fun saveRate(entry: AniListClient.Entry, mangaId: String) {
		val scoreFormat = ScoreFormat.of(storage[KEY_SCORE_FORMAT])
		val entity = ScrobblingEntity(
			scrobbler = ScrobblerService.ANILIST.id,
			id = entry.id,
			mangaId = mangaId,
			targetId = entry.mediaId,
			status = entry.status,
			chapter = entry.progress,
			comment = entry.notes,
			rating = scoreFormat.normalize(entry.userScore),
		)
		db.getScrobblingDao().upsert(entity)
	}
}
