package com.tangem.blockchain.yieldsupply.providers.ethereum.factory

import com.tangem.blockchain.blockchains.ethereum.EthereumUtils.isNotZeroAddress
import com.tangem.blockchain.common.Amount
import com.tangem.blockchain.common.Blockchain
import com.tangem.blockchain.common.smartcontract.SmartContractCallData
import com.tangem.blockchain.extensions.bigIntegerValue
import com.tangem.blockchain.extensions.hexToFixedSizeBytes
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
    private val address: String,
    private val tokenContractAddress: String,
    private val maxNetworkFee: Amount,
    private val isFeeRequired: Boolean = true,
) : SmartContractCallData {
    override val methodId: String = "0xcbeda14c"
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
}