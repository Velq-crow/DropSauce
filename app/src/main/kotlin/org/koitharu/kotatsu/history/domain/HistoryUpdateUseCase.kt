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

@Singleton
class HistoryUpdateUseCase @Inject constructor(
	private val historyRepository: HistoryRepository,
) {

	private val pendingLock = Any()
	private val pending = HashMap<Long, Job>()

	/** Read history only after any final save from the just-closed reader has completed. */
	suspend fun awaitPendingSave(mangaId: Long) {
		while (true) {
			val job = synchronized(pendingLock) { pending[mangaId] } ?: return
			job.join()
			synchronized(pendingLock) { if (pending[mangaId] === job) pending.remove(mangaId) }
		}
	}

	suspend operator fun invoke(manga: Manga, readerState: ReaderState, percent: Float) {
		historyRepository.addOrUpdate(
			manga = manga,
			chapterId = readerState.chapterId,
			page = readerState.page,
			scroll = readerState.scroll,
			percent = percent,
			force = false,
		)
	}

	fun invokeAsync(
		manga: Manga,
		readerState: ReaderState,
		percent: Float,
	): Job {
		val job = synchronized(pendingLock) {
			val previous = pending[manga.id]
			val next = processLifecycleScope.launch(Dispatchers.Default, CoroutineStart.LAZY) {
				previous?.join()
				runCatchingCancellable {
					withContext(NonCancellable) {
						invoke(manga, readerState, percent)
					}
				}.onFailure { it.printStackTraceDebug() }
			}
			pending[manga.id] = next
			next.invokeOnCompletion {
				synchronized(pendingLock) {
					if (pending[manga.id] === next) pending.remove(manga.id)
				}
			}
			next
		}
		job.start()
		return job
	}
}
