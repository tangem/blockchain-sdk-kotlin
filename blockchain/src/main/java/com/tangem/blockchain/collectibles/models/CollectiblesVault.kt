package com.tangem.blockchain.collectibles.models

/**
 * Parsed on-chain state of a user's collectibles vault.
 *
 * @property owner      the card key that owns the vault and authorises every change to it
 * @property sessionKey the phone key allowed to pay for packs within the caps
 * @property dayIndex   UTC day the [spentToday] bucket belongs to, as `floor(unix_seconds / 86400)`. The bucket rolls
 * over lazily — only inside `purchase_pack` — so a stale [dayIndex] means the full [dailyCap] is available again.
 */
data class CollectiblesVault(
    val address: String,
    val owner: String,
    val sessionKey: String,
    val perSpinCap: Long,
    val dailyCap: Long,
    val spentToday: Long,
    val dayIndex: Long,
)