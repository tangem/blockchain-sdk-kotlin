package com.tangem.blockchain.yieldsupply.providers.ethereum.yield

import com.tangem.blockchain.common.Blockchain
import com.tangem.blockchain.common.smartcontract.SmartContractCallData
import com.tangem.common.extensions.hexToBytes

/**
 *  Call data for the method that retrieves the address of the Aave pool the Yield Module supplies to.
 *
 *  Signature: `pool()`
 */
internal object EthereumYieldSupplyPoolCallData : SmartContractCallData {
    override val methodId: String = "0x16f0115b"
    override val data: ByteArray
        get() = methodId.hexToBytes()

    override fun validate(blockchain: Blockchain): Boolean = true
}