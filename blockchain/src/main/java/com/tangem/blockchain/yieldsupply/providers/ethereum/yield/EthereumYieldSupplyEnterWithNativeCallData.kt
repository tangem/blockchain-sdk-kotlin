package com.tangem.blockchain.yieldsupply.providers.ethereum.yield

import com.tangem.blockchain.common.Blockchain
import com.tangem.blockchain.common.smartcontract.SmartContractCallData
import com.tangem.common.extensions.hexToBytes

/**
 *  Call data for the method that wraps the native coin sent with the transaction and supplies it to the protocol.
 *  Payable: the deposited amount goes in the transaction `value`, so it is sent with a coin amount.
 *
 *  Signature: `enterProtocolByOwnerWithNative()`
 */
object EthereumYieldSupplyEnterWithNativeCallData : SmartContractCallData {
    const val METHOD_ID = "0x0921ecd4"

    override val methodId: String = METHOD_ID
    override val data: ByteArray
        get() = methodId.hexToBytes()

    override fun validate(blockchain: Blockchain): Boolean = true

    fun decode(rawData: String): EthereumYieldSupplyEnterWithNativeCallData? =
        takeIf { rawData.equals(METHOD_ID, ignoreCase = true) }
}