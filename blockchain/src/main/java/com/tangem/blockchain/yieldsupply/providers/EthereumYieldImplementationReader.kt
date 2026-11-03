package com.tangem.blockchain.yieldsupply.providers

import com.squareup.moshi.adapter
import com.tangem.blockchain.blockchains.ethereum.network.EthCallObject
import com.tangem.blockchain.blockchains.ethereum.network.EthereumJsonRpcProvider
import com.tangem.blockchain.common.BlockchainSdkError
import com.tangem.blockchain.common.smartcontract.SmartContractCallData
import com.tangem.blockchain.network.MultiNetworkProvider
import com.tangem.blockchain.network.moshi
import com.tangem.blockchain.yieldsupply.addressfactory.YieldSupplyContractAddressFactory
import java.util.concurrent.ConcurrentHashMap

/**
 * Reads immutables (e.g. `wrappedNative`, `pool`) of the latest yield module implementation. Owner operations
 * upgrade the module to it before running, so the value is the one the module uses, and it can be read before
 * the module exists or is upgraded.
 *
 * Immutables never change for a given implementation, so a read value is cached by the implementation address
 * and the selector. A failed read is not cached.
 */
@OptIn(ExperimentalStdlibApi::class)
internal class EthereumYieldImplementationReader(
    private val multiJsonRpcProvider: MultiNetworkProvider<EthereumJsonRpcProvider>,
    private val contractAddressFactory: YieldSupplyContractAddressFactory,
) {

    private val stringAdapter by lazy { moshi.adapter<String>() }
    private val addresses = ConcurrentHashMap<String, String>()

    suspend fun readLatestAddress(callData: SmartContractCallData): String {
        val implementation = contractAddressFactory.getYieldSupplyContractAddresses().latestImplementationAddress
            ?: throw BlockchainSdkError.UnsupportedOperation("No latest yield module implementation")
        val cacheKey = "${implementation.lowercase()}:${callData.methodId}"
        addresses[cacheKey]?.let { return it }

        val address = multiJsonRpcProvider.performRequest(
            request = EthereumJsonRpcProvider::call,
            data = EthCallObject(to = implementation, data = callData.dataHex),
        ).extractYieldRpcResult(stringAdapter).decodeAbiAddress()

        addresses[cacheKey] = address
        return address
    }
}