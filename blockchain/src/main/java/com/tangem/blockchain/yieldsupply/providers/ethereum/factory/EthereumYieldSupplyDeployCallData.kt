package com.tangem.blockchain.yieldsupply.providers.ethereum.factory

import com.tangem.blockchain.blockchains.ethereum.EthereumUtils
import com.tangem.blockchain.blockchains.ethereum.EthereumUtils.isNotZeroAddress
import com.tangem.blockchain.blockchains.ethereum.EthereumAbiReader.abiAddress
import com.tangem.blockchain.blockchains.ethereum.EthereumAbiReader.abiArgumentsOrNull
import com.tangem.blockchain.blockchains.ethereum.EthereumAbiReader.abiRawAmount
import com.tangem.blockchain.common.Amount
import com.tangem.blockchain.common.Blockchain
import com.tangem.blockchain.common.smartcontract.SmartContractCallData
import com.tangem.blockchain.extensions.bigIntegerValue
import com.tangem.blockchain.extensions.hexToFixedSizeBytes
import com.tangem.blockchain.yieldsupply.providers.YIELD_MAX_FEE_BITS
import com.tangem.common.extensions.hexToBytes
import org.kethereum.extensions.toBytesPadded
import java.math.BigInteger

/**
 *  Call data for the method that deploys a new Yield Module contract
 *  for the specified owner address and token contract address.
 *
 *  Signature: `deployYieldModule(address,address,uint240)`
 *
 *  @param isFeeRequired false for a wrapped native coin: the keeper never tops it up, so its max fee is zero
 */
class EthereumYieldSupplyDeployCallData(
    val address: String,
    val tokenContractAddress: String,
    val maxNetworkFee: Amount,
    private val isFeeRequired: Boolean = true,
) : SmartContractCallData {
    override val methodId: String = METHOD_ID
    override val data: ByteArray
        get() {
            val prefixData = methodId.hexToBytes()
            val addressData = address.hexToFixedSizeBytes()
            val tokenContractAddressData = tokenContractAddress.hexToFixedSizeBytes()

            val maxFeeData = maxNetworkFee.bigIntegerValue()?.toBytesPadded(length = 32) ?: error("Invalid fee amount")

            return prefixData + addressData + tokenContractAddressData + maxFeeData
        }

    override fun validate(blockchain: Blockchain): Boolean {
        val feeValue = maxNetworkFee.bigIntegerValue()
        return blockchain.validateAddress(address) && address.isNotZeroAddress() &&
            blockchain.validateAddress(tokenContractAddress) && tokenContractAddress.isNotZeroAddress() &&
            feeValue != null && (feeValue > BigInteger.ZERO || !isFeeRequired && feeValue == BigInteger.ZERO)
    }

    companion object {
        const val METHOD_ID = "0xcbeda14c"

        private const val WORD_LENGTH = EthereumUtils.WORD_BYTES
        private const val ARGUMENTS_LENGTH = WORD_LENGTH * 3

        /** Decodes a flat `deployYieldModule` call; the max fee comes back in the smallest units */
        fun decode(rawData: String): EthereumYieldSupplyDeployCallData? {
            val arguments = rawData.abiArgumentsOrNull(METHOD_ID)?.takeIf { it.size == ARGUMENTS_LENGTH } ?: return null
            val address = arguments.abiAddress(at = 0)?.takeIf { it.isNotZeroAddress() } ?: return null
            val tokenContractAddress = arguments.abiAddress(at = WORD_LENGTH)?.takeIf { it.isNotZeroAddress() }
                ?: return null
            val maxNetworkFee = arguments.abiRawAmount(at = WORD_LENGTH * 2) ?: return null
            val maxFeeValue = maxNetworkFee.bigIntegerValue() ?: return null
            if (maxFeeValue.bitLength() > YIELD_MAX_FEE_BITS) return null

            return EthereumYieldSupplyDeployCallData(
                address = address,
                tokenContractAddress = tokenContractAddress,
                maxNetworkFee = maxNetworkFee,
                isFeeRequired = maxFeeValue.signum() > 0,
            )
        }
    }
}