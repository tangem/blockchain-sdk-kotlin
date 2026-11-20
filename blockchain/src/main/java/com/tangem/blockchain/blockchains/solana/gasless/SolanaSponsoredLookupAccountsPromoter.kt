package com.tangem.blockchain.blockchains.solana.gasless

import com.tangem.blockchain.blockchains.solana.ShortVecReader
import com.tangem.blockchain.blockchains.solana.SolanaMessageFormat
import com.tangem.blockchain.common.BlockchainSdkError
import org.p2p.solanaj.utils.ShortvecEncoding
import java.io.ByteArrayOutputStream

/**
 * The gasless service accepts a sponsored instruction only when all its accounts are static keys, while aggregators
 * such as Jupiter load the mint or the token program of an ATA instruction from an address lookup table. This moves
 * the lookup accounts of every instruction a [SolanaGaslessInstructionRule.Effect.SponsoredRent] rule may sponsor
 * (the wallet is its payer) into the static keys, so the sponsor can pay for it and the rules can check its programs.
 *
 * Works on an unsigned provider transaction, before the fee payer is prepended. Every other account keeps its lookup.
 */
internal class SolanaSponsoredLookupAccountsPromoter(
    private val rules: List<SolanaGaslessInstructionRule>,
    private val walletPublicKey: ByteArray,
) {

    class LookupTable(val key: ByteArray, val addresses: List<ByteArray>)

    /** The keys of the lookup tables [promote] needs, in the order they first appear; empty when nothing moves. */
    fun referencedLookupTables(transaction: ByteArray): List<ByteArray> {
        val parts = TransactionParts.parse(transaction)
        return sponsoredLookupReferences(parts)
            .map { parts.lookups[it.table].tableKey }
            .distinctBy { it.toList() }
    }

    fun promote(transaction: ByteArray, lookupTables: List<LookupTable>): ByteArray {
        val parts = TransactionParts.parse(transaction)
        val references = sponsoredLookupReferences(parts)
        if (references.isEmpty()) return transaction

        val promoted = references.toSet()
        val (promotedWritable, promotedReadonly) = references.partition { it.isWritable }
        val staticCount = parts.accountKeys.size
        val writableEnd = staticCount - parts.numReadonlyUnsignedAccounts
        val numReadonlyUnsignedAccounts = parts.numReadonlyUnsignedAccounts + promotedReadonly.size
        require(numReadonlyUnsignedAccounts <= MAX_U8) { "Too many readonly accounts after promotion" }

        // Static keys go writable signers, readonly signers, writable non-signers, readonly non-signers
        val newStaticOrder = (0 until writableEnd).map { AccountReference.Static(it) } +
            promotedWritable +
            (writableEnd until staticCount).map { AccountReference.Static(it) } +
            promotedReadonly
        val oldOrder = parts.accountOrder()
        val newOrder = newStaticOrder + oldOrder.drop(staticCount).filterNot { it in promoted }
        require(newOrder.size <= MAX_U8 + 1) { "Too many accounts after promotion" }
        val newIndexes = newOrder.withIndex().associate { (index, reference) -> reference to index }
        val remap = { index: Int ->
            requireNotNull(oldOrder.getOrNull(index)?.let(newIndexes::get)) { "Account index $index is out of range" }
        }

        val keptLookups = parts.lookups.mapIndexed { table, lookup ->
            Lookup(
                tableKey = lookup.tableKey,
                writableIndexes = lookup.writableIndexes.filterIndexed { position, _ ->
                    AccountReference.Lookup(table = table, isWritable = true, position = position) !in promoted
                },
                readonlyIndexes = lookup.readonlyIndexes.filterIndexed { position, _ ->
                    AccountReference.Lookup(table = table, isWritable = false, position = position) !in promoted
                },
            )
        }.filter { it.writableIndexes.isNotEmpty() || it.readonlyIndexes.isNotEmpty() }

        return parts.copy(
            numReadonlyUnsignedAccounts = numReadonlyUnsignedAccounts,
            accountKeys = parts.accountKeys.subList(0, writableEnd) +
                promotedWritable.map { it.address(parts, lookupTables) } +
                parts.accountKeys.subList(writableEnd, staticCount) +
                promotedReadonly.map { it.address(parts, lookupTables) },
            instructions = parts.instructions.map { ix ->
                ix.copy(programIdIndex = remap(ix.programIdIndex), accountIndexes = ix.accountIndexes.map(remap))
            },
            lookups = keptLookups,
        ).serialize()
    }

    private fun sponsoredLookupReferences(parts: TransactionParts): List<AccountReference.Lookup> {
        val walletIndex = parts.accountKeys.indexOfFirst { it.contentEquals(walletPublicKey) }
        if (walletIndex < 0 || parts.lookups.isEmpty()) return emptyList()
        val order = parts.accountOrder()
        return parts.instructions.asSequence()
            .filter { it.isSponsorable(parts, walletIndex) }
            .flatMap { ix -> ix.accountIndexes.filter { it >= parts.accountKeys.size } }
            .map { index -> requireNotNull(order.getOrNull(index)) { "Account index $index is out of range" } }
            .filterIsInstance<AccountReference.Lookup>()
            .distinct()
            .toList()
    }

    private fun Instruction.isSponsorable(parts: TransactionParts, walletIndex: Int): Boolean {
        val programId = parts.accountKeys.getOrNull(programIdIndex) ?: return false
        val effect = rules.firstOrNull { it.matches(programId, data) }?.effect
            as? SolanaGaslessInstructionRule.Effect.SponsoredRent ?: return false
        return accountIndexes.getOrNull(effect.payerSlot) == walletIndex
    }

    private fun AccountReference.Lookup.address(parts: TransactionParts, lookupTables: List<LookupTable>): ByteArray {
        val lookup = parts.lookups[table]
        val entry = if (isWritable) lookup.writableIndexes[position] else lookup.readonlyIndexes[position]
        return lookupTables.firstOrNull { it.key.contentEquals(lookup.tableKey) }?.addresses?.getOrNull(entry)
            ?: throw BlockchainSdkError.Solana.GaslessLookupAccountNotFound
    }

    private sealed interface AccountReference {
        data class Static(val index: Int) : AccountReference
        data class Lookup(val table: Int, val isWritable: Boolean, val position: Int) : AccountReference
    }

    private data class Instruction(val programIdIndex: Int, val accountIndexes: List<Int>, val data: ByteArray)

    private class Lookup(val tableKey: ByteArray, val writableIndexes: List<Int>, val readonlyIndexes: List<Int>)

    private data class TransactionParts(
        val signatures: List<ByteArray>,
        val versionPrefix: Int?,
        val numRequiredSignatures: Int,
        val numReadonlySignedAccounts: Int,
        val numReadonlyUnsignedAccounts: Int,
        val accountKeys: List<ByteArray>,
        val blockhash: ByteArray,
        val instructions: List<Instruction>,
        val lookups: List<Lookup>,
    ) {

        /** Account indexes address the static keys, then the writable lookups of every table, then the readonly. */
        fun accountOrder(): List<AccountReference> = accountKeys.indices.map { AccountReference.Static(it) } +
            lookups.flatMapIndexed { table, lookup ->
                lookup.writableIndexes.indices.map { AccountReference.Lookup(table, isWritable = true, position = it) }
            } +
            lookups.flatMapIndexed { table, lookup ->
                lookup.readonlyIndexes.indices.map { AccountReference.Lookup(table, isWritable = false, position = it) }
            }

        fun serialize(): ByteArray = ByteArrayOutputStream().apply {
            write(ShortvecEncoding.encodeLength(signatures.size))
            signatures.forEach(::write)
            if (versionPrefix != null) write(versionPrefix)
            write(numRequiredSignatures)
            write(numReadonlySignedAccounts)
            write(numReadonlyUnsignedAccounts)
            write(ShortvecEncoding.encodeLength(accountKeys.size))
            accountKeys.forEach(::write)
            write(blockhash)
            write(ShortvecEncoding.encodeLength(instructions.size))
            instructions.forEach { ix ->
                write(ix.programIdIndex)
                write(ShortvecEncoding.encodeLength(ix.accountIndexes.size))
                ix.accountIndexes.forEach(::write)
                write(ShortvecEncoding.encodeLength(ix.data.size))
                write(ix.data)
            }
            if (versionPrefix != null) {
                write(ShortvecEncoding.encodeLength(lookups.size))
                lookups.forEach { lookup ->
                    write(lookup.tableKey)
                    write(ShortvecEncoding.encodeLength(lookup.writableIndexes.size))
                    lookup.writableIndexes.forEach(::write)
                    write(ShortvecEncoding.encodeLength(lookup.readonlyIndexes.size))
                    lookup.readonlyIndexes.forEach(::write)
                }
            }
        }.toByteArray()

        companion object {
            fun parse(transaction: ByteArray): TransactionParts {
                val reader = ShortVecReader(transaction)
                val signatures = List(reader.readShortVec()) { reader.readBytes(SIGNATURE_LENGTH) }

                val isVersioned = reader.peekU8() and SolanaMessageFormat.HIGH_BIT != 0
                val versionPrefix = if (isVersioned) reader.readU8() else null
                if (versionPrefix != null &&
                    versionPrefix and SolanaMessageFormat.HIGH_BIT.inv() != SolanaMessageFormat.SUPPORTED_VERSION
                ) {
                    throw BlockchainSdkError.Solana.UnsupportedMessageVersion
                }

                val numRequiredSignatures = reader.readU8()
                val numReadonlySignedAccounts = reader.readU8()
                val numReadonlyUnsignedAccounts = reader.readU8()
                val accountKeys = List(
                    reader.readShortVec(),
                ) { reader.readBytes(SolanaMessageFormat.PUBLIC_KEY_LENGTH) }
                require(numReadonlyUnsignedAccounts <= accountKeys.size) { "Malformed Solana message header" }
                val blockhash = reader.readBytes(SolanaMessageFormat.PUBLIC_KEY_LENGTH)
                val instructions = List(reader.readShortVec()) {
                    Instruction(
                        programIdIndex = reader.readU8(),
                        accountIndexes = List(reader.readShortVec()) { reader.readU8() },
                        data = reader.readBytes(reader.readShortVec()),
                    )
                }
                val lookups = if (isVersioned) {
                    List(reader.readShortVec()) {
                        Lookup(
                            tableKey = reader.readBytes(SolanaMessageFormat.PUBLIC_KEY_LENGTH),
                            writableIndexes = List(reader.readShortVec()) { reader.readU8() },
                            readonlyIndexes = List(reader.readShortVec()) { reader.readU8() },
                        )
                    }
                } else {
                    emptyList()
                }
                require(reader.isAtEnd()) { "Trailing bytes after Solana message" }

                return TransactionParts(
                    signatures = signatures,
                    versionPrefix = versionPrefix,
                    numRequiredSignatures = numRequiredSignatures,
                    numReadonlySignedAccounts = numReadonlySignedAccounts,
                    numReadonlyUnsignedAccounts = numReadonlyUnsignedAccounts,
                    accountKeys = accountKeys,
                    blockhash = blockhash,
                    instructions = instructions,
                    lookups = lookups,
                )
            }
        }
    }

    private companion object {
        const val SIGNATURE_LENGTH = 64
        const val MAX_U8 = 0xFF
    }
}