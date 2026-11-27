package com.tangem.blockchain.blockchains.xrp.network

import com.tangem.blockchain.common.Blockchain
import com.tangem.blockchain.common.Token
import com.tangem.blockchain.extensions.Result
import com.tangem.blockchain.extensions.SimpleResult
import com.tangem.blockchain.network.MultiNetworkProvider
import java.math.BigDecimal

internal class XrpNetworkService(providers: List<XrpNetworkProvider>, blockchain: Blockchain) : XrpNetworkProvider {

    private val multiProvider = MultiNetworkProvider(providers, blockchain)

    override val baseUrl: String
        get() = multiProvider.currentProvider.baseUrl

    override suspend fun getInfo(address: String): Result<XrpInfoResponse> =
        multiProvider.performRequest(XrpNetworkProvider::getInfo, address)

    override suspend fun sendTransaction(transaction: String): SimpleResult =
        multiProvider.performRequest(XrpNetworkProvider::sendTransaction, transaction)

    override suspend fun getFee(): Result<XrpFeeResponse> = multiProvider.performRequest(XrpNetworkProvider::getFee)

    override suspend fun checkIsAccountCreated(address: String): Boolean =
        multiProvider.currentProvider.checkIsAccountCreated(address)

    override suspend fun hasTransferRate(address: String): Boolean =
        multiProvider.currentProvider.hasTransferRate(address)

    override suspend fun checkTargetAccount(address: String, token: Token?): Result<XrpTargetAccountResponse> =
        multiProvider.currentProvider.checkTargetAccount(address, token)

    override suspend fun getSequence(address: String): Result<Long> {
        return multiProvider.currentProvider.getSequence(address)
    }

    override suspend fun checkDestinationTagRequired(address: String): Boolean =
        multiProvider.currentProvider.checkDestinationTagRequired(address)

    override suspend fun getAccountTransactions(request: XrpAccountTxRequest): Result<XrpAccountTxResponse> =
        multiProvider.performRequest(XrpNetworkProvider::getAccountTransactions, request)

    override suspend fun getReserveBase(): Result<BigDecimal> =
        multiProvider.performRequest(XrpNetworkProvider::getReserveBase)
}