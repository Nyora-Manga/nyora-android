package com.nyora.hasan72341.scrobbling.anilist.data

import okhttp3.FormBody

/**
 * AniList's OAuth client credentials. The client id is public and lives in constants.xml; the
 * client secret is injected at build time (BuildConfig.ANILIST_CLIENT_SECRET, from the
 * NYORA_ANILIST_CLIENT_SECRET env var or a gitignored properties file) and is never committed.
 *
 * Without a secret, sign-in is unavailable: the token exchange is refused before any request is
 * sent, so an empty secret never reaches AniList. Accounts already signed in keep working, since
 * every API call after the exchange uses only the stored access token.
 */
class AniListOAuthConfig(
	val clientId: String,
	clientSecret: String?,
) {

	private val clientSecret: String? = clientSecret?.trim()?.takeIf { it.isNotEmpty() }

	val isSignInAvailable: Boolean
		get() = clientSecret != null

	/** The form body of the authorization-code exchange, or an [AniListSignInUnavailableException]. */
	fun tokenRequestBody(code: String, redirectUri: String): FormBody {
		val secret = clientSecret ?: throw AniListSignInUnavailableException()
		return FormBody.Builder()
			.add("client_id", clientId)
			.add("client_secret", secret)
			.add("grant_type", "authorization_code")
			.add("redirect_uri", redirectUri)
			.add("code", code)
			.build()
	}

	override fun toString(): String = "AniListOAuthConfig(clientId=$clientId, isSignInAvailable=$isSignInAvailable)"
}

class AniListSignInUnavailableException :
	IllegalStateException("AniList sign-in is unavailable in this build")
