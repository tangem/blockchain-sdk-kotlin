package com.tangem.blockchain.transactionhistory.blockchains.polygon

import com.tangem.Log
import com.tangem.blockchain.blockchains.xdc.XDCAddressService.Companion.formatWith0xPrefix
import com.tangem.blockchain.common.Amount
import com.tangem.blockchain.common.Blockchain
import com.tangem.blockchain.common.pagination.Page
import com.tangem.blockchain.common.pagination.PaginationWrapper
import com.tangem.blockchain.common.toBlockchainSdkError
import com.tangem.blockchain.extensions.Result
import com.tangem.blockchain.extensions.toBigDecimalOrDefault
import com.tangem.blockchain.transactionhistory.TransactionHistoryProvider
import com.tangem.blockchain.transactionhistory.TransactionHistoryProvider.Companion.shouldExcludeFromHistory
import com.tangem.blockchain.transactionhistory.TransactionHistoryState
import com.tangem.blockchain.transactionhistory.blockchains.polygon.network.EtherScanApi
import com.tangem.blockchain.transactionhistory.blockchains.polygon.network.PolygonScanApiError
import com.tangem.blockchain.transactionhistory.blockchains.polygon.network.PolygonScanResult
import com.tangem.blockchain.transactionhistory.blockchains.polygon.network.PolygonTransaction
import com.tangem.blockchain.transactionhistory.blockchains.polygon.network.PolygonTransactionHistoryResponse
import com.tangem.blockchain.transactionhistory.models.TransactionHistoryItem
import com.tangem.blockchain.transactionhistory.models.TransactionHistoryRequest
import com.tangem.common.extensions.guard
import com.tangem.common.extensions.isZero
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.math.BigDecimal
import java.util.concurrent.TimeUnit

@Suppress("ClassOrdering")
internal class EtherscanTransactionHistoryProvider(
    private val blockchain: Blockchain,
    private val api: EtherScanApi,
    private val etherscanApiKey: String,
) : TransactionHistoryProvider {

    private val internalTransfersLoader = EtherscanInternalTransfersLoader(
        blockchain = blockchain,
        api = api,
        apiKey = etherscanApiKey,
    )

    private val yieldModuleUpgradeInputLoader = EtherscanYieldModuleUpgradeInputLoader(
        blockchain = blockchain,
        api = api,
        apiKey = etherscanApiKey,
    )

    @Suppress("TooGenericExceptionThrown")
    override suspend fun getTransactionHistoryState(
        address: String,
        filterType: TransactionHistoryRequest.FilterType,
    ): TransactionHistoryState {
        return try {
            val formattedAddress = formatAddressIfNeeded(address)
            val response = withContext(Dispatchers.IO) {
                when (filterType) {
                    TransactionHistoryRequest.FilterType.Coin -> api.getCoinTransactionHistory(
                        chainId = requireNotNull(blockchain.getChainId()) { "chainId must not be null" },
                        address = formattedAddress,
                        page = 1,
                        offset = 1, // We don't need to know all transactions to define state
                        apiKey = etherscanApiKey,
                    )
                    is TransactionHistoryRequest.FilterType.Contract -> api.getTokenTransactionHistory(
                        chainId = requireNotNull(blockchain.getChainId()) { "chainId must not be null" },
                        address = formattedAddress,
                        page = 1,
                        offset = 100, // There are might be spam transaction in first transactions
                        contractAddress = filterType.tokenInfo.contractAddress,
                        apiKey = etherscanApiKey,
                    )
                }
            }

            response.extractApiError()?.let { apiError ->
                return when (apiError) {
                    PolygonScanApiError.EndOfTransactionsReached -> TransactionHistoryState.Success.Empty
                    is PolygonScanApiError.Error -> throw Exception(apiError.message)
                }
            }

            val historyItems = response.result.transactions.orEmpty().toTransactionHistoryItems(
                walletAddress = formattedAddress,
                filterType = filterType,
            )
            when {
                historyItems.isEmpty() -> TransactionHistoryState.Success.Empty
                else -> TransactionHistoryState.Success.HasTransactions(historyItems.size)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            TransactionHistoryState.Failed.FetchError(e)
        }
    }

    override suspend fun getTransactionHistoryState(
        address: String,
        filterType: TransactionHistoryRequest.FilterType,
        shouldIncludeInternalTransfers: Boolean,
    ): TransactionHistoryState {
        if (!shouldIncludeInternalTransfers || filterType != TransactionHistoryRequest.FilterType.Coin) {
            return getTransactionHistoryState(address, filterType)
        }
        return try {
            val hasAny = internalTransfersLoader.hasAny(address = formatAddressIfNeeded(address))
            if (hasAny) TransactionHistoryState.Success.HasTransactions(1) else TransactionHistoryState.Success.Empty
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            TransactionHistoryState.Failed.FetchError(e)
        }
    }

    @Suppress("TooGenericExceptionThrown")
    override suspend fun getTransactionsHistory(
        request: TransactionHistoryRequest,
    ): Result<PaginationWrapper<TransactionHistoryItem>> {
        return try {
            val formattedAddress = formatAddressIfNeeded(request.address)
            val isCoinHistory = request.filterType == TransactionHistoryRequest.FilterType.Coin
            if (request.shouldIncludeInternalTransfers && isCoinHistory) {
                return internalTransfersLoader.loadPage(request = request, address = formattedAddress) { tx ->
                    tx.toTransactionHistoryItem(walletAddress = formattedAddress, filterType = request.filterType)
                }
            }
            val pageToLoad = request.intPageToLoad
            val response = withContext(Dispatchers.IO) {
                when (request.filterType) {
                    TransactionHistoryRequest.FilterType.Coin -> api.getCoinTransactionHistory(
                        chainId = requireNotNull(blockchain.getChainId()) { "chainId must not be null" },
                        address = formattedAddress,
                        offset = request.pageSize,
                        page = pageToLoad,
                        apiKey = etherscanApiKey,
                    )
                    is TransactionHistoryRequest.FilterType.Contract -> api.getTokenTransactionHistory(
                        chainId = requireNotNull(blockchain.getChainId()) { "chainId must not be null" },
                        address = formattedAddress,
                        offset = request.pageSize,
                        page = pageToLoad,
                        contractAddress = request.filterType.tokenInfo.contractAddress,
                        apiKey = etherscanApiKey,
                    )
                }
            }

            response.extractApiError()?.let { apiError ->
                return when (apiError) {
                    PolygonScanApiError.EndOfTransactionsReached -> Result.Success(
                        PaginationWrapper(nextPage = Page.LastPage, items = emptyList()),
                    )
                    is PolygonScanApiError.Error -> throw Exception(apiError.message)
                }
            }

            val txs = response.result.transactions.orEmpty()
                .let { yieldModuleUpgradeInputLoader.withInputs(it) }
                .toTransactionHistoryItems(walletAddress = formattedAddress, filterType = request.filterType)
                .filterNot { item -> shouldExcludeFromHistory(filterType = request.filterType, item = item) }

            // Etherscan returns at most `offset` records, so a short page is the last one: asking for the next
            // page only burns a call of the shared API key's rate limit
            val loadedCount = response.result.transactions.orEmpty().size
            val nextPage = if (loadedCount < request.pageSize) {
                Page.LastPage
            } else {
                Page.Next(pageToLoad.inc().toString())
            }
            Result.Success(PaginationWrapper(nextPage = nextPage, items = txs))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.Failure(e.toBlockchainSdkError())
        }
    }

    private fun formatAddressIfNeeded(address: String): String {
        if (blockchain == Blockchain.XDC) {
            return formatWith0xPrefix(address)
        }
        return address
    }

    private fun List<PolygonTransaction>.toTransactionHistoryItems(
        walletAddress: String,
        filterType: TransactionHistoryRequest.FilterType,
    ): List<TransactionHistoryItem> = mapNotNull { transaction ->
        transaction.toTransactionHistoryItem(walletAddress = walletAddress, filterType = filterType)
    }

    private fun PolygonTransaction.toTransactionHistoryItem(
        walletAddress: String,
        filterType: TransactionHistoryRequest.FilterType,
    ): TransactionHistoryItem? {
        if (!belongsTo(filterType)) {
            Log.info { "Transaction of another contract $contractAddress received" }
            return null
        }
        val transactionAmount = extractAmount(filterType = filterType).guard {
            Log.info { "Transaction with invalid value  $this received" }
            return null
        }
        if (isLikelySpamTransaction(amount = transactionAmount, filterType = filterType)) return null

        return TransactionHistoryItem(
            txHash = hash,
            timestamp = TimeUnit.SECONDS.toMillis(timeStamp.toLong()),
            isOutgoing = from.equals(walletAddress, ignoreCase = true),
            destinationType = extractDestinationType(filterType = filterType, address = to),
            sourceType = TransactionHistoryItem.SourceType.Single(address = from),
            status = extractStatus(),
            type = extractType(filterType),
            amount = transactionAmount,
            fee = feeAmount(blockchain),
        )
    }

    /**
     * Some Etherscan-compatible explorers ignore the contract filter of the request and return transfers of all
     * tokens of the address, so a transfer of another token must not be mapped with the requested token's decimals.
     */
    private fun PolygonTransaction.belongsTo(filterType: TransactionHistoryRequest.FilterType): Boolean {
        if (filterType !is TransactionHistoryRequest.FilterType.Contract) return true
        val requestedContract = formatAddressIfNeeded(filterType.tokenInfo.contractAddress)
        val transactionContract = contractAddress?.let(::formatAddressIfNeeded)
        return transactionContract.equals(requestedContract, ignoreCase = true)
    }

    private fun PolygonTransaction.feeAmount(blockchain: Blockchain): Amount {
        val fee = gasPrice.toBigDecimalOrDefault().multiply(gasUsed.toBigDecimalOrDefault())
        return Amount(
            value = fee.movePointLeft(blockchain.decimals()),
            blockchain = blockchain,
        )
    }

    private fun PolygonTransaction.extractDestinationType(
        filterType: TransactionHistoryRequest.FilterType,
        address: String,
    ): TransactionHistoryItem.DestinationType {
        val addressType = if (filterType is TransactionHistoryRequest.FilterType.Coin && this.isContractInteraction) {
            TransactionHistoryItem.AddressType.Contract(address = address)
        } else {
            TransactionHistoryItem.AddressType.User(address = address)
        }
        return TransactionHistoryItem.DestinationType.Single(addressType = addressType)
    }

    private fun PolygonTransaction.extractStatus(): TransactionHistoryItem.TransactionStatus {
        return when {
            isError.isBooleanTrue -> TransactionHistoryItem.TransactionStatus.Failed
            txReceiptStatus.isBooleanTrue -> TransactionHistoryItem.TransactionStatus.Confirmed
            confirmations.toInt() > 0 -> TransactionHistoryItem.TransactionStatus.Confirmed
            else -> TransactionHistoryItem.TransactionStatus.Unconfirmed
        }
    }

    private fun PolygonTransaction.extractType(
        filterType: TransactionHistoryRequest.FilterType,
    ): TransactionHistoryItem.TransactionType {
        // Simple transfer if no contract interaction
        if (!this.isContractInteraction) {
            return TransactionHistoryItem.TransactionType.Transfer
        }

        val fnName = this.functionName?.substringBefore("(")

        // Contract interaction handling
        return if (filterType is TransactionHistoryRequest.FilterType.Coin) {
            val methodId = this.methodId
            // The selector identifies the method even when the explorer reports no name for it, so it wins; the
            // reported name is what is left when there is no selector to look the method up by.
            if (methodId.isNullOrEmpty()) {
                TransactionHistoryItem.TransactionType.ContractMethodName(
                    name = fnName ?: this.functionName ?: UNKNOWN,
                    callData = input,
                )
            } else {
                TransactionHistoryItem.TransactionType.ContractMethod(
                    id = methodId,
                    callData = input,
                )
            }
        } else {
            val methodId = this.methodId
            if (methodId.isNullOrEmpty()) {
                TransactionHistoryItem.TransactionType.Transfer
            } else {
                TransactionHistoryItem.TransactionType.ContractMethod(
                    id = methodId,
                    callData = input,
                )
            }
        }
    }

    private fun PolygonTransaction.extractAmount(filterType: TransactionHistoryRequest.FilterType): Amount? {
        val txAmount = try {
            BigDecimal(this.value)
        } catch (_: Exception) {
            return null
        }
        return when (filterType) {
            TransactionHistoryRequest.FilterType.Coin -> Amount(
                value = txAmount.movePointLeft(blockchain.decimals()),
                blockchain = blockchain,
            )
            is TransactionHistoryRequest.FilterType.Contract -> Amount(
                value = txAmount.movePointLeft(filterType.tokenInfo.decimals),
                token = filterType.tokenInfo,
            )
        }
    }

    /**
     * The Monad yield module is not verified in the explorer, so its calls carry a selector but no function name and,
     * moving no coins, would be dropped as empty transfers. A transfer to a user may carry arbitrary input too, hence
     * the zero value; other networks keep relying on the reported name alone.
     */
    private val PolygonTransaction.isMonadUnverifiedContractCall: Boolean
        get() = blockchain == Blockchain.Monad &&
            !methodId?.removePrefix("0x").isNullOrEmpty() &&
            value.toBigDecimalOrNull()?.signum() == 0

    private val PolygonTransaction.isContractInteraction: Boolean
        get() = !contractAddress.isNullOrEmpty() || !functionName.isNullOrEmpty() || isMonadUnverifiedContractCall

    private fun PolygonTransactionHistoryResponse.extractApiError(): PolygonScanApiError? {
        return if (!this.isSuccessful) {
            when (this.result) {
                is PolygonScanResult.Description -> PolygonScanApiError.Error(this.result.description)
                is PolygonScanResult.Transactions -> {
                    if (this.result.transactions?.isEmpty() == true) {
                        PolygonScanApiError.EndOfTransactionsReached
                    } else {
                        PolygonScanApiError.Error(this.message)
                    }
                }
            }
        } else {
            null
        }
    }

    /**
     * Zero token transfers are most likely spam transactions, for [example](https://polygonscan.com/tx/0x227a8dc404acb8659d87c75a2ac2427a1f86f802f2f9a8376dcfa2537a9abdf0).
     */
    private fun isLikelySpamTransaction(amount: Amount, filterType: TransactionHistoryRequest.FilterType): Boolean =
        filterType is TransactionHistoryRequest.FilterType.Contract && amount.value?.isZero() == true

    /**
     * API returns "1" in status field, if request were successful.
     */
    private val PolygonTransactionHistoryResponse.isSuccessful: Boolean
        get() = this.status.isBooleanTrue

    private val String?.isBooleanTrue: Boolean
        get() = this?.toIntOrNull() == 1

    private val TransactionHistoryRequest.intPageToLoad: Int
        get() = when (page) {
            Page.Initial -> 1
            is Page.Next -> page.value.toInt()
            Page.LastPage -> error("EOF reached. No data to load")
        }

    private companion object {
        const val UNKNOWN = "Unknown"
    }
}