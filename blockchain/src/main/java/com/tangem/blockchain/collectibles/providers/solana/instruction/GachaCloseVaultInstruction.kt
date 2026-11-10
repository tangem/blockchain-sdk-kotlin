package com.tangem.blockchain.collectibles.providers.solana.instruction

import com.tangem.blockchain.collectibles.providers.solana.GachaVaultProgram
import org.p2p.solanaj.core.AccountMeta
import org.p2p.solanaj.core.PublicKey
import org.p2p.solanaj.core.TransactionInstruction
import org.p2p.solanaj.programs.Program

/**
 * `close_vault()` — closes the vault and returns its rent to `owner`.
 */
internal object GachaCloseVaultInstruction {

    @Suppress("MagicNumber")
    private val DISCRIMINATOR = GachaVaultProgram.discriminator(141, 103, 17, 126, 72, 75, 29, 29)

    /**
     * The program checks nothing about what the vault still owns: closing it first leaves token accounts and their

     * responsibility.
     */
    fun create(programId: PublicKey, vault: PublicKey, owner: PublicKey): TransactionInstruction {
        val keys = listOf(
            AccountMeta(vault, /* isSigner = */ false, /* isWritable = */ true),
            AccountMeta(owner, /* isSigner = */ true, /* isWritable = */ true),
        )

        return Program.createTransactionInstruction(
            programId,
            keys,
            encodeCloseVaultInstructionData(),
        )
    }

    /** No arguments, so the discriminator is the whole payload. Copied so callers cannot mutate the shared array. */
    private fun encodeCloseVaultInstructionData(): ByteArray = DISCRIMINATOR.copyOf()
}