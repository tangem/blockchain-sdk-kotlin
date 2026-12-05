package com.tangem.blockchain.nft.providers.moralis.solana

import com.tangem.blockchain.common.logging.Logger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay

internal data class Page<T>(val items: List<T>, val nextCursor: String?)

/**
 * Reads a cursor-paginated endpoint to the end. A page may be shorter than the limit while the cursor is still
 * alive, so only the cursor ends the read. A failed page is requested once more with the same cursor after a pause,
 * which gives a rate limit time to reset; if it fails again the whole read fails: a partial list can't be told from a
 * complete one, and showing it as such would hide the user's NFTs. Retrying without a bound would never end on a
 * wallet the API can not serve, so both the retries and the page count are capped. A wallet past the page cap gets its
 * first pages only: failing it would leave the wallet without a list for good.
 */
internal class MoralisCursorPaginator(private val maxPages: Int = MAX_PAGES) {

    suspend fun <T> loadAll(fetchPage: suspend (cursor: String?) -> Page<T>): List<T> {
        val items = mutableListOf<T>()
        var cursor: String? = null

        repeat(maxPages) { _ ->
            val page = fetchWithRetry(cursor, fetchPage)
            items += page.items
            cursor = page.nextCursor?.takeIf { it.isNotEmpty() } ?: return items
        }

        Logger.logNetwork("MoralisCursorPaginator: stopped at $maxPages pages with ${items.size} items")
        return items
    }

    private suspend fun <T> fetchWithRetry(cursor: String?, fetchPage: suspend (cursor: String?) -> Page<T>): Page<T> {
        try {
            return fetchPage(cursor)
        } catch (e: CancellationException) {
            throw e
        } catch (@Suppress("TooGenericExceptionCaught") e: Exception) {
            Logger.logNetwork("MoralisCursorPaginator: page for cursor $cursor failed, retrying: $e")
        }
        delay(RETRY_DELAY_MS)
        return fetchPage(cursor)
    }

    private companion object {
        const val MAX_PAGES = 20
        const val RETRY_DELAY_MS = 1_000L
    }
}