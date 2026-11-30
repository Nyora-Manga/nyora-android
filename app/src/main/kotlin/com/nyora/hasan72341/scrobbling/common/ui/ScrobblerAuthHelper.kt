package com.nyora.hasan72341.scrobbling.common.ui

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import androidx.core.net.toUri
import com.nyora.hasan72341.R
import com.nyora.hasan72341.scrobbling.common.domain.ScrobblerRepositoryMap
import com.nyora.hasan72341.scrobbling.common.domain.model.ScrobblerService
import com.nyora.hasan72341.scrobbling.common.domain.model.ScrobblerUser
import javax.inject.Inject

class ScrobblerAuthHelper @Inject constructor(
	private val repositoriesMap: ScrobblerRepositoryMap,
) {

	fun isAuthorized(scrobbler: ScrobblerService) = repositoriesMap[scrobbler].isAuthorized

	fun isSignInAvailable(scrobbler: ScrobblerService) = repositoriesMap[scrobbler].isSignInAvailable

	fun getCachedUser(scrobbler: ScrobblerService): ScrobblerUser? {
		return repositoriesMap[scrobbler].cachedUser
	}

	suspend fun getUser(scrobbler: ScrobblerService): ScrobblerUser {
		return repositoriesMap[scrobbler].loadUser()
	}

	@SuppressLint("UnsafeImplicitIntentLaunch")
	fun startAuth(context: Context, scrobbler: ScrobblerService) = runCatching {
		val repository = repositoriesMap[scrobbler]
		check(repository.isSignInAvailable) {
			context.getString(R.string.scrobbler_sign_in_unavailable, context.getString(scrobbler.titleResId))
		}
		val intent = Intent(Intent.ACTION_VIEW)
		intent.data = repository.oauthUrl.toUri()
		context.startActivity(intent)
	}
}
