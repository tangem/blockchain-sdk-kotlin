package com.tangem.blockchain.yieldsupply.providers.ethereum.yield

import com.tangem.blockchain.common.Blockchain
import com.tangem.blockchain.common.smartcontract.SmartContractCallData
import com.tangem.common.extensions.hexToBytes

/**
 *  Call data for the method that withdraws the whole wrapped native position as the native coin
 *  and deactivates it.
 *
 *  Signature: `withdrawAndDeactivateNative()`
 */
object EthereumYieldSupplyExitNativeCallData : SmartContractCallData {
    const val METHOD_ID = "0x4423380d"

    override val methodId: String = METHOD_ID
    override val data: ByteArray
        get() = methodId.hexToBytes()

    override fun validate(blockchain: Blockchain): Boolean = true

    fun decode(rawData: String): EthereumYieldSupplyExitNativeCallData? =
        takeIf { rawData.equals(METHOD_ID, ignoreCase = true) }
}