package com.tangem.blockchain.blockchains.ethereum.multisend

import com.tangem.blockchain.blockchains.ethereum.EthereumUtils
import com.tangem.blockchain.blockchains.ethereum.EthereumUtils.isNotZeroAddress
import com.tangem.blockchain.blockchains.ethereum.EthereumAbiReader.abiArgumentsOrNull
import com.tangem.blockchain.blockchains.ethereum.EthereumAbiReader.abiBytes
import com.tangem.blockchain.blockchains.ethereum.EthereumAbiReader.abiOffset
import com.tangem.blockchain.blockchains.ethereum.EthereumAbiReader.abiUint
import com.tangem.blockchain.blockchains.ethereum.EthereumAbiReader.toLowerHex
import com.tangem.blockchain.common.Blockchain
import com.tangem.blockchain.common.HEX_PREFIX
import com.tangem.blockchain.common.smartcontract.SmartContractCallData
import com.tangem.blockchain.extensions.hexToBytesOrNull
import com.tangem.blockchain.extensions.toFixedSizeBytes
import com.tangem.blockchain.extensions.toFixedSizeBytesRightPadding
import com.tangem.common.extensions.hexToBytes
import java.math.BigInteger

/**
 * Call data of Safe's `MultiSendCallOnly`: several calls run one after another in a single transaction.
 *
 * Signature: `multiSend(bytes transactions)`. Every transaction is packed, not ABI-encoded:
 * `operation (1 byte) | to (20 bytes) | value (32 bytes) | data length (32 bytes) | data`.
 *
 * Only plain calls are built and read back. `MultiSendCallOnly` reverts on a delegate call, so a batch that carries
 * one decodes to `null` rather than to calls that would never run.
 *
 * @see <a href="https://github.com/safe-global/safe-smart-account/blob/main/contracts/libraries/MultiSendCallOnly.sol">
 * MultiSendCallOnly</a>
 */
data class MultiSendCallData(val calls: List<Call>) : SmartContractCallData {

    /**
     * @property to the contract the call goes to
     * @property value the coin amount sent with the call, in the smallest units
     * @property data `0x`-prefixed lower-case hex, `0x` for a call without data
     */
    data class Call(val to: String, val value: BigInteger, val data: String)

    override val methodId: String = METHOD_ID

    override val data: ByteArray
        get() {
            val transactions = calls.fold(byteArrayOf()) { packed, call -> packed + call.pack() }
            val paddedLength = (transactions.size + WORD_LENGTH - 1) / WORD_LENGTH * WORD_LENGTH

            return methodId.hexToBytes() +
                BigInteger.valueOf(WORD_LENGTH.toLong()).toFixedSizeBytes() +
                BigInteger.valueOf(transactions.size.toLong()).toFixedSizeBytes() +
                transactions.toFixedSizeBytesRightPadding(fixedSize = paddedLength)
        }

    override fun validate(blockchain: Blockchain): Boolean {
        return calls.isNotEmpty() && calls.all { call ->
            blockchain.validateAddress(call.to) && call.to.isNotZeroAddress() &&
                call.value.signum() >= 0 && call.value.bitLength() <= UINT_BITS &&
                call.dataBytesOrNull() != null
        }
    }

    private fun Call.pack(): ByteArray {
        val address = to.removePrefix(HEX_PREFIX).hexToBytesOrNull()
        require(address != null && address.size == ADDRESS_LENGTH) { "Invalid MultiSend call target" }
        require(value.signum() >= 0 && value.bitLength() <= UINT_BITS) { "Invalid MultiSend call value" }
        val callData = requireNotNull(dataBytesOrNull()) { "Invalid MultiSend call data" }

        return byteArrayOf(OPERATION_CALL) +
            address +
            value.toFixedSizeBytes() +
            BigInteger.valueOf(callData.size.toLong()).toFixedSizeBytes() +
            callData
    }

    private fun Call.dataBytesOrNull(): ByteArray? = data.removePrefix(HEX_PREFIX).hexToBytesOrNull()

    companion object {
        const val METHOD_ID = "0x8d80ff0a"

        private const val OPERATION_CALL: Byte = 0
        private const val OPERATION_LENGTH = 1
        private const val ADDRESS_LENGTH = EthereumUtils.ADDRESS_BYTES
        private const val WORD_LENGTH = EthereumUtils.WORD_BYTES
        private const val UINT_BITS = WORD_LENGTH * Byte.SIZE_BITS
        private const val CALL_HEADER_LENGTH = OPERATION_LENGTH + ADDRESS_LENGTH + WORD_LENGTH * 2

        /**
         * Decodes a `multiSend` call into its calls, in order. `null` unless the call data is exactly one batch of
         * plain calls: no delegate call, no bytes after the batch, no empty batch.
         */
        fun decode(rawData: String): MultiSendCallData? {
            val arguments = rawData.abiArgumentsOrNull(METHOD_ID) ?: return null
            if (arguments.abiOffset(at = 0) != WORD_LENGTH) return null

            val transactions = arguments.abiBytes(at = WORD_LENGTH) ?: return null
            val paddedLength = (transactions.size + WORD_LENGTH - 1) / WORD_LENGTH * WORD_LENGTH
            if (arguments.size != WORD_LENGTH * 2 + paddedLength) return null
            val padding = arguments.copyOfRange(WORD_LENGTH * 2 + transactions.size, arguments.size)
            if (padding.any { it != 0.toByte() }) return null

            val calls = transactions.unpack()
            return calls?.takeIf { it.isNotEmpty() }?.let(::MultiSendCallData)
        }

        private fun ByteArray.unpack(): List<Call>? {
            val calls = mutableListOf<Call>()
            var position = 0
            while (position < size) {
                val call = unpackCall(at = position) ?: return null
                calls += call
                val dataLength = (call.data.length - HEX_PREFIX.length) / EthereumUtils.HEX_CHARS_PER_BYTE
                position += CALL_HEADER_LENGTH + dataLength
            }
            return calls
        }

        private fun ByteArray.unpackCall(at: Int): Call? {
            if (at > size - CALL_HEADER_LENGTH || this[at] != OPERATION_CALL) return null

            val addressStart = at + OPERATION_LENGTH
            val valueStart = addressStart + ADDRESS_LENGTH
            val value = abiUint(at = valueStart) ?: return null
            val callData = abiBytes(at = valueStart + WORD_LENGTH) ?: return null

            return Call(
                to = HEX_PREFIX + copyOfRange(addressStart, valueStart).toLowerHex(),
                value = value,
                data = HEX_PREFIX + callData.toLowerHex(),
            )
        }
    }
}