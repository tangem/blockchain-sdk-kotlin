package com.tangem.blockchain.collectibles.providers.solana.model

import com.tangem.blockchain.collectibles.providers.solana.GachaVaultProgram
import org.p2p.solanaj.core.PublicKey
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Decodes the borsh body of the program's `Config` account. Every field is fixed-width:
 *
 * ```
 *   8 admin(32)  40 usdc_mint(32)  72 gacha_usdc_account(32)  104 fee_usdc_account(32)
 * 136 min_fee_bps(u16)  138 max_fee_bps(u16)  140 paused(bool)  141 bump(u8)  142 _reserved(32)
 * ```
 *
 * The discriminator is shared with older releases whose layout differs, so the layout is only valid together with
 * [GachaVaultProgram.programId]. Size is a minimum: a compatible upgrade may append fields.
 */
internal object GachaConfigParser {

    private val discriminator = GachaVaultProgram.discriminator(155, 12, 170, 224, 30, 250, 204, 130)

    private const val DISCRIMINATOR_SIZE = 8
    private const val PUBKEY_SIZE = 32
    private const val ACCOUNT_SIZE = 174
    private const val BYTE_MASK = 0xFF
    private const val U16_MASK = 0xFFFF

    /** Returns null when [data] is not a `Config` account of this program. */
    fun parse(data: ByteArray): GachaConfig? {
        if (data.size < ACCOUNT_SIZE) return null
        if (!data.copyOfRange(0, DISCRIMINATOR_SIZE).contentEquals(discriminator)) return null

        val buffer = ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN)
        buffer.position(DISCRIMINATOR_SIZE)

        return GachaConfig(
            admin = buffer.readPubkey(),
            usdcMint = buffer.readPubkey(),
            gachaUsdcAccount = buffer.readPubkey(),
            feeUsdcAccount = buffer.readPubkey(),
            minFeeBps = buffer.short.toInt() and U16_MASK,
            maxFeeBps = buffer.short.toInt() and U16_MASK,
            isPaused = buffer.readBoolean(),
            bump = buffer.get().toInt() and BYTE_MASK,
        )
    }

    private fun ByteBuffer.readPubkey(): String {
        val bytes = ByteArray(PUBKEY_SIZE)
        get(bytes)
        return PublicKey(bytes).toBase58()
    }

    /** Borsh writes `0x00` or `0x01`; anything else is treated as set, so a corrupt `paused` fails closed. */
    private fun ByteBuffer.readBoolean(): Boolean = get().toInt() != 0
}