package org.koitharu.kotatsu.history.domain

import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.koitharu.kotatsu.core.util.ext.printStackTraceDebug
import org.koitharu.kotatsu.core.util.ext.processLifecycleScope
import org.koitharu.kotatsu.history.data.HistoryRepository
import org.koitharu.kotatsu.parsers.model.Manga
import org.koitharu.kotatsu.parsers.util.runCatchingCancellable
import org.koitharu.kotatsu.reader.ui.ReaderState
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Job
import kotlinx.coroutines.CompletableDeferred

@Singleton
class HistoryUpdateUseCase @Inject constructor(
	private val historyRepository: HistoryRepository,
) {

	private val pendingLock = Any()
	private val pending = HashMap<Long, CompletableDeferred<Unit>>()

	/** Read history only after any final save from the just-closed reader has completed. */
	suspend fun awaitPendingSave(mangaId: Long) {
		while (true) {
			val job = synchronized(pendingLock) {
			val previous = pending[manga.id]
			val committed = CompletableDeferred<Unit>()
			val next = processLifecycleScope.launch(Dispatchers.Default, CoroutineStart.LAZY) {
				previous?.await()
				runCatchingCancellable {
					withContext(NonCancellable) {
						historyRepository.addOrUpdate(
							manga = manga,
							chapterId = readerState.chapterId,
							page = readerState.page,
							scroll = readerState.scroll,
							percent = percent,
							force = false,
							onCommitted = { committed.complete(Unit) },
						)
					}
				}.onFailure { it.printStackTraceDebug() }
			}
			pending[manga.id] = committed
			fun finish() {
				committed.complete(Unit)
				synchronized(pendingLock) {
					if (pending[manga.id] === committed) pending.remove(manga.id)
				}
			}
			// A failed/cancelled write must never leave a new reader waiting forever.
			next.invokeOnCompletion { finish() }
			next
		}
		job.start()
		return job
	}
}
