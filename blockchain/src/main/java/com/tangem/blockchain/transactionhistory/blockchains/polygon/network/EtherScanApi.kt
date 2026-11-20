package com.tangem.blockchain.transactionhistory.blockchains.polygon.network

import retrofit2.http.GET
import retrofit2.http.Query

internal interface EtherScanApi {

    @GET("api")
    suspend fun getCoinTransactionHistory(
        @Query("chainid") chainId: Long,
        @Query("address") address: String,
        @Query("page") page: Int,
        @Query("offset") offset: Int,
        @Query("apikey") apiKey: String,
        @Query("action") action: String = "txlist",
        @Query("module") module: String = "account",
        @Query("startblock") startBlock: Long = 0,
        @Query("endblock") endBlock: Long = DEFAULT_END_BLOCK,
        @Query("sort") sort: String = "desc",
    ): PolygonTransactionHistoryResponse

    @Suppress("LongParameterList")
    @GET("api")
    suspend fun getTokenTransactionHistory(
        @Query("chainid") chainId: Long,
        @Query("address") address: String,
        @Query("page") page: Int,
        @Query("offset") offset: Int,
        @Query("apikey") apiKey: String,
        @Query("action") action: String = "tokentx",
        @Query("contractaddress") contractAddress: String?,
        @Query("module") module: String = "account",
        @Query("startblock") startBlock: Long = 0,
        @Query("endblock") endBlock: Long = DEFAULT_END_BLOCK,
        @Query("sort") sort: String = "desc",
    ): PolygonTransactionHistoryResponse

    @Suppress("LongParameterList")
    @GET("api")
    suspend fun getInternalTransactionHistory(
        @Query("chainid") chainId: Long,
        @Query("address") address: String,
        @Query("page") page: Int,
        @Query("offset") offset: Int,
        @Query("apikey") apiKey: String,
        @Query("endblock") endBlock: Long = DEFAULT_END_BLOCK,
        @Query("action") action: String = "txlistinternal",
        @Query("module") module: String = "account",
        @Query("startblock") startBlock: Long = 0,
        @Query("sort") sort: String = "desc",
    ): EtherscanInternalTransactionsResponse

    @GET("api")
    suspend fun getTransactionByHash(
        @Query("chainid") chainId: Long,
        @Query("txhash") txHash: String,
        @Query("apikey") apiKey: String,
        @Query("action") action: String = "eth_getTransactionByHash",
        @Query("module") module: String = "proxy",
    ): EtherscanProxyTransactionResponse

    companion object {
        const val DEFAULT_END_BLOCK: Long = Int.MAX_VALUE.toLong()
    }
}