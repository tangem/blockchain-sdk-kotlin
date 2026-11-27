package com.tangem.blockchain.blockchains.solana

import com.google.common.truth.Truth.assertThat
import com.tangem.blockchain.blockchains.solana.gasless.SolanaGaslessInstructionRule
import com.tangem.blockchain.blockchains.solana.gasless.SolanaGaslessInstructionRule.Effect
import com.tangem.blockchain.common.BlockchainSdkError
import com.tangem.blockchain.extensions.Result
import org.bitcoinj.core.Base58
import org.junit.Test

internal class SolanaTransactionHelperGaslessRulesTest {

    private val feePayer = ByteArray(32) { 0xAA.toByte() }
    private val user = ByteArray(32) { 0x11 }
    private val ata = ByteArray(32) { 0x12 }
    private val other = ByteArray(32) { 0x13 }
    private val systemProgram = ByteArray(32)
    private val tokenProgram = Base58.decode("TokenkegQfeZyiNwAJbNbGKPFXCWuBvf9Ss623VQ5DA")
    private val ataProgram = Base58.decode("ATokenGPvbdGVxr1b2hvZbsiqW5xWH25efTNsLJA8knL")
    private val token2022Program = Base58.decode("TokenzQdBNbLqP5VEhdkAS6EPFLC1PHnBqCXEpPxuEb")
    private val mint = ByteArray(32) { 0x14 }
    private val oldBlockhash = ByteArray(32) { 0x33 }
    private val newBlockhash = ByteArray(32) { 0x44 }
    private val lookupTable = ByteArray(32) { 0x55 }
    private val vault = ByteArray(32) { 0x15 }
    private val vaultProgram = ByteArray(32) { 0x16 }
    private val initVaultDiscriminator = byteArrayOf(7, 7, 7, 7, 7, 7, 7, 7)
    private val buybackDiscriminator = byteArrayOf(8, 8, 8, 8, 8, 8, 8, 8)

    /** `init_vault` accounts: [vault, owner, payer, system program]. */
    private val initVaultRule = SolanaGaslessInstructionRule(
        programId = vaultProgram,
        discriminator = initVaultDiscriminator,
        effect = Effect.SponsoredRent(
            payerSlot = 2,
            createdAccountSlot = 0,
            ownerSlot = 1,
        ),
    )
    private val buybackRule = SolanaGaslessInstructionRule(
        programId = vaultProgram,
        discriminator = buybackDiscriminator,
        effect = Effect.ExcludedFromGasless,
    )

    /** Static keys before the fee payer is prepended; their indexes after the rewrite are listed below. */
    private val keys =
        listOf(user, ata, other, systemProgram, tokenProgram, ataProgram, token2022Program, mint, vault, vaultProgram)

    @Test
    fun `GIVEN Create, CreateIdempotent or empty-data ATA ix WHEN applyGaslessInstructionRules THEN payer becomes 0`() {
        listOf(byteArrayOf(0), byteArrayOf(1), byteArrayOf()).forEach { data ->
            val tx = sponsoredTx(listOf(createAta(payer = USER, data = data)))

            val result = applyAtaRules(tx, user)

            val expected = expectedTx(listOf(createAta(payer = FEE_PAYER, data = data)))
            assertThat((result as Result.Success).data).isEqualTo(expected)
        }
    }

    @Test
    fun `GIVEN two eligible ATA ixs WHEN applyGaslessInstructionRules THEN only the first is sponsored`() {
        val tx = sponsoredTx(listOf(createAta(payer = USER), createAta(payer = USER, data = byteArrayOf(0))))

        val result = applyAtaRules(tx, user)

        val expected = expectedTx(listOf(createAta(payer = FEE_PAYER), createAta(payer = USER, data = byteArrayOf(0))))
        assertThat((result as Result.Success).data).isEqualTo(expected)
    }

    @Test
    fun `GIVEN v0 tx with lookup table WHEN applyGaslessInstructionRules THEN payer becomes 0 and lookups kept`() {
        val lookups = byteArrayOf(1) + lookupTable + byteArrayOf(1, 5) + byteArrayOf(1, 0)
        val tx = sponsoredTx(listOf(createAta(payer = USER)), lookups = lookups)

        val result = applyAtaRules(tx, user)

        val expected = expectedTx(listOf(createAta(payer = FEE_PAYER)), lookups = lookups)
        assertThat((result as Result.Success).data).isEqualTo(expected)
    }

    @Test
    fun `GIVEN ATA owned by another account WHEN applyGaslessInstructionRules THEN payer becomes 0`() {
        // Arrange
        val tx = sponsoredTx(listOf(createAta(payer = USER, owner = OTHER)))

        // Act
        val result = applyAtaRules(tx, user)

        // Assert
        val expected = expectedTx(listOf(createAta(payer = FEE_PAYER, owner = OTHER)))
        assertThat((result as Result.Success).data).isEqualTo(expected)
    }

    @Test
    fun `GIVEN ATA paid by another account WHEN applyGaslessInstructionRules THEN unchanged`() {
        val tx = sponsoredTx(listOf(createAta(payer = OTHER)))

        val result = applyAtaRules(tx, user)

        assertThat((result as Result.Success).data).isEqualTo(tx)
    }

    @Test
    fun `GIVEN ATA of a Token-2022 mint WHEN applyGaslessInstructionRules THEN unchanged`() {
        val tx = sponsoredTx(listOf(createAta(payer = USER, tokenProgram = TOKEN_2022_PROGRAM)))

        val result = applyAtaRules(tx, user)

        assertThat((result as Result.Success).data).isEqualTo(tx)
    }

    @Test
    fun `GIVEN Token-2022 ATA before an SPL Token ATA WHEN applyGaslessInstructionRules THEN the SPL one is sponsored`() {
        val tx =
            sponsoredTx(listOf(createAta(payer = USER, tokenProgram = TOKEN_2022_PROGRAM), createAta(payer = USER)))

        val result = applyAtaRules(tx, user)

        val expected = expectedTx(
            listOf(createAta(payer = USER, tokenProgram = TOKEN_2022_PROGRAM), createAta(payer = FEE_PAYER)),
        )
        assertThat((result as Result.Success).data).isEqualTo(expected)
    }

    @Test
    fun `GIVEN ATA with an unknown token program WHEN applyGaslessInstructionRules THEN unchanged`() {
        val tx = sponsoredTx(listOf(createAta(payer = USER, tokenProgram = OTHER)))

        val result = applyAtaRules(tx, user)

        assertThat((result as Result.Success).data).isEqualTo(tx)
    }

    @Test
    fun `GIVEN ATA with the token program from a lookup table WHEN applyGaslessInstructionRules THEN unchanged`() {
        val lookups = byteArrayOf(1) + lookupTable + byteArrayOf(0) + byteArrayOf(1, 0)
        val tx = sponsoredTx(listOf(createAta(payer = USER, tokenProgram = FIRST_LOADED)), lookups = lookups)

        val result = applyAtaRules(tx, user)

        assertThat((result as Result.Success).data).isEqualTo(tx)
    }

    @Test
    fun `GIVEN ATA without the token program account WHEN applyGaslessInstructionRules THEN unchanged`() {
        val ata = createAta(payer = USER)
        val tx = sponsoredTx(listOf(Instruction(ata.program, ata.accounts.copyOf(newSize = 5), ata.data)))

        val result = applyAtaRules(tx, user)

        assertThat((result as Result.Success).data).isEqualTo(tx)
    }

    @Test
    fun `GIVEN ATA with a non-System account in the system program slot WHEN applyGaslessInstructionRules THEN unchanged`() {
        val tx = sponsoredTx(listOf(createAta(payer = USER, systemProgram = OTHER)))

        val result = applyAtaRules(tx, user)

        assertThat((result as Result.Success).data).isEqualTo(tx)
    }

    @Test
    fun `GIVEN ATA closed by SPL Token CloseAccount WHEN applyGaslessInstructionRules THEN unchanged`() {
        val tx = sponsoredTx(listOf(createAta(payer = USER), closeAccount(TOKEN_PROGRAM, account = ATA)))

        val result = applyAtaRules(tx, user)

        assertThat((result as Result.Success).data).isEqualTo(tx)
    }

    @Test
    fun `GIVEN ATA closed by Token-2022 CloseAccount WHEN applyGaslessInstructionRules THEN unchanged`() {
        val tx = sponsoredTx(listOf(createAta(payer = USER), closeAccount(TOKEN_2022_PROGRAM, account = ATA)))

        val result = applyAtaRules(tx, user)

        assertThat((result as Result.Success).data).isEqualTo(tx)
    }

    @Test
    fun `GIVEN SPL Token Batch referencing the ATA WHEN applyGaslessInstructionRules THEN unchanged`() {
        val batch = Instruction(TOKEN_PROGRAM, intArrayOf(OTHER, ATA, USER), byteArrayOf(255.toByte(), 1, 9))
        val tx = sponsoredTx(listOf(createAta(payer = USER), batch))

        val result = applyAtaRules(tx, user)

        assertThat((result as Result.Success).data).isEqualTo(tx)
    }

    @Test
    fun `GIVEN ATA owned by another ATA and recovered by RecoverNested WHEN applyGaslessInstructionRules THEN unchanged`() {
        // Arrange
        val recoverNested = Instruction(
            ATA_PROGRAM,
            intArrayOf(ATA, MINT, OTHER, OTHER, MINT, USER, TOKEN_PROGRAM),
            byteArrayOf(2),
        )
        val tx = sponsoredTx(listOf(createAta(payer = USER, owner = OTHER), recoverNested))

        // Act
        val result = applyAtaRules(tx, user)

        // Assert
        assertThat((result as Result.Success).data).isEqualTo(tx)
    }

    @Test
    fun `GIVEN CloseAccount with the ATA in a non-zero slot WHEN applyGaslessInstructionRules THEN unchanged`() {
        val close = Instruction(TOKEN_PROGRAM, intArrayOf(OTHER, ATA, USER), byteArrayOf(9))
        val tx = sponsoredTx(listOf(createAta(payer = USER), close))

        val result = applyAtaRules(tx, user)

        assertThat((result as Result.Success).data).isEqualTo(tx)
    }

    @Test
    fun `GIVEN CloseAccount of a different account WHEN applyGaslessInstructionRules THEN payer becomes 0`() {
        val tx = sponsoredTx(listOf(createAta(payer = USER), closeAccount(TOKEN_PROGRAM, account = OTHER)))

        val result = applyAtaRules(tx, user)

        val expected = expectedTx(listOf(createAta(payer = FEE_PAYER), closeAccount(TOKEN_PROGRAM, account = OTHER)))
        assertThat((result as Result.Success).data).isEqualTo(expected)
    }

    @Test
    fun `GIVEN owner from a lookup table WHEN applyGaslessInstructionRules THEN unchanged`() {
        val lookups = byteArrayOf(1) + lookupTable + byteArrayOf(1, 5) + byteArrayOf(0)
        val tx = sponsoredTx(listOf(createAta(payer = USER, owner = FIRST_LOADED)), lookups = lookups)

        val result = applyAtaRules(tx, user)

        assertThat((result as Result.Success).data).isEqualTo(tx)
    }

    @Test
    fun `GIVEN two ATA instructions, one eligible WHEN applyGaslessInstructionRules THEN only eligible one patched`() {
        val tx = sponsoredTx(listOf(createAta(payer = OTHER), createAta(payer = USER)))

        val result = applyAtaRules(tx, user)

        val expected = expectedTx(listOf(createAta(payer = OTHER), createAta(payer = FEE_PAYER)))
        assertThat((result as Result.Success).data).isEqualTo(expected)
    }

    @Test
    fun `GIVEN non-ATA program with Create-shaped instruction WHEN applyGaslessInstructionRules THEN unchanged`() {
        val tx = sponsoredTx(listOf(createAta(payer = USER, program = SYSTEM_PROGRAM, data = byteArrayOf(1))))

        val result = applyAtaRules(tx, user)

        assertThat((result as Result.Success).data).isEqualTo(tx)
    }

    @Test
    fun `GIVEN no ATA program among keys WHEN applyGaslessInstructionRules THEN returns identical bytes`() {
        val keysWithoutAta = keys.map { if (it.contentEquals(ataProgram)) ByteArray(32) { 0x66 } else it }
        val tx = sponsoredTx(listOf(createAta(payer = USER)), staticKeys = keysWithoutAta)

        val result = applyAtaRules(tx, user)

        assertThat((result as Result.Success).data).isEqualTo(tx)
    }

    @Test
    fun `GIVEN wallet not among keys WHEN applyGaslessInstructionRules THEN returns identical bytes`() {
        val tx = sponsoredTx(listOf(createAta(payer = USER)))

        val result = applyAtaRules(tx, ByteArray(32) { 0x77 })

        assertThat((result as Result.Success).data).isEqualTo(tx)
    }

    @Test
    fun `GIVEN malformed tx WHEN applyGaslessInstructionRules THEN failure`() {
        val tx = sponsoredTx(listOf(createAta(payer = USER)))

        val truncated = applyAtaRules(tx.copyOf(tx.size - 3), user)
        val empty = applyAtaRules(ByteArray(0), user)

        assertThat(truncated).isInstanceOf(Result.Failure::class.java)
        assertThat(empty).isInstanceOf(Result.Failure::class.java)
    }

    @Test
    fun `GIVEN v1 message WHEN applyGaslessInstructionRules THEN failure`() {
        val tx = sponsoredTx(listOf(createAta(payer = USER)))
        val messageStart = 1 + 2 * 64
        val v1 = tx.copyOf().also { it[messageStart] = 0x81.toByte() }

        val result = applyAtaRules(v1, user)

        assertThat(result).isInstanceOf(Result.Failure::class.java)
    }

    @Test
    fun `GIVEN ATA instruction without an owner slot WHEN applyGaslessInstructionRules THEN unchanged`() {
        val shortCreate = Instruction(ATA_PROGRAM, intArrayOf(USER, ATA), byteArrayOf(1))
        val tx = sponsoredTx(listOf(shortCreate))

        val result = applyAtaRules(tx, user)

        assertThat((result as Result.Success).data).isEqualTo(tx)
    }

    @Test
    fun `GIVEN ATA instruction with data 2 WHEN applyGaslessInstructionRules THEN unchanged`() {
        val tx = sponsoredTx(listOf(createAta(payer = USER, data = byteArrayOf(2))))

        val result = applyAtaRules(tx, user)

        assertThat((result as Result.Success).data).isEqualTo(tx)
    }

    @Test
    fun `GIVEN ATA closed by CloseAccount with longer data WHEN applyGaslessInstructionRules THEN unchanged`() {
        val longClose = Instruction(TOKEN_PROGRAM, intArrayOf(ATA, USER, USER), byteArrayOf(9, 0, 0))
        val tx = sponsoredTx(listOf(createAta(payer = USER), longClose))

        val result = applyAtaRules(tx, user)

        assertThat((result as Result.Success).data).isEqualTo(tx)
    }

    @Test
    fun `GIVEN ATA instruction with 7 accounts WHEN applyGaslessInstructionRules THEN unchanged`() {
        // Arrange
        val create = Instruction(
            ATA_PROGRAM,
            intArrayOf(USER, ATA, USER, MINT, SYSTEM_PROGRAM, TOKEN_PROGRAM, OTHER),
            byteArrayOf(1),
        )
        val tx = sponsoredTx(listOf(create))

        // Act
        val result = applyAtaRules(tx, user)

        // Assert
        assertThat((result as Result.Success).data).isEqualTo(tx)
    }

    @Test
    fun `GIVEN legacy tx with trailing bytes WHEN applyGaslessInstructionRules THEN failure`() {
        val tx = sponsoredTx(listOf(createAta(payer = USER))) + byteArrayOf(0x01, 0x02)

        val result = applyAtaRules(tx, user)

        assertThat(result).isInstanceOf(Result.Failure::class.java)
    }

    @Test
    fun `GIVEN v0 tx with trailing bytes after lookups WHEN applyGaslessInstructionRules THEN failure`() {
        val lookups = byteArrayOf(1) + lookupTable + byteArrayOf(1, 5) + byteArrayOf(1, 0)
        val tx = sponsoredTx(listOf(createAta(payer = USER)), lookups = lookups) + byteArrayOf(0x01)

        val result = applyAtaRules(tx, user)

        assertThat(result).isInstanceOf(Result.Failure::class.java)
    }

    @Test
    fun `GIVEN no rules WHEN applyGaslessInstructionRules THEN returns identical bytes`() {
        val tx = sponsoredTx(listOf(createAta(payer = USER)))

        val result = SolanaTransactionHelper.applyGaslessInstructionRules(tx, user, rules = emptyList())

        assertThat((result as Result.Success).data).isEqualTo(tx)
    }

    @Test
    fun `GIVEN init_vault and the vault's ATA WHEN applyGaslessInstructionRules THEN sponsor pays both`() {
        val tx = sponsoredTx(listOf(initVault(payer = USER), createAta(payer = USER, owner = VAULT)))

        val result = applyGaslessRules(tx)

        val expected = expectedTx(listOf(initVault(payer = FEE_PAYER), createAta(payer = FEE_PAYER, owner = VAULT)))
        assertThat((result as Result.Success).data).isEqualTo(expected)
    }

    @Test
    fun `GIVEN vault paid by another account WHEN applyGaslessInstructionRules THEN sponsor pays only its ATA`() {
        // Arrange
        val tx = sponsoredTx(listOf(initVault(payer = OTHER), createAta(payer = USER, owner = VAULT)))

        // Act
        val result = applyGaslessRules(tx)

        // Assert
        val expected = expectedTx(listOf(initVault(payer = OTHER), createAta(payer = FEE_PAYER, owner = VAULT)))
        assertThat((result as Result.Success).data).isEqualTo(expected)
    }

    @Test
    fun `GIVEN ATA of the vault before init_vault WHEN applyGaslessInstructionRules THEN sponsor pays both`() {
        // Arrange
        val tx = sponsoredTx(listOf(createAta(payer = USER, owner = VAULT), initVault(payer = USER)))

        // Act
        val result = applyGaslessRules(tx)

        // Assert
        val expected = expectedTx(listOf(createAta(payer = FEE_PAYER, owner = VAULT), initVault(payer = FEE_PAYER)))
        assertThat((result as Result.Success).data).isEqualTo(expected)
    }

    @Test
    fun `GIVEN ATA with the mint from a lookup table WHEN applyGaslessInstructionRules THEN unchanged`() {
        // Arrange
        val lookups = byteArrayOf(1) + lookupTable + byteArrayOf(0) + byteArrayOf(1, 0)
        val create = Instruction(
            ATA_PROGRAM,
            intArrayOf(USER, ATA, USER, FIRST_LOADED, SYSTEM_PROGRAM, TOKEN_PROGRAM),
            byteArrayOf(1),
        )
        val tx = sponsoredTx(listOf(create), lookups = lookups)

        // Act
        val result = applyAtaRules(tx, user)

        // Assert
        assertThat((result as Result.Success).data).isEqualTo(tx)
    }

    @Test
    fun `GIVEN init_vault owned by another account WHEN applyGaslessInstructionRules THEN unchanged`() {
        val tx = sponsoredTx(listOf(initVault(payer = USER, owner = OTHER)))

        val result = applyGaslessRules(tx)

        assertThat((result as Result.Success).data).isEqualTo(tx)
    }

    @Test
    fun `GIVEN an excluded instruction WHEN applyGaslessInstructionRules THEN fails`() {
        val buyback = Instruction(VAULT_PROGRAM, intArrayOf(VAULT, USER), buybackDiscriminator + byteArrayOf(1, 2))
        val tx = sponsoredTx(listOf(initVault(payer = USER), buyback))

        val result = applyGaslessRules(tx)

        assertThat((result as Result.Failure).error).isEqualTo(BlockchainSdkError.Solana.GaslessInstructionExcluded)
    }

    @Test
    fun `GIVEN data shorter than the discriminator WHEN applyGaslessInstructionRules THEN unchanged`() {
        val tx = sponsoredTx(listOf(initVault(payer = USER, data = initVaultDiscriminator.copyOf(4))))

        val result = applyGaslessRules(tx)

        assertThat((result as Result.Success).data).isEqualTo(tx)
    }

    private class Instruction(val program: Int, val accounts: IntArray, val data: ByteArray)

    /** Associated Token `Create`: [payer, associated account, owner, mint, system program, token program]. */
    private fun createAta(
        payer: Int,
        owner: Int = USER,
        program: Int = ATA_PROGRAM,
        data: ByteArray = byteArrayOf(1),
        systemProgram: Int = SYSTEM_PROGRAM,
        tokenProgram: Int = TOKEN_PROGRAM,
    ) = Instruction(program, intArrayOf(payer, ATA, owner, MINT, systemProgram, tokenProgram), data)

    private fun initVault(
        payer: Int,
        owner: Int = USER,
        data: ByteArray = initVaultDiscriminator + byteArrayOf(1, 2, 3),
    ) = Instruction(VAULT_PROGRAM, intArrayOf(VAULT, owner, payer, SYSTEM_PROGRAM), data)

    private fun applyAtaRules(tx: ByteArray, wallet: ByteArray) = SolanaTransactionHelper.applyGaslessInstructionRules(
        transaction = tx,
        walletPublicKey = wallet,
        rules = SolanaGaslessInstructionRule.ASSOCIATED_TOKEN_ACCOUNT,
    )

    private fun applyGaslessRules(tx: ByteArray) = SolanaTransactionHelper.applyGaslessInstructionRules(
        transaction = tx,
        walletPublicKey = user,
        rules = SolanaGaslessInstructionRule.ASSOCIATED_TOKEN_ACCOUNT + initVaultRule + buybackRule,
    )

    /** SPL Token `CloseAccount`: [account, destination, owner]. */
    private fun closeAccount(program: Int, account: Int) =
        Instruction(program, intArrayOf(account, USER, USER), byteArrayOf(9))

    /**
     * Builds an unsigned provider tx whose instructions use the pre-rewrite indexes (the given post-rewrite ones
     * minus one) and runs it through [SolanaTransactionHelper.prependFeePayer].
     */
    private fun sponsoredTx(
        instructions: List<Instruction>,
        lookups: ByteArray? = null,
        staticKeys: List<ByteArray> = keys,
    ): ByteArray {
        val unshifted = instructions.map { ix ->
            Instruction(ix.program - 1, IntArray(ix.accounts.size) { ix.accounts[it] - 1 }, ix.data)
        }
        val message = message(
            requiredSignatures = 1,
            staticKeys = staticKeys,
            blockhash = oldBlockhash,
            instructions = unshifted,
            lookups = lookups,
        )
        val tx = byteArrayOf(1) + ByteArray(64) + message
        return (SolanaTransactionHelper.prependFeePayer(tx, feePayer, newBlockhash) as Result.Success).data
    }

    private fun expectedTx(instructions: List<Instruction>, lookups: ByteArray? = null): ByteArray =
        byteArrayOf(2) + ByteArray(128) + message(
            requiredSignatures = 2,
            staticKeys = listOf(feePayer) + keys,
            blockhash = newBlockhash,
            instructions = instructions,
            lookups = lookups,
        )

    private fun message(
        requiredSignatures: Int,
        staticKeys: List<ByteArray>,
        blockhash: ByteArray,
        instructions: List<Instruction>,
        lookups: ByteArray?,
    ): ByteArray {
        val prefix = if (lookups != null) byteArrayOf(0x80.toByte()) else byteArrayOf()
        val header = byteArrayOf(requiredSignatures.toByte(), 0, READONLY_UNSIGNED.toByte())
        val compiled = instructions.fold(shortVec(instructions.size)) { acc, ix ->
            acc + byteArrayOf(ix.program.toByte()) +
                shortVec(ix.accounts.size) + ByteArray(ix.accounts.size) { ix.accounts[it].toByte() } +
                shortVec(ix.data.size) + ix.data
        }
        return prefix + header + shortVec(staticKeys.size) + staticKeys.reduce { acc, key -> acc + key } +
            blockhash + compiled + (lookups ?: byteArrayOf())
    }

    private fun shortVec(value: Int): ByteArray = org.p2p.solanaj.utils.ShortvecEncoding.encodeLength(value)

    private companion object {
        const val FEE_PAYER = 0
        const val USER = 1
        const val ATA = 2
        const val OTHER = 3
        const val SYSTEM_PROGRAM = 4
        const val TOKEN_PROGRAM = 5
        const val ATA_PROGRAM = 6
        const val TOKEN_2022_PROGRAM = 7
        const val MINT = 8
        const val VAULT = 9
        const val VAULT_PROGRAM = 10
        const val FIRST_LOADED = 11
        const val READONLY_UNSIGNED = 5
    }
}