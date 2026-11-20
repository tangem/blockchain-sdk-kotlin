package com.tangem.blockchain.blockchains.solana

import com.tangem.blockchain.blockchains.solana.gasless.SolanaGaslessInstructionRule
import com.tangem.blockchain.blockchains.solana.solanaj.program.SolanaTokenProgram
import com.tangem.blockchain.common.BlockchainSdkError
import com.tangem.blockchain.extensions.Result
import org.p2p.solanaj.programs.Program
import org.p2p.solanaj.utils.ShortvecEncoding
import java.io.ByteArrayOutputStream

@Suppress("LargeClass")
object SolanaTransactionHelper {

    private const val SIGNATURE_LENGTH = 64
    private const val MESSAGE_HEADER_LENGTH = 3
    private const val INSTRUCTION_DISCRIMINATOR_LENGTH = 4
    private val SYSTEM_PROGRAM_KEY = ByteArray(SolanaMessageFormat.PUBLIC_KEY_LENGTH)
    private val ADVANCE_NONCE_ACCOUNT_DISCRIMINATOR = byteArrayOf(0x04, 0x00, 0x00, 0x00)

    /** The gasless service accepts messages up to 963 bytes; the fee payer key it needs takes 32 of them. */
    const val MAX_GASLESS_MESSAGE_SIZE = 931

    private const val MAX_ACCOUNT_INDEX = 0xFF

    private val TOKEN_PROGRAM_KEY = SolanaTokenProgram.ID.TOKEN.value.toByteArray()
    private val TOKEN_2022_PROGRAM_KEY = SolanaTokenProgram.ID.TOKEN_2022.value.toByteArray()
    private const val TOKEN_CLOSE_ACCOUNT = 9
    private const val TOKEN_BATCH = 255
    private val ASSOCIATED_TOKEN_PROGRAM_KEY = Program.Id.splAssociatedTokenAccount.toByteArray()
    private const val ATA_RECOVER_NESTED = 2
    private const val FEE_PAYER_INDEX = 0

    /**
     * Returns the serialized message of a compiled transaction — the exact bytes that are signed.
     *
     * A serialized Solana transaction is `[compact-u16 signatureCount][N × 64-byte signature slots][message]`;
     * this strips the leading signature array and returns the remaining message untouched.
     */
    fun extractMessage(transaction: ByteArray): ByteArray = parse(transaction).message

    /**
     * Rewrites a provider-built [transaction] so that [feePayer] pays the fee: the key goes to account index 0
     * (Solana takes the first signer as fee payer), every instruction account index shifts by one, the blockhash
     * becomes [recentBlockhash], and the wire gets one more zero signature slot. All slots come back zeroed: the
     * rewrite changes the message, so any signature made over the old one would be invalid.
     *
     * Fails instead of rewriting when the transaction is already signed, already names [feePayer], is not
     * legacy/v0, or its message exceeds [MAX_GASLESS_MESSAGE_SIZE].
     */
    fun prependFeePayer(transaction: ByteArray, feePayer: ByteArray, recentBlockhash: ByteArray): Result<ByteArray> {
        return try {
            require(feePayer.size == SolanaMessageFormat.PUBLIC_KEY_LENGTH) { "Fee payer must be 32 bytes" }
            require(recentBlockhash.size == SolanaMessageFormat.PUBLIC_KEY_LENGTH) { "Blockhash must be 32 bytes" }

            val parsed = parse(transaction)
            if (parsed.signatures.any { slot -> slot.any { it != 0.toByte() } }) {
                throw BlockchainSdkError.Solana.GaslessTransactionAlreadySigned
            }
            if (parsed.message.size > MAX_GASLESS_MESSAGE_SIZE) throw BlockchainSdkError.Solana.GaslessMessageTooLarge

            val rewritten = rewriteMessageWithFeePayer(parsed.message, feePayer, recentBlockhash)
            val wire = ShortvecEncoding.encodeLength(rewritten.requiredSignatures) +
                ByteArray(rewritten.requiredSignatures * SIGNATURE_LENGTH) +
                rewritten.message
            Result.Success(wire)
        } catch (e: BlockchainSdkError) {
            Result.Failure(e)
        } catch (e: Exception) {
            Result.Failure(BlockchainSdkError.CustomError("Failed to prepend Solana fee payer: ${e.message}"))
        }
    }

    private fun rewriteMessageWithFeePayer(
        message: ByteArray,
        feePayer: ByteArray,
        recentBlockhash: ByteArray,
    ): RewrittenMessage {
        val reader = ShortVecReader(message)
        val out = ByteArrayOutputStream()

        val isVersioned = reader.peekU8() and SolanaMessageFormat.HIGH_BIT != 0
        if (isVersioned) {
            val prefix = reader.readU8()
            if (prefix and SolanaMessageFormat.HIGH_BIT.inv() != SolanaMessageFormat.SUPPORTED_VERSION) {
                throw BlockchainSdkError.Solana.UnsupportedMessageVersion
            }
            out.write(prefix)
        }

        // The fee payer is a writable signer, so it joins the first (writable-signer) group; readonly counts stay.
        val requiredSignatures = reader.readU8() + 1
        out.write(requiredSignatures)
        out.write(reader.readU8())
        out.write(reader.readU8())

        val accountCount = reader.readShortVec()
        val accounts = List(accountCount) { reader.readBytes(SolanaMessageFormat.PUBLIC_KEY_LENGTH) }
        if (accounts.any { it.contentEquals(feePayer) }) throw BlockchainSdkError.Solana.GaslessFeePayerAlreadyPresent
        out.write(ShortvecEncoding.encodeLength(accountCount + 1))
        out.write(feePayer)
        accounts.forEach(out::write)

        reader.skip(SolanaMessageFormat.PUBLIC_KEY_LENGTH)
        out.write(recentBlockhash)

        val instructionCount = reader.readShortVec()
        out.write(ShortvecEncoding.encodeLength(instructionCount))
        repeat(instructionCount) {
            out.write(shiftAccountIndex(reader.readU8()))
            val accountIndexCount = reader.readShortVec()
            out.write(ShortvecEncoding.encodeLength(accountIndexCount))
            repeat(accountIndexCount) { out.write(shiftAccountIndex(reader.readU8())) }
            val dataLength = reader.readShortVec()
            out.write(ShortvecEncoding.encodeLength(dataLength))
            out.write(reader.readBytes(dataLength))
        }

        // v0 lookup tables are addressed by their own indexes, not by account position — copied untouched.
        if (isVersioned) out.write(reader.remaining())
        require(reader.isAtEnd()) { "Trailing bytes after Solana message" }

        return RewrittenMessage(message = out.toByteArray(), requiredSignatures = requiredSignatures)
    }

    /**
     * Applies [rules] to the top-level instructions of a [transaction] already rewritten by [prependFeePayer] (fee
     * payer at index 0), in order; see [SolanaGaslessInstructionRule.Effect] for what each effect does. A
     * [SolanaGaslessInstructionRule.Effect.SponsoredRent] that does not qualify leaves the wallet paying, so the
     * instruction is copied verbatim. A temporary account closed in the same transaction would refund the sponsor's
     * rent to the user, so any top-level Token/Token-2022 `CloseAccount` or `Batch` (p-token, which may wrap a close),
     * or Associated Token `RecoverNested` (closes an ATA owned by another ATA), that references the new account in any
     * slot blocks the sponsorship. A close made by a program through CPI is not seen, so the backend's simulation is
     * the guard against a refunded rent.
     * Returns the input unchanged when nothing matches. Never throws.
     */
    internal fun applyGaslessInstructionRules(
        transaction: ByteArray,
        walletPublicKey: ByteArray,
        rules: List<SolanaGaslessInstructionRule>,
    ): Result<ByteArray> {
        if (rules.isEmpty()) return Result.Success(transaction)
        return try {
            val parsed = parse(transaction)
            val layout = readInstructions(parsed.message, messageOffset = transaction.size - parsed.message.size)
            val walletIndex = layout.staticKeys.indexOfFirst { it.contentEquals(walletPublicKey) }

            val possiblyClosedAccounts = layout.instructions
                .filter { it.mayCloseAccount(layout.programId(it)) }
                .flatMap { it.accountIndexes.asList() }
                .toSet()
            val sponsoredCounts = mutableMapOf<SolanaGaslessInstructionRule.Effect.SponsoredRent, Int>()

            val patched = transaction.copyOf()
            layout.instructions.forEach { ix ->
                val programId = layout.programId(ix) ?: return@forEach
                when (val effect = rules.firstOrNull { it.matches(programId, ix.data) }?.effect) {
                    SolanaGaslessInstructionRule.Effect.ExcludedFromGasless ->
                        throw BlockchainSdkError.Solana.GaslessInstructionExcluded
                    is SolanaGaslessInstructionRule.Effect.SponsoredRent -> {
                        val sponsoredCount = sponsoredCounts[effect] ?: 0
                        if (!effect.allowsAnother(sponsoredCount)) return@forEach
                        val isSponsored = ix.qualifiesForSponsoredRent(
                            effect = effect,
                            staticKeys = layout.staticKeys,
                            walletIndex = walletIndex,
                            possiblyClosedAccounts = possiblyClosedAccounts,
                        )
                        if (!isSponsored) return@forEach
                        patched[ix.accountIndexesOffset + effect.payerSlot] = FEE_PAYER_INDEX.toByte()
                        sponsoredCounts[effect] = sponsoredCount + 1
                    }
                    null -> Unit
                }
            }
            Result.Success(patched)
        } catch (e: BlockchainSdkError) {
            Result.Failure(e)
        } catch (e: Exception) {
            Result.Failure(BlockchainSdkError.CustomError("Failed to apply Solana gasless rules: ${e.message}"))
        }
    }

    private fun SolanaGaslessInstructionRule.Effect.SponsoredRent.allowsAnother(sponsoredCount: Int): Boolean =
        maxPerTransaction == null || sponsoredCount < maxPerTransaction

    /** Whether the sponsor may pay the rent of this instruction under [effect]; otherwise the wallet keeps paying. */
    private fun CompiledInstruction.qualifiesForSponsoredRent(
        effect: SolanaGaslessInstructionRule.Effect.SponsoredRent,
        staticKeys: List<ByteArray>,
        walletIndex: Int,
        possiblyClosedAccounts: Set<Int>,
    ): Boolean {
        val created = accountIndexes.getOrNull(effect.createdAccountSlot) ?: return false
        return walletIndex >= 0 &&
            (effect.accountCount == null || accountIndexes.size == effect.accountCount) &&
            accountIndexes.getOrNull(effect.payerSlot) == walletIndex &&
            (effect.ownerSlot == null || accountIndexes.getOrNull(effect.ownerSlot) == walletIndex) &&
            accountIndexes.all { it < staticKeys.size } &&
            created !in possiblyClosedAccounts &&
            hasProgramAt(effect.systemProgramSlot, staticKeys) { it.contentEquals(SYSTEM_PROGRAM_KEY) } &&
            hasProgramAt(effect.tokenProgramSlot, staticKeys) { it.contentEquals(TOKEN_PROGRAM_KEY) }
    }

    /**
     * True when [slot] is unset or its static key passes [isExpected]. A program left in an address lookup table
     * fails: the gasless service rejects a sponsored instruction with lookup accounts, and
     * [com.tangem.blockchain.blockchains.solana.gasless.SolanaSponsoredLookupAccountsPromoter] moves them to the
     * static keys before the rules run.
     */
    private fun CompiledInstruction.hasProgramAt(
        slot: Int?,
        staticKeys: List<ByteArray>,
        isExpected: (ByteArray) -> Boolean,
    ): Boolean {
        if (slot == null) return true
        val key = accountIndexes.getOrNull(slot)?.let(staticKeys::getOrNull) ?: return false
        return isExpected(key)
    }

    /** A program id never comes from an address lookup table, so one outside the static keys matches no rule. */
    private fun InstructionLayout.programId(ix: CompiledInstruction): ByteArray? =
        staticKeys.getOrNull(ix.programIdIndex)

    private fun ByteArray?.isTokenProgram(): Boolean =
        this != null && (contentEquals(TOKEN_PROGRAM_KEY) || contentEquals(TOKEN_2022_PROGRAM_KEY))

    private fun CompiledInstruction.mayCloseAccount(programId: ByteArray?): Boolean {
        val discriminator = data.firstOrNull()?.toInt()?.and(SolanaMessageFormat.BYTE_MASK) ?: return false
        return when {
            programId.isTokenProgram() -> discriminator == TOKEN_CLOSE_ACCOUNT || discriminator == TOKEN_BATCH
            programId?.contentEquals(ASSOCIATED_TOKEN_PROGRAM_KEY) == true -> discriminator == ATA_RECOVER_NESTED
            else -> false
        }
    }

    private fun readInstructions(message: ByteArray, messageOffset: Int): InstructionLayout {
        val reader = ShortVecReader(message)

        val isVersioned = reader.peekU8() and SolanaMessageFormat.HIGH_BIT != 0
        if (isVersioned) {
            val version = reader.readU8() and SolanaMessageFormat.HIGH_BIT.inv()
            if (version != SolanaMessageFormat.SUPPORTED_VERSION) {
                throw BlockchainSdkError.Solana.UnsupportedMessageVersion
            }
        }

        reader.skip(MESSAGE_HEADER_LENGTH)
        val staticKeys = List(reader.readShortVec()) { reader.readBytes(SolanaMessageFormat.PUBLIC_KEY_LENGTH) }
        reader.skip(SolanaMessageFormat.PUBLIC_KEY_LENGTH)

        val instructions = List(reader.readShortVec()) {
            val programIdIndex = reader.readU8()
            val accountIndexCount = reader.readShortVec()
            val accountIndexesOffset = messageOffset + reader.position()
            val accountIndexes = IntArray(accountIndexCount) { reader.readU8() }
            val data = reader.readBytes(reader.readShortVec())
            CompiledInstruction(
                programIdIndex = programIdIndex,
                accountIndexes = accountIndexes,
                accountIndexesOffset = accountIndexesOffset,
                data = data,
            )
        }

        if (isVersioned) {
            repeat(reader.readShortVec()) {
                reader.skip(SolanaMessageFormat.PUBLIC_KEY_LENGTH)
                reader.skip(reader.readShortVec())
                reader.skip(reader.readShortVec())
            }
        }
        require(reader.isAtEnd()) { "Trailing bytes after Solana message" }

        return InstructionLayout(staticKeys = staticKeys, instructions = instructions)
    }

    private class InstructionLayout(val staticKeys: List<ByteArray>, val instructions: List<CompiledInstruction>)

    private class CompiledInstruction(
        val programIdIndex: Int,
        val accountIndexes: IntArray,
        /** Byte offset of the first account index in the original transaction buffer. */
        val accountIndexesOffset: Int,
        val data: ByteArray,
    )

    private fun shiftAccountIndex(index: Int): Int {
        require(index < MAX_ACCOUNT_INDEX) { "Account index $index cannot be shifted past 255" }
        return index + 1
    }

    private class RewrittenMessage(val message: ByteArray, val requiredSignatures: Int)

    /**
     * Splices [signature] into the signature slot of a compiled [transaction] that belongs to [signerPublicKey],
     * leaving the signature count and every other slot exactly as received — including placeholders and signatures
     * already supplied by the dApp for co-signers.
     *
     * This preserves multi-signer transactions. The signer's slot index is resolved by matching [signerPublicKey]
     * against the transaction's required-signer keys (the first `numRequiredSignatures` static account keys), so
     * the signature lands at the correct position even when the wallet is not the fee-payer at index 0. Only the
     * 64 bytes of that one slot are overwritten; the rest of the wire bytes are copied verbatim.
     *
     * Never throws — every failure is returned as [Result.Failure]: `SignerPublicKeyNotFound` when
     * [signerPublicKey] is not a required signer, `TransactionIsEmpty` when [transaction] is empty, and a
     * `CustomError` when [signature] is not 64 bytes or [transaction] is malformed.
     */
    fun putSignature(transaction: ByteArray, signerPublicKey: ByteArray, signature: ByteArray): Result<ByteArray> {
        if (signature.size != SIGNATURE_LENGTH) {
            val message = "Solana signature must be $SIGNATURE_LENGTH bytes, got ${signature.size}"
            return Result.Failure(BlockchainSdkError.CustomError(message))
        }

        return try {
            val parsed = parse(transaction)
            val index = findSignerSlot(parsed, signerPublicKey)
            if (index == null) {
                Result.Failure(BlockchainSdkError.Solana.SignerPublicKeyNotFound)
            } else {
                val signedTransaction = transaction.copyOf().also { result ->
                    signature.copyInto(result, destinationOffset = parsed.signaturesOffset + index * SIGNATURE_LENGTH)
                }
                Result.Success(signedTransaction)
            }
        } catch (e: BlockchainSdkError) {
            Result.Failure(e)
        } catch (e: Exception) {
            Result.Failure(BlockchainSdkError.CustomError("Failed to place Solana signature: ${e.message}"))
        }
    }

    /**
     * Overwrites the recent blockhash of an unsigned compiled [transaction] with [blockhash] in place: only those
     * 32 bytes change, every other byte is copied verbatim, so the transaction stays exactly as it was built except
     * for the blockhash.
     *
     * Refused, as [Result.Failure], when the slot cannot be replaced safely: a transaction that already carries a
     * signature ([BlockchainSdkError.Solana.TransactionAlreadySigned] — that signature covers the old bytes) and a
     * transaction whose first instruction is `SystemProgram::AdvanceNonceAccount`
     * ([BlockchainSdkError.Solana.DurableNonceTransaction] — the slot holds a durable nonce, not a blockhash).
     * Never throws — malformed input is returned as a failure too.
     */
    fun replaceRecentBlockhash(transaction: ByteArray, blockhash: ByteArray): Result<ByteArray> {
        if (blockhash.size != SolanaMessageFormat.PUBLIC_KEY_LENGTH) {
            return Result.Failure(BlockchainSdkError.Solana.InvalidBlockhashLength)
        }

        return try {
            val layout = messageLayout(transaction)
            when {
                layout.hasSignature -> Result.Failure(BlockchainSdkError.Solana.TransactionAlreadySigned)
                layout.hasDurableNonce -> Result.Failure(BlockchainSdkError.Solana.DurableNonceTransaction)
                else -> {
                    val patched = transaction.copyOf().also { result ->
                        blockhash.copyInto(result, destinationOffset = layout.blockhashOffset)
                    }
                    Result.Success(patched)
                }
            }
        } catch (e: BlockchainSdkError) {
            Result.Failure(e)
        } catch (e: Exception) {
            Result.Failure(BlockchainSdkError.CustomError("Failed to replace Solana recent blockhash: ${e.message}"))
        }
    }

    fun clearSignatures(transaction: ByteArray): Result<ByteArray> {
        return try {
            val parsed = parse(transaction)
            val signaturesEnd = parsed.signaturesOffset + parsed.signatures.size * SIGNATURE_LENGTH
            Result.Success(transaction.copyOf().apply { fill(0, parsed.signaturesOffset, signaturesEnd) })
        } catch (e: BlockchainSdkError) {
            Result.Failure(e)
        } catch (e: Exception) {
            Result.Failure(BlockchainSdkError.CustomError("Failed to clear Solana signatures: ${e.message}"))
        }
    }

    /** Returns `false` for a malformed transaction. Never throws. */
    fun usesDurableNonce(transaction: ByteArray): Boolean = runCatching {
        messageLayout(transaction).hasDurableNonce
    }.getOrDefault(false)

    /**
     * Whether [signerPublicKey] owns a signature slot in [transaction], i.e. whether [putSignature] would accept it.
     * Returns `false` for a malformed transaction. Never throws.
     */
    fun isRequiredSigner(transaction: ByteArray, signerPublicKey: ByteArray): Boolean = runCatching {
        findSignerSlot(parse(transaction), signerPublicKey) != null
    }.getOrDefault(false)

    /**
     * Number of required signers declared by the message of a compiled [transaction]. Returns 0 for a malformed
     * transaction. Never throws.
     */
    fun requiredSignerCount(transaction: ByteArray): Int = runCatching {
        readSignerPublicKeys(parse(transaction).message, maxSigners = Int.MAX_VALUE).size
    }.getOrDefault(0)

    private fun findSignerSlot(parsed: ParsedTransaction, signerPublicKey: ByteArray): Int? =
        readSignerPublicKeys(parsed.message, maxSigners = parsed.signatures.size)
            .indexOfFirst { it.contentEquals(signerPublicKey) }
            .takeIf { it in parsed.signatures.indices }

    @Deprecated(
        message = "Rebuilding the transaction from the returned message drops every other signature slot and " +
            "breaks multi-signer transactions. Use extractMessage() to obtain the bytes to sign and " +
            "putSignature() to reassemble.",
        replaceWith = ReplaceWith("extractMessage(transaction)"),
    )
    fun removeSignaturesPlaceholders(transaction: ByteArray): ByteArray = extractMessage(transaction)

    /**
     * Splits a serialized transaction into its signature slots and message, without interpreting the message.
     */
    private fun parse(transaction: ByteArray): ParsedTransaction {
        if (transaction.isEmpty()) throw BlockchainSdkError.Solana.TransactionIsEmpty

        val reader = ShortVecReader(transaction)
        val signatureCount = reader.readShortVec()
        val signaturesOffset = reader.position()
        val signatures = buildList {
            repeat(signatureCount) { add(reader.readBytes(SIGNATURE_LENGTH)) }
        }
        val message = reader.remaining()

        return ParsedTransaction(
            message = message,
            signatures = signatures,
            signaturesOffset = signaturesOffset,
        )
    }

    /**
     * Reads the required-signer public keys from a serialized [message]: the first `numRequiredSignatures` static
     * account keys, in order. Capped by [maxSigners] (the number of signature slots actually present) so a
     * malformed header cannot read past the slots. Returns an empty list for a message that fails to parse, which
     * surfaces as [BlockchainSdkError.Solana.SignerPublicKeyNotFound] in [putSignature].
     */
    private fun readSignerPublicKeys(message: ByteArray, maxSigners: Int): List<ByteArray> = runCatching {
        val reader = ShortVecReader(message)

        // Versioned (v0) messages prefix the header with `0x80 | version`; legacy messages start with the header.
        val isVersioned = reader.peekU8() and SolanaMessageFormat.HIGH_BIT != 0
        if (isVersioned) reader.readU8() // consume the version prefix

        val numRequiredSignatures = reader.readU8()
        reader.readU8() // numReadonlySigned
        reader.readU8() // numReadonlyUnsigned

        val accountCount = reader.readShortVec()
        val signerCount = minOf(numRequiredSignatures, accountCount, maxSigners)
        buildList {
            repeat(signerCount) { add(reader.readBytes(SolanaMessageFormat.PUBLIC_KEY_LENGTH)) }
        }
    }.getOrDefault(emptyList())

    /**
     * Locates the recent blockhash slot of a serialized transaction and tells whether it may be replaced: whether a
     * signature slot is already filled and whether the slot holds a durable nonce. Throws on malformed input;
     * callers convert the throw into a result.
     */
    private fun messageLayout(transaction: ByteArray): MessageLayout {
        val parsed = parse(transaction)
        val messageOffset = transaction.size - parsed.message.size
        val reader = ShortVecReader(parsed.message)

        // Versioned (v0) messages prefix the header with `0x80 | version`; legacy messages start with the header.
        val isVersioned = reader.peekU8() and SolanaMessageFormat.HIGH_BIT != 0
        if (isVersioned) {
            val version = reader.readU8() and SolanaMessageFormat.HIGH_BIT.inv()
            if (version != SolanaMessageFormat.SUPPORTED_VERSION) {
                throw BlockchainSdkError.Solana.UnsupportedMessageVersion
            }
        }

        reader.skip(MESSAGE_HEADER_LENGTH)
        val accountCount = reader.readShortVec()
        val accountKeys = buildList {
            repeat(accountCount) { add(reader.readBytes(SolanaMessageFormat.PUBLIC_KEY_LENGTH)) }
        }

        val blockhashOffset = messageOffset + reader.position()
        reader.skip(SolanaMessageFormat.PUBLIC_KEY_LENGTH)

        return MessageLayout(
            blockhashOffset = blockhashOffset,
            hasSignature = parsed.signatures.any { slot -> slot.any { it != 0.toByte() } },
            hasDurableNonce = firstInstructionAdvancesNonce(reader, accountKeys),
        )
    }

    /**
     * A durable nonce transaction starts with `SystemProgram::AdvanceNonceAccount`. The program id is resolved against
     * the static account keys only: a program id never comes from an address lookup table, so an index past the
     * static keys describes a transaction the chain would reject and is reported rather than read as "no nonce".
     */
    private fun firstInstructionAdvancesNonce(reader: ShortVecReader, accountKeys: List<ByteArray>): Boolean {
        if (reader.readShortVec() == 0) return false

        val programIdIndex = reader.readU8()
        reader.skip(reader.readShortVec()) // account indexes
        val data = reader.readBytes(reader.readShortVec())

        val programId = accountKeys.getOrNull(programIdIndex)
            ?: throw BlockchainSdkError.Solana.ProgramIdOutsideStaticKeys
        if (!programId.contentEquals(SYSTEM_PROGRAM_KEY)) return false

        return data.size >= INSTRUCTION_DISCRIMINATOR_LENGTH &&
            data.copyOfRange(0, INSTRUCTION_DISCRIMINATOR_LENGTH).contentEquals(ADVANCE_NONCE_ACCOUNT_DISCRIMINATOR)
    }

    private class MessageLayout(
        /** Byte offset of the 32-byte recent blockhash slot in the original transaction buffer. */
        val blockhashOffset: Int,
        /** Whether any signature slot holds something other than the zero placeholder. */
        val hasSignature: Boolean,
        /** Whether the first instruction is `SystemProgram::AdvanceNonceAccount`, i.e. the slot holds a nonce. */
        val hasDurableNonce: Boolean,
    )

    private class ParsedTransaction(
        /** The serialized message — the bytes that are signed. */
        val message: ByteArray,
        /** Signature slots exactly as received (64 bytes each; zero placeholders or real signatures). */
        val signatures: List<ByteArray>,
        /** Byte offset in the original buffer where the signature slots begin (right after the count prefix). */
        val signaturesOffset: Int,
    )

    /**
     * Checks whether [data] is a serialized Solana transaction message (legacy or v0).
     *
     * Solana signs the serialized message of a transaction, so signing such bytes through an off-chain
     * `signMessage` request would produce a signature that is also a valid transaction signature — a malicious
     * dApp could then broadcast it and move the user's funds. Callers must reject `signMessage` payloads for which
     * this returns `true` instead of blind-signing them.
     *
     * The check is strict: the bytes must parse as a well-formed message AND be consumed in full (no leftover
     * bytes). Human-readable sign-in messages — the legitimate use of `signMessage` — do not satisfy the structural
     * constraints and are reported as `false`.
     */
    fun isTransactionMessage(data: ByteArray): Boolean {
        if (data.isEmpty()) return false

        return runCatching { parseAsTransactionMessage(data) }.getOrDefault(false)
    }

    /**
     * Strictly validates that [data] is a serialized Solana message. Returns `true` only when the whole buffer is
     * consumed by a well-formed legacy or v0 message — leftover bytes or malformed structure yield `false`.
     */
    @Suppress("ReturnCount")
    private fun parseAsTransactionMessage(data: ByteArray): Boolean {
        val reader = ShortVecReader(data)

        // Versioned (v0) messages prefix the header with `0x80 | version`; legacy messages start with the header.
        val firstByte = data[0].toInt() and SolanaMessageFormat.BYTE_MASK
        val isVersioned = firstByte and SolanaMessageFormat.HIGH_BIT != 0
        if (isVersioned) {
            // only v0 exists today
            if (firstByte and SolanaMessageFormat.HIGH_BIT.inv() != SolanaMessageFormat.SUPPORTED_VERSION) return false
            reader.readU8() // consume version prefix
        }

        // Message header: numRequiredSignatures, numReadonlySigned, numReadonlyUnsigned.
        val numRequiredSignatures = reader.readU8()
        val numReadonlySigned = reader.readU8()
        val numReadonlyUnsigned = reader.readU8()
        if (numRequiredSignatures == 0) return false // a transaction always has at least the fee payer

        // Static account keys.
        val accountCount = reader.readShortVec()
        if (accountCount == 0) return false
        if (numRequiredSignatures > accountCount) return false
        // Readonly signers are a subset of the signers, readonly non-signers a subset of the non-signers.
        if (numReadonlySigned > numRequiredSignatures) return false
        if (numReadonlyUnsigned > accountCount - numRequiredSignatures) return false
        reader.skip(accountCount * SolanaMessageFormat.PUBLIC_KEY_LENGTH)

        // Recent blockhash.
        reader.skip(SolanaMessageFormat.PUBLIC_KEY_LENGTH)

        // Compiled instructions.
        val instructionCount = reader.readShortVec()
        repeat(instructionCount) {
            val programIdIndex = reader.readU8()
            // In legacy messages the program id must reference a static account key; v0 may resolve it via a table.
            if (!isVersioned && programIdIndex >= accountCount) return false

            // Account indexes (one byte each). In legacy messages each must reference a static account key.
            val accountIndexCount = reader.readShortVec()
            repeat(accountIndexCount) {
                val accountIndex = reader.readU8()
                if (!isVersioned && accountIndex >= accountCount) return false
            }

            reader.skip(reader.readShortVec()) // instruction data
        }

        // Address table lookups (versioned messages only).
        if (isVersioned) {
            val lookupCount = reader.readShortVec()
            repeat(lookupCount) {
                reader.skip(SolanaMessageFormat.PUBLIC_KEY_LENGTH) // lookup table account key
                reader.skip(reader.readShortVec()) // writable indexes
                reader.skip(reader.readShortVec()) // readonly indexes
            }
        }

        // A genuine message consumes the whole buffer with nothing left over.
        return reader.isAtEnd()
    }
}