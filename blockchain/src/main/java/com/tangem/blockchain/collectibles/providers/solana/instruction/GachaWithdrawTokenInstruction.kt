package com.tangem.blockchain.collectibles.providers.solana.instruction

import com.tangem.blockchain.blockchains.solana.borsh.BorshWriter
import com.tangem.blockchain.blockchains.solana.solanaj.program.SolanaTokenProgram
import com.tangem.blockchain.collectibles.providers.solana.GachaVaultProgram
import org.p2p.solanaj.core.AccountMeta
import org.p2p.solanaj.core.PublicKey
import org.p2p.solanaj.core.TransactionInstruction
import org.p2p.solanaj.programs.Program

/**
 * `withdraw_token(amount: u64)` — moves USDC from the vault's token account to any token account of the same mint.
 * Does not read `Config` or the pause flag, so it works on a paused vault too.
 */
internal object GachaWithdrawTokenInstruction {

    @Suppress("MagicNumber")
    private val DISCRIMINATOR = GachaVaultProgram.discriminator(136, 235, 181, 5, 101, 109, 57, 81)

    /** Accounts in IDL order with the IDL flags; the vault PDA signs the inner transfer, so it is not a signer here. */
    @Suppress("LongParameterList")
    fun create(
        programId: PublicKey,
        vault: PublicKey,
        owner: PublicKey,
        source: PublicKey,
        mint: PublicKey,
        destination: PublicKey,
        amount: Long,
    ): TransactionInstruction {
        val keys = listOf(
            AccountMeta(vault, /* isSigner = */ false, /* isWritable = */ false),
            AccountMeta(owner, /* isSigner = */ true, /* isWritable = */ false),
            AccountMeta(source, /* isSigner = */ false, /* isWritable = */ true),
            AccountMeta(mint, /* isSigner = */ false, /* isWritable = */ false),
            AccountMeta(destination, /* isSigner = */ false, /* isWritable = */ true),
            AccountMeta(SolanaTokenProgram.ID.TOKEN.value, /* isSigner = */ false, /* isWritable = */ false),
        )

        return Program.createTransactionInstruction(
            programId,
            keys,
            DISCRIMINATOR + BorshWriter().u64(amount).toByteArray(),
        )
    }
}