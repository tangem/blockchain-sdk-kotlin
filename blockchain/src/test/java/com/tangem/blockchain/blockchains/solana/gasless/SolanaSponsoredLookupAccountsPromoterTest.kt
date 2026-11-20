package com.tangem.blockchain.blockchains.solana.gasless

import com.google.common.truth.Truth.assertThat
import com.tangem.blockchain.blockchains.solana.SolanaTransactionHelper
import com.tangem.blockchain.blockchains.solana.solanaj.program.SolanaTokenProgram
import com.tangem.blockchain.common.BlockchainSdkError
import com.tangem.blockchain.extensions.Result
import org.junit.Test
import org.p2p.solanaj.programs.Program
import org.p2p.solanaj.utils.ShortvecEncoding

internal class SolanaSponsoredLookupAccountsPromoterTest {

    private val wallet = ByteArray(32) { 0x11 }
    private val ata = ByteArray(32) { 0x12 }
    private val systemProgram = ByteArray(32)
    private val ataProgram = Program.Id.splAssociatedTokenAccount.toByteArray()
    private val tokenProgram = SolanaTokenProgram.ID.TOKEN.value.toByteArray()
    private val mint = ByteArray(32) { 0x13 }
    private val loadedWritable = ByteArray(32) { 0x14 }
    private val feePayer = ByteArray(32) { 0x33 }
    private val blockhash = ByteArray(32) { 0x44 }
    private val tableKey = ByteArray(32) { 0x55 }

    // Static keys: wallet, ata (writable), system program, ATA program (readonly). The table holds
    // [mint, token program, a writable account]; the tx loads the last one writable and the first two readonly,
    // so account indexes go 4 = loaded writable, 5 = mint, 6 = token program.
    private val staticKeys = listOf(wallet, ata, systemProgram, ataProgram)
    private val table = SolanaSponsoredLookupAccountsPromoter.LookupTable(
        key = tableKey,
        addresses = listOf(mint, tokenProgram, loadedWritable),
    )
    private val lookups = listOf(Lookup(tableKey, writable = listOf(2), readonly = listOf(0, 1)))

    private val promoter = SolanaSponsoredLookupAccountsPromoter(
        rules = SolanaGaslessInstructionRule.ASSOCIATED_TOKEN_ACCOUNT,
        walletPublicKey = wallet,
    )

    @Test
    fun `GIVEN ATA paid by the wallet with programs in a table WHEN promote THEN they become readonly static keys`() {
        val tx = tx(
            staticKeys = staticKeys,
            readonlyUnsigned = 2,
            instructions = listOf(createAta(mint = 5, tokenProgram = 6), Instruction(2, listOf(0, 4), byteArrayOf(9))),
            lookups = lookups,
        )

        val promoted = promoter.promote(tx, listOf(table))

        val expected = tx(
            staticKeys = staticKeys + listOf(mint, tokenProgram),
            readonlyUnsigned = 4,
            instructions = listOf(createAta(mint = 4, tokenProgram = 5), Instruction(2, listOf(0, 6), byteArrayOf(9))),
            lookups = listOf(Lookup(tableKey, writable = listOf(2), readonly = emptyList())),
        )
        assertThat(promoted).isEqualTo(expected)
        assertThat(promoter.referencedLookupTables(tx).map { it.toList() }).containsExactly(tableKey.toList())
    }

    @Test
    fun `GIVEN writable table account in a sponsored ATA WHEN promote THEN it joins the writable static keys`() {
        val tx = tx(
            staticKeys = staticKeys,
            readonlyUnsigned = 2,
            instructions = listOf(createAta(ata = 4, mint = 5, tokenProgram = 6)),
            lookups = lookups,
        )

        val promoted = promoter.promote(tx, listOf(table))

        val expected = tx(
            staticKeys = listOf(wallet, ata, loadedWritable, systemProgram, ataProgram, mint, tokenProgram),
            readonlyUnsigned = 4,
            instructions = listOf(
                Instruction(4, listOf(0, 2, 0, 5, 3, 6), byteArrayOf(1)),
            ),
            lookups = emptyList(),
            isVersioned = true,
        )
        assertThat(promoted).isEqualTo(expected)
    }

    @Test
    fun `GIVEN ATA paid by another account WHEN promote THEN transaction unchanged`() {
        val tx = tx(
            staticKeys = staticKeys,
            readonlyUnsigned = 2,
            instructions = listOf(createAta(payer = 1, mint = 5, tokenProgram = 6)),
            lookups = lookups,
        )

        assertThat(promoter.referencedLookupTables(tx)).isEmpty()
        assertThat(promoter.promote(tx, emptyList())).isEqualTo(tx)
    }

    @Test
    fun `GIVEN legacy transaction WHEN promote THEN transaction unchanged`() {
        val tx = tx(
            staticKeys = staticKeys + listOf(mint, tokenProgram),
            readonlyUnsigned = 4,
            instructions = listOf(createAta(mint = 4, tokenProgram = 5)),
            lookups = emptyList(),
            isVersioned = false,
        )

        assertThat(promoter.referencedLookupTables(tx)).isEmpty()
        assertThat(promoter.promote(tx, emptyList())).isEqualTo(tx)
    }

    @Test
    fun `GIVEN table not loaded WHEN promote THEN lookup account not found`() {
        val tx = tx(
            staticKeys = staticKeys,
            readonlyUnsigned = 2,
            instructions = listOf(createAta(mint = 5, tokenProgram = 6)),
            lookups = lookups,
        )

        val error = runCatching { promoter.promote(tx, emptyList()) }.exceptionOrNull()

        assertThat(error).isEqualTo(BlockchainSdkError.Solana.GaslessLookupAccountNotFound)
    }

    @Test
    fun `GIVEN promoted ATA WHEN fee payer prepended and rules applied THEN sponsor pays its rent`() {
        val tx = tx(
            staticKeys = staticKeys,
            readonlyUnsigned = 2,
            instructions = listOf(createAta(mint = 5, tokenProgram = 6)),
            lookups = lookups,
        )
        val promoted = promoter.promote(tx, listOf(table))

        val withFeePayer =
            (SolanaTransactionHelper.prependFeePayer(promoted, feePayer, blockhash) as Result.Success).data
        val result = SolanaTransactionHelper.applyGaslessInstructionRules(
            transaction = withFeePayer,
            walletPublicKey = wallet,
            rules = SolanaGaslessInstructionRule.ASSOCIATED_TOKEN_ACCOUNT,
        )

        val expected = tx(
            staticKeys = listOf(feePayer) + staticKeys + listOf(mint, tokenProgram),
            requiredSignatures = 2,
            readonlyUnsigned = 4,
            instructions = listOf(Instruction(4, listOf(0, 2, 1, 5, 3, 6), byteArrayOf(1))),
            lookups = listOf(Lookup(tableKey, writable = listOf(2), readonly = emptyList())),
            blockhash = blockhash,
        )
        assertThat((result as Result.Success).data).isEqualTo(expected)
    }

    private fun createAta(payer: Int = 0, ata: Int = 1, mint: Int, tokenProgram: Int) =
        Instruction(program = 3, accounts = listOf(payer, ata, 0, mint, 2, tokenProgram), data = byteArrayOf(1))

    private fun tx(
        staticKeys: List<ByteArray>,
        readonlyUnsigned: Int,
        instructions: List<Instruction>,
        lookups: List<Lookup>,
        requiredSignatures: Int = 1,
        isVersioned: Boolean = lookups.isNotEmpty(),
        blockhash: ByteArray = ByteArray(32) { 0x66 },
    ): ByteArray {
        val prefix = if (isVersioned) byteArrayOf(0x80.toByte()) else byteArrayOf()
        val header = byteArrayOf(requiredSignatures.toByte(), 0, readonlyUnsigned.toByte())
        val compiled = instructions.fold(shortVec(instructions.size)) { acc, ix ->
            acc + byteArrayOf(ix.program.toByte()) +
                shortVec(ix.accounts.size) + ByteArray(ix.accounts.size) { ix.accounts[it].toByte() } +
                shortVec(ix.data.size) + ix.data
        }
        val compiledLookups = if (isVersioned) {
            lookups.fold(shortVec(lookups.size)) { acc, lookup ->
                acc + lookup.tableKey +
                    shortVec(lookup.writable.size) + ByteArray(lookup.writable.size) { lookup.writable[it].toByte() } +
                    shortVec(lookup.readonly.size) + ByteArray(lookup.readonly.size) { lookup.readonly[it].toByte() }
            }
        } else {
            byteArrayOf()
        }
        val message = prefix + header + shortVec(staticKeys.size) + staticKeys.reduce { acc, key -> acc + key } +
            blockhash + compiled + compiledLookups
        return shortVec(requiredSignatures) + ByteArray(requiredSignatures * 64) + message
    }

    private fun shortVec(value: Int): ByteArray = ShortvecEncoding.encodeLength(value)

    private class Instruction(val program: Int, val accounts: List<Int>, val data: ByteArray)

    private class Lookup(val tableKey: ByteArray, val writable: List<Int>, val readonly: List<Int>)
}