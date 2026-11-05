package com.tangem.blockchain.yieldsupply.providers.ethereum.yield

import com.tangem.blockchain.common.Blockchain
import com.tangem.blockchain.common.smartcontract.SmartContractCallData
import com.tangem.common.extensions.hexToBytes

/**
 *  Call data for the method that retrieves the wrapped native token (e.g. WETH) of the Yield Module.
 *
 *  Signature: `wrappedNative()`
 */
internal object EthereumYieldSupplyWrappedNativeCallData : SmartContractCallData {
    override val methodId: String = "0xeb6d3a11"
    override val data: ByteArray
        get() = methodId.hexToBytes()

    override fun validate(blockchain: Blockchain): Boolean = true
}