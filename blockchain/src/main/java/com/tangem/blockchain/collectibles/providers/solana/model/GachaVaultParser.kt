package com.tangem.blockchain.collectibles.providers.solana.model

import com.tangem.blockchain.collectibles.models.CollectiblesVault
import com.tangem.blockchain.collectibles.providers.solana.GachaVaultProgram
import java.nio.ByteBuffer
import java.nio.ByteOrder
import org.p2p.solanaj.core.PublicKey

/**
 * Decodes the borsh body of a `Vault` account. Every field is fixed-width:
 *
 * ```
 *   8 owner(32)  40 session_key(32)  72 per_spin_cap(u64)  80 daily_cap(u64)  88 spent_today(u64)
 *  96 day_index(i64)  104 bump(u8)  105 _reserved(32)
 * ```
 *
 * Same caveats as [GachaConfigParser]: valid only for [GachaVaultProgram.programId], size is a minimum.
 */
internal object GachaVaultParser {

    private val discriminator = GachaVaultProgram.discriminator(211, 8, 232, 43, 2, 152, 117, 119)

    private const val DISCRIMINATOR_SIZE = 8
    private const val PUBKEY_SIZE = 32
    private const val ACCOUNT_SIZE = 137

    /** Returns null when [data] is not a `Vault` account of this program. */
    fun parse(address: PublicKey, data: ByteArray): CollectiblesVault? {
        if (data.size < ACCOUNT_SIZE) return null
        if (!data.copyOfRange(0, DISCRIMINATOR_SIZE).contentEquals(discriminator)) return null

        val buffer = ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN)
        buffer.position(DISCRIMINATOR_SIZE)

        return CollectiblesVault(
            address = address.toBase58(),
            owner = buffer.readPubkey(),
            sessionKey = buffer.readPubkey(),
            perSpinCap = buffer.long,
            dailyCap = buffer.long,
            spentToday = buffer.long,
            dayIndex = buffer.long,
        )
    }

    private fun ByteBuffer.readPubkey(): String {
        val bytes = ByteArray(PUBKEY_SIZE)
        get(bytes)
        return PublicKey(bytes).toBase58()
    }
}