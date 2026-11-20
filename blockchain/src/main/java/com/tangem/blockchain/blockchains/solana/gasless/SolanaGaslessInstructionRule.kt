package com.tangem.blockchain.blockchains.solana.gasless

import org.p2p.solanaj.programs.Program
import java.security.MessageDigest

/**
 * What a gasless rewrite does with a top-level instruction of [programId] whose data starts with [discriminator]
 * (an empty [discriminator] matches empty data only). The first matching rule wins.
 */
class SolanaGaslessInstructionRule(
    val programId: ByteArray,
    val discriminator: ByteArray,
    val effect: Effect,
) {

    sealed interface Effect {

        /**
         * The sponsor pays the rent of the account the instruction creates: the account at [payerSlot] becomes the
         * fee payer. Only when the wallet is that payer, the account at [ownerSlot] (when set) is the wallet, every

         * top-level instruction of the same transaction (its rent would go back to the user).
         *
         * [systemProgramSlot] / [tokenProgramSlot] — when set, the account there must be the System program / the SPL
         * Token program. The Associated Token program takes any token program: that program sizes the new account, so
         * the sponsor would fund whatever it asks for, and then owns the account and its lamports. The gasless service
         * funds no Token-2022 account.
         *
         * [accountCount] — when set, the instruction must have exactly that many accounts: the gasless service
         * rejects a sponsored instruction with extra ones, though the program itself ignores them.
         *
         * [maxPerTransaction] — how many instructions with this effect one transaction may have sponsored; the ones
         * after that leave the wallet paying, as the gasless service rejects a transaction that asks for more.
         */
        data class SponsoredRent(
            val payerSlot: Int,
            val createdAccountSlot: Int,
            val ownerSlot: Int? = null,
            val systemProgramSlot: Int? = null,
            val tokenProgramSlot: Int? = null,
            val accountCount: Int? = null,
            val maxPerTransaction: Int? = null,
        ) : Effect

        /** The instruction must never be sponsored: the whole gasless rewrite fails. */
        data object ExcludedFromGasless : Effect
    }

    internal fun matches(programId: ByteArray, data: ByteArray): Boolean {
        if (!programId.contentEquals(this.programId)) return false
        if (discriminator.isEmpty()) return data.isEmpty()
        return data.size >= discriminator.size && data.copyOfRange(0, discriminator.size).contentEquals(discriminator)
    }

    override fun equals(other: Any?): Boolean = other is SolanaGaslessInstructionRule &&
        programId.contentEquals(other.programId) &&
        discriminator.contentEquals(other.discriminator) &&
        effect == other.effect

    override fun hashCode(): Int {
        var result = programId.contentHashCode()
        result = HASH_MULTIPLIER * result + discriminator.contentHashCode()
        return HASH_MULTIPLIER * result + effect.hashCode()
    }

    override fun toString(): String = "SolanaGaslessInstructionRule(effect=$effect)"

    companion object {

        private const val HASH_MULTIPLIER = 31
        private const val ANCHOR_DISCRIMINATOR_LENGTH = 8

        private val ATA_CREATE_LEGACY = byteArrayOf()
        private val ATA_CREATE = byteArrayOf(0)
        private val ATA_CREATE_IDEMPOTENT = byteArrayOf(1)

        /**
         * Associated Token `Create` accounts: [payer, associated account, owner, mint, system program, token program].
         * The owner can be any wallet: a swap output or a transfer recipient that has no account for the token yet.
         */
        private val ATA_SPONSORED_RENT = Effect.SponsoredRent(
            payerSlot = 0,
            createdAccountSlot = 1,
            systemProgramSlot = 4,
            tokenProgramSlot = 5,
            accountCount = 6,
            maxPerTransaction = 1,
        )

        /**
         * The sponsor pays for the Associated Token accounts the transaction creates. `RecoverNested` is left out: it
         * has no payer, the wallet signs it as the owner of the nested account and receives its lamports.
         */
        val ASSOCIATED_TOKEN_ACCOUNT: List<SolanaGaslessInstructionRule> =
            listOf(ATA_CREATE_LEGACY, ATA_CREATE, ATA_CREATE_IDEMPOTENT).map { data ->
                SolanaGaslessInstructionRule(
                    programId = Program.Id.splAssociatedTokenAccount.toByteArray(),
                    discriminator = data,
                    effect = ATA_SPONSORED_RENT,
                )
            }

        /** A rule for the Anchor instruction [instructionName]: its discriminator is `sha256("global:<name>")[..8]`. */
        fun anchor(programId: ByteArray, instructionName: String, effect: Effect) = SolanaGaslessInstructionRule(
            programId = programId,
            discriminator = MessageDigest.getInstance("SHA-256")
                .digest("global:$instructionName".toByteArray())
                .copyOf(ANCHOR_DISCRIMINATOR_LENGTH),
            effect = effect,
        )
    }
}