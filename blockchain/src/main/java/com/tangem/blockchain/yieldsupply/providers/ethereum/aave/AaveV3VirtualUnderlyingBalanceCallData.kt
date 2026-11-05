package com.tangem.blockchain.yieldsupply.providers.ethereum.aave

import com.tangem.blockchain.blockchains.ethereum.EthereumUtils.isNotZeroAddress
import com.tangem.blockchain.common.Blockchain
import com.tangem.blockchain.common.smartcontract.SmartContractCallData
import com.tangem.blockchain.extensions.hexToFixedSizeBytes
import com.tangem.common.extensions.hexToBytes

/**
 *  Call data for the Aave V3 Pool method that retrieves the liquidity of an asset available in the pool.
 *
 *  Signature: `getVirtualUnderlyingBalance(address)`
 */
internal class AaveV3VirtualUnderlyingBalanceCallData(
    private val assetContractAddress: String,
) : SmartContractCallData {
    override val methodId: String = "0x6fb07f96"
    override val data: ByteArray
        get() {
            val prefixData = methodId.hexToBytes()
            val addressData = assetContractAddress.hexToFixedSizeBytes()
            return prefixData + addressData
        }

    override fun validate(blockchain: Blockchain): Boolean {
        return blockchain.validateAddress(assetContractAddress) && assetContractAddress.isNotZeroAddress()
    }
}