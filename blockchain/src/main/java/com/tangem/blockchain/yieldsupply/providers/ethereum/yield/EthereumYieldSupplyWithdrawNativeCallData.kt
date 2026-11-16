package com.tangem.blockchain.yieldsupply.providers.ethereum.yield

import com.tangem.blockchain.blockchains.ethereum.EthereumUtils.WORD_HEX_LENGTH
import com.tangem.blockchain.common.Amount
import com.tangem.blockchain.common.AmountType
import com.tangem.blockchain.common.Blockchain
import com.tangem.blockchain.common.smartcontract.SmartContractCallData
import com.tangem.blockchain.extensions.bigIntegerValue
import com.tangem.blockchain.extensions.toFixedSizeBytes
import com.tangem.common.extensions.hexToBytes

/**
 * Call data for partially withdrawing [amount] of the wrapped native position as the native coin.
 * [amount] must be a coin amount of the blockchain, since it is encoded with the coin decimals.
 *
 * Signature: `withdrawNative(uint256 amount)`
 */
class EthereumYieldSupplyWithdrawNativeCallData(
    val amount: Amount,
) : SmartContractCallData {
    override val methodId: String = METHOD_ID
    override val data: ByteArray
        get() {
            val prefixData = methodId.hexToBytes()
            val amountData = amount.bigIntegerValue()?.toFixedSizeBytes() ?: error("Invalid withdraw amount")
            return prefixData + amountData
        }

    override fun validate(blockchain: Blockchain): Boolean {
        val isCoinAmount = amount.type == AmountType.Coin &&
            amount.currencySymbol == blockchain.currency &&
            amount.decimals == blockchain.decimals()
        val value = amount.bigIntegerValue() ?: return false
        return isCoinAmount && value.signum() > 0
    }

    companion object {
        const val METHOD_ID = "0x84276d81"

        /** The amount is decoded in the native coin of [blockchain]. */
        fun decode(rawData: String, blockchain: Blockchain): EthereumYieldSupplyWithdrawNativeCallData? {
            if (!rawData.startsWith(METHOD_ID, ignoreCase = true)) return null

            return runCatching {
                val amountHex = rawData.substring(METHOD_ID.length)
                require(amountHex.length == WORD_HEX_LENGTH) { "Unexpected withdrawNative arguments length" }
                val value = amountHex.toBigInteger(radix = 16).toBigDecimal().movePointLeft(blockchain.decimals())
                EthereumYieldSupplyWithdrawNativeCallData(amount = Amount(value = value, blockchain = blockchain))
            }.getOrNull()
        }
    }
}