package com.tangem.blockchain.blockchains.ethereum.tokenmethods

import com.tangem.blockchain.common.Amount
import com.tangem.blockchain.common.AmountType
import com.tangem.blockchain.common.Blockchain
import com.tangem.blockchain.common.smartcontract.SmartContractCallData
import com.tangem.blockchain.extensions.bigIntegerValue
import com.tangem.blockchain.extensions.toFixedSizeBytes
import com.tangem.common.extensions.hexToBytes

/**
 * Call data for unwrapping [amount] of a wrapped native token (WETH9) into the native coin.
 * [amount] must be a coin amount of the blockchain, since it is encoded with the coin decimals.
 *
 * Signature: `withdraw(uint256 wad)`
 */
class WrappedNativeWithdrawCallData(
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
        val value = amount.value ?: return false
        // bigIntegerValue() drops a fraction finer than wei, so the encoded amount would differ from the one asked for
        val isWholeWei = value.stripTrailingZeros().scale() <= amount.decimals
        val wei = amount.bigIntegerValue() ?: return false
        return isCoinAmount && isWholeWei && wei.signum() > 0 && wei.bitLength() <= UINT256_BITS
    }

    private companion object {
        const val METHOD_ID = "0x2e1a7d4d"
        const val UINT256_BITS = 256
    }
}