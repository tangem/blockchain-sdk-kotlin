package com.tangem.blockchain.blockchains.ethereum.gasless

import com.tangem.blockchain.blockchains.ethereum.EthereumUtils
import com.tangem.blockchain.blockchains.ethereum.EthereumAbiReader.abiAddress
import com.tangem.blockchain.blockchains.ethereum.EthereumAbiReader.abiBytes
import com.tangem.blockchain.blockchains.ethereum.EthereumAbiReader.abiOffset
import com.tangem.blockchain.blockchains.ethereum.EthereumAbiReader.toLowerHex
import com.tangem.blockchain.common.HEX_PREFIX
import com.tangem.blockchain.extensions.hexToBytesOrNull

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
        private const val EXECUTOR_WORD = 3
        private const val FEE_TOKEN_WORD = 1
        private const val FEE_RECEIVER_WORD = 6
        private const val CALL_DATA_WORD = 3

        fun decode(callData: String): GaslessExecuteCall? {
            val bytes = callData.removePrefix(HEX_PREFIX).hexToBytesOrNull() ?: return null
            if (bytes.size < SELECTOR_LENGTH) return null

            val isBatch = when (HEX_PREFIX + bytes.copyOfRange(0, SELECTOR_LENGTH).toLowerHex()) {
                METHOD_ID -> false
                BATCH_METHOD_ID -> true
                else -> return null
            }
            val arguments = bytes.copyOfRange(SELECTOR_LENGTH, bytes.size)

            val gaslessTransaction = arguments.abiOffset(at = 0) ?: return null
            val executor = arguments.abiAddress(at = EXECUTOR_WORD * WORD_LENGTH) ?: return null
            val transactionsOffset = arguments.abiOffset(at = gaslessTransaction) ?: return null
            val feeToken = arguments.abiAddress(at = gaslessTransaction + FEE_TOKEN_WORD * WORD_LENGTH) ?: return null
            val feeReceiver = arguments.abiAddress(at = gaslessTransaction + FEE_RECEIVER_WORD * WORD_LENGTH)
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
            val count = abiOffset(at = at) ?: return null
            if (elements > size || count > (size - elements) / WORD_LENGTH) return null

            val calls = (0 until count).mapNotNull { index ->
                abiOffset(at = elements + index * WORD_LENGTH)?.let { call(at = elements + it) }
            }
            return calls.takeIf { it.size == count }
        }

        private fun ByteArray.call(at: Int): Call? {
            val target = abiAddress(at = at) ?: return null
            val dataOffset = abiOffset(at = at + CALL_DATA_WORD * WORD_LENGTH) ?: return null
            val data = abiBytes(at = at + dataOffset) ?: return null
            return Call(target = target, data = HEX_PREFIX + data.toLowerHex())
        }
    }
}