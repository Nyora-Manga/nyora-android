package com.nyora.hasan72341.scrobbling.mal.domain

import com.nyora.hasan72341.core.db.MangaDatabase
import com.nyora.hasan72341.core.parser.MangaRepository
import com.nyora.hasan72341.scrobbling.common.domain.Scrobbler
import com.nyora.hasan72341.scrobbling.common.domain.model.ScrobblerService
import com.nyora.hasan72341.scrobbling.common.domain.model.ScrobblingStatus
import com.nyora.hasan72341.scrobbling.mal.data.MALClient
import com.nyora.hasan72341.scrobbling.mal.data.MALRepository
import com.nyora.hasan72341.sync.NyoraTrackingStatus
import javax.inject.Inject
import javax.inject.Singleton

private const val RATING_MAX = 10f

@Singleton
class MALScrobbler @Inject constructor(
	private val repository: MALRepository,
	db: MangaDatabase,
	mangaRepositoryFactory: MangaRepository.Factory,
) : Scrobbler(db, ScrobblerService.MAL, repository, mangaRepositoryFactory) {

	init {
		// MAL re-reading is "reading" plus is_rereading; MALClient stores and sends it.
		for (status in ScrobblingStatus.entries) statuses[status] = MALClient.storedStatus(NyoraTrackingStatus.valueOf(status.name))
	}

	override suspend fun updateScrobblingInfo(
		mangaId: String,
		rating: Float,
		status: ScrobblingStatus?,
		comment: String?,
	) {
		val entity = db.getScrobblingDao().find(scrobblerService.id, mangaId)
		requireNotNull(entity) { "Scrobbling info for manga $mangaId not found" }
		repository.updateRate(
			rateId = entity.id,
			mangaId = entity.mangaId,
			rating = rating * RATING_MAX,
			status = statuses[status],
			comment = comment,
		)
	}

}
