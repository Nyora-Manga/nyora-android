package com.nyora.hasan72341.scrobbling

import com.nyora.hasan72341.BuildConfig
import com.nyora.hasan72341.R
import com.nyora.hasan72341.scrobbling.anilist.data.AniListOAuthConfig
import com.nyora.hasan72341.scrobbling.anilist.data.AniListSignInUnavailableException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.lang.reflect.Modifier

/**
 * The AniList OAuth client secret comes from build configuration, never from a committed resource,
 * and a build without it reports AniList sign-in as unavailable instead of sending an empty secret.
 */
class AniListSecretConfigTest {

	private fun formFields(config: AniListOAuthConfig): Map<String, String> {
		val body = config.tokenRequestBody(code = "the-code", redirectUri = "nyora://anilist-auth")
		return (0 until body.size).associate { body.name(it) to body.value(it) }
	}

	@Test
	fun `secret is a BuildConfig field, not a string resource`() {
		val field = BuildConfig::class.java.getField("ANILIST_CLIENT_SECRET")
		assertTrue(Modifier.isStatic(field.modifiers))
		assertEquals(String::class.java, field.type)
		assertNotNull(field.get(null))
		assertFalse(
			"anilist_clientSecret must not be a committed string resource",
			R.string::class.java.fields.any { it.name == "anilist_clientSecret" },
		)
		// The public client id stays a resource.
		assertTrue(R.string::class.java.fields.any { it.name == "anilist_clientId" })
	}

	@Test
	fun `configured secret is sent in the code exchange`() {
		val config = AniListOAuthConfig(clientId = "46413", clientSecret = "  from-config  ")
		assertTrue(config.isSignInAvailable)
		assertEquals(
			mapOf(
				"client_id" to "46413",
				"client_secret" to "from-config",
				"grant_type" to "authorization_code",
				"redirect_uri" to "nyora://anilist-auth",
				"code" to "the-code",
			),
			formFields(config),
		)
	}

	@Test
	fun `missing or blank secret makes sign-in unavailable without building a request`() {
		for (secret in listOf(null, "", "   ")) {
			val config = AniListOAuthConfig(clientId = "46413", clientSecret = secret)
			assertFalse("secret=${secret?.length}", config.isSignInAvailable)
			try {
				formFields(config)
				fail("expected AniListSignInUnavailableException")
			} catch (_: AniListSignInUnavailableException) {
			}
		}
	}

	@Test
	fun `toString never contains the secret`() {
		val config = AniListOAuthConfig(clientId = "46413", clientSecret = "do-not-print")
		assertFalse(config.toString().contains("do-not-print"))
	}
}
