package com.tangem.blockchain.blockchains.ethereum.gasless

import com.tangem.blockchain.blockchains.ethereum.EthereumUtils
import com.tangem.blockchain.common.HEX_PREFIX
import com.tangem.blockchain.extensions.hexToBytesOrNull
import com.tangem.common.extensions.toHexString
import java.math.BigInteger

/**
 * The call a relayer sends to the gasless entry point for a Smart Gas transaction, `execute` or its batch form, decoded
 * as far as the history needs it: whose calls it runs, which calls, and the fee they were signed with.
 *
 * Every offset is checked against the call data before it is followed, so call data cut short or pointing past its end
 * decodes to `null` rather than to a wrong call.
 *
 * @property executor the wallet whose signature the entry point checks and whose calls it runs
 */
internal data class GaslessExecuteCall(
    val executor: String,
    val calls: List<Call>,
    val feeToken: String,
    val feeReceiver: String,
) {

    /** @property data `0x`-prefixed lower-case hex */
    data class Call(val target: String, val data: String)

    companion object {

        const val METHOD_ID = "0x4b072692"
        const val BATCH_METHOD_ID = "0xf9b181bf"

        private const val SELECTOR_LENGTH = 4
        private const val WORD_LENGTH = EthereumUtils.WORD_BYTES
        private const val ADDRESS_PADDING_LENGTH = WORD_LENGTH - EthereumUtils.ADDRESS_BYTES
        private const val EXECUTOR_WORD = 3
        private const val FEE_TOKEN_WORD = 1
        private const val FEE_RECEIVER_WORD = 6
        private const val CALL_DATA_WORD = 3

        fun decode(callData: String): GaslessExecuteCall? {
            val bytes = callData.removePrefix(HEX_PREFIX).hexToBytesOrNull() ?: return null
            if (bytes.size < SELECTOR_LENGTH) return null

            val isBatch = when (HEX_PREFIX + bytes.copyOfRange(0, SELECTOR_LENGTH).toHex()) {
                METHOD_ID -> false
                BATCH_METHOD_ID -> true
                else -> return null
            }
            val arguments = bytes.copyOfRange(SELECTOR_LENGTH, bytes.size)

            val gaslessTransaction = arguments.offset(at = 0) ?: return null
            val executor = arguments.address(at = EXECUTOR_WORD * WORD_LENGTH) ?: return null
            val transactionsOffset = arguments.offset(at = gaslessTransaction) ?: return null
            val feeToken = arguments.address(at = gaslessTransaction + FEE_TOKEN_WORD * WORD_LENGTH) ?: return null
            val feeReceiver = arguments.address(at = gaslessTransaction + FEE_RECEIVER_WORD * WORD_LENGTH)
                ?: return null

            val transactions = gaslessTransaction + transactionsOffset
            val calls = if (isBatch) {
                arguments.calls(at = transactions)
            } else {
                arguments.call(at = transactions)?.let(::listOf)
            }
            if (calls.isNullOrEmpty()) return null

            return GaslessExecuteCall(
                executor = executor,
                calls = calls,
                feeToken = feeToken,
                feeReceiver = feeReceiver,
            )
        }

        private fun ByteArray.calls(at: Int): List<Call>? {
            val elements = at + WORD_LENGTH
            val count = offset(at = at) ?: return null
            if (elements > size || count > (size - elements) / WORD_LENGTH) return null

            val calls = (0 until count).mapNotNull { index ->
                offset(at = elements + index * WORD_LENGTH)?.let { call(at = elements + it) }
            }
            return calls.takeIf { it.size == count }
        }

        private fun ByteArray.call(at: Int): Call? {
            val target = address(at = at) ?: return null
            val dataOffset = offset(at = at + CALL_DATA_WORD * WORD_LENGTH) ?: return null
            val data = bytes(at = at + dataOffset) ?: return null
            return Call(target = target, data = HEX_PREFIX + data.toHex())
        }

        private fun ByteArray.word(at: Int): ByteArray? {
            if (at < 0 || at > size - WORD_LENGTH) return null
            return copyOfRange(at, at + WORD_LENGTH)
        }

        /** A word read as an offset or a length, which can never exceed the call data it points into */
        private fun ByteArray.offset(at: Int): Int? {
            val value = word(at)?.let { BigInteger(1, it) } ?: return null
            return value.takeIf { it <= BigInteger.valueOf(size.toLong()) }?.toInt()
        }

        private fun ByteArray.address(at: Int): String? {
            val word = word(at) ?: return null
            if (word.take(ADDRESS_PADDING_LENGTH).any { it != 0.toByte() }) return null
            return HEX_PREFIX + word.copyOfRange(ADDRESS_PADDING_LENGTH, WORD_LENGTH).toHex()
        }

        private fun ByteArray.bytes(at: Int): ByteArray? {
            val length = offset(at = at) ?: return null
            val start = at + WORD_LENGTH
            if (start > size || length > size - start) return null
            return copyOfRange(start, start + length)
        }

        private fun ByteArray.toHex(): String = toHexString().lowercase()
    }
}