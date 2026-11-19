package com.tangem.blockchain.transactionhistory.blockchains.ethereum

import com.tangem.blockchain.blockchains.ethereum.gasless.GaslessContractAddressFactory
import com.tangem.blockchain.blockchains.ethereum.gasless.GaslessExecuteCall
import com.tangem.blockchain.common.Amount
import com.tangem.blockchain.common.AmountType
import com.tangem.blockchain.common.Blockchain
import com.tangem.blockchain.common.HEX_PREFIX
import com.tangem.blockchain.common.Token
import com.tangem.blockchain.network.blockbook.network.responses.GetAddressResponse
import com.tangem.blockchain.network.blockbook.network.responses.feeAmount
import com.tangem.blockchain.transactionhistory.models.TransactionHistoryItem
import com.tangem.blockchain.transactionhistory.models.TransactionHistoryItem.*
import com.tangem.blockchain.transactionhistory.models.TransactionHistoryRequest
import com.tangem.blockchain.transactionhistory.utils.methodIdFromRawData
import com.tangem.blockchain.yieldsupply.providers.ethereum.yield.EthereumYieldSupplyExitNativeCallData
import com.tangem.blockchain.yieldsupply.providers.ethereum.yield.EthereumYieldSupplyUpgradeToAndCallCallData
import com.tangem.blockchain.yieldsupply.providers.ethereum.yield.EthereumYieldSupplyWithdrawNativeCallData
import com.tangem.common.extensions.guard
import java.math.BigDecimal
import java.util.concurrent.TimeUnit

private const val TOKEN_TRANSFER_METHOD_ID = "a9059cbb"
private const val INTERNAL_CALL_TYPE = 0

internal class EthereumTransactionHistoryItemMapper(private val blockchain: Blockchain) {

    private val gaslessEntryPoint: String? by lazy {
        GaslessContractAddressFactory(blockchain).getV2EntryPointContractAddress()
    }

    fun convert(
        walletAddress: String,
        filterType: TransactionHistoryRequest.FilterType,
        response: GetAddressResponse,
        gaslessFeeAddresses: Set<String> = emptySet(),
        shouldIncludeInternalTransfers: Boolean = false,
    ): List<TransactionHistoryItem> {
        val transactions = response.transactions ?: return emptyList()

        return when (filterType) {
            TransactionHistoryRequest.FilterType.Coin -> transactions.flatMap { transaction ->
                val internal = if (shouldIncludeInternalTransfers) {
                    convertFromInternalTransfers(walletAddress = walletAddress, transaction = transaction)
                } else {
                    emptyList()
                }
                // A relayed call is recognized by the coin it paid out, which only the internal transfers show
                val call = convertFromCoinTransaction(walletAddress = walletAddress, transaction = transaction)
                    ?: transaction.takeIf { shouldIncludeInternalTransfers }
                        ?.let { convertFromRelayedCall(walletAddress = walletAddress, transaction = it) }
                listOfNotNull(call) + internal
            }
            is TransactionHistoryRequest.FilterType.Contract -> {
                val feeCollectors = gaslessFeeAddresses.mapTo(mutableSetOf(), String::lowercase)
                transactions.flatMap { transaction ->
                    convertFromTokenTransaction(
                        walletAddress = walletAddress,
                        filterType = filterType,
                        transaction = transaction,
                        feeCollectors = feeCollectors,
                    )
                }
            }
        }
    }

    private fun convertFromCoinTransaction(
        walletAddress: String,
        transaction: GetAddressResponse.Transaction,
    ): TransactionHistoryItem? {
        val sourceAddress = transaction.vin.firstOrNull()?.addresses?.firstOrNull() ?: return null
        val destinationAddress = transaction.vout.firstOrNull()?.addresses?.firstOrNull() ?: return null

        val isOutgoing = sourceAddress.equalsIgnoreCase(walletAddress)
        val isIncoming = destinationAddress.equalsIgnoreCase(walletAddress)

        // A gasless transfer is submitted by the relayer, so the wallet is neither the sender nor the recipient of
        // the transaction — it only appears in the EIP-7702 authorization list and in the token transfers. Such a
        // transaction moves no coin for the wallet, but it survives `shouldExcludeFromHistory` because a
        // zero-amount item is kept whenever its type is not a plain transfer.
        if (!isOutgoing && !isIncoming) return null

        val destinationAddressType = if (transaction.tokenTransfers.isEmpty()) {
            AddressType.User(destinationAddress)
        } else {
            AddressType.Contract(destinationAddress)
        }

        return TransactionHistoryItem(
            txHash = transaction.txid,
            timestamp = TimeUnit.SECONDS.toMillis(transaction.blockTime.toLong()),
            isOutgoing = isOutgoing,
            destinationType = DestinationType.Single(addressType = destinationAddressType),
            sourceType = SourceType.Single(address = sourceAddress),
            status = extractStatus(transaction = transaction),
            type = extractType(transaction = transaction, filterType = TransactionHistoryRequest.FilterType.Coin),
            fee = transaction.feeAmount(blockchain),
            amount = Amount(
                value = BigDecimal(transaction.value).movePointLeft(blockchain.decimals()),
                blockchain = blockchain,
                type = AmountType.Coin,
            ),
        )
    }

    /**
     * A Lending withdrawal sent through Smart Gas, as the wallet's own call to its yield module: the relayer is the
     * sender, so without it the payout alone would read as coin received from a stranger.
     *
     * Only a confirmed transaction to the entry point is read: the entry point runs the calls only with the executor's
     * signature, while the call data of any other transaction is whatever its sender wrote.
     */
    private fun convertFromRelayedCall(
        walletAddress: String,
        transaction: GetAddressResponse.Transaction,
    ): TransactionHistoryItem? {
        val entryPoint = gaslessEntryPoint ?: return null
        if (transaction.ethereumSpecific?.status != GetAddressResponse.Transaction.StatusType.OK) return null
        val recipient = transaction.vout.firstOrNull()?.addresses?.firstOrNull() ?: return null
        if (!recipient.equalsIgnoreCase(entryPoint)) return null

        val execute = transaction.ethereumSpecific.data?.let(GaslessExecuteCall::decode) ?: return null
        if (!execute.executor.equalsIgnoreCase(walletAddress)) return null
        val call = execute.calls.firstOrNull { call ->
            call.isLendingWithdrawal() && transaction.paysCoin(from = call.target, to = walletAddress)
        } ?: return null
        val methodId = methodIdFromRawData(call.data) ?: return null

        return TransactionHistoryItem(
            txHash = transaction.txid,
            timestamp = TimeUnit.SECONDS.toMillis(transaction.blockTime.toLong()),
            isOutgoing = true,
            destinationType = DestinationType.Single(addressType = AddressType.Contract(call.target)),
            sourceType = SourceType.Single(address = walletAddress),
            // The relayer's own call succeeds even when the withdrawal inside it reverts, so the trace decides
            status = extractInternalStatus(transaction),
            type = TransactionType.ContractMethod(id = methodId, callData = call.data),
            fee = transaction.relayedFee(walletAddress = walletAddress, execute = execute)
                ?: Amount(value = BigDecimal.ZERO, blockchain = blockchain),
            amount = Amount(value = BigDecimal.ZERO, blockchain = blockchain, type = AmountType.Coin),
        )
    }

    /** A withdrawal call may come wrapped in the module upgrade */
    private fun GaslessExecuteCall.Call.isLendingWithdrawal(): Boolean {
        val callData = EthereumYieldSupplyUpgradeToAndCallCallData.decode(data)?.innerCallData?.dataHex
            ?.let { HEX_PREFIX + it.removePrefix(HEX_PREFIX) }
            ?: data
        return EthereumYieldSupplyWithdrawNativeCallData.decode(callData, blockchain) != null ||
            EthereumYieldSupplyExitNativeCallData.decode(callData) != null
    }

    private fun GetAddressResponse.Transaction.paysCoin(from: String, to: String): Boolean =
        coinCalls().any { (transfer, _) -> transfer.from.equalsIgnoreCase(from) && transfer.to.equalsIgnoreCase(to) }

    private fun GetAddressResponse.Transaction.relayedFee(walletAddress: String, execute: GaslessExecuteCall): Amount? =
        tokenTransfers.firstNotNullOfOrNull { transfer ->
            val isFeeTransfer = transfer.from.equalsIgnoreCase(walletAddress) &&
                transfer.to.equalsIgnoreCase(execute.feeReceiver) &&
                transfer.contract?.equalsIgnoreCase(execute.feeToken) == true
            transfer.takeIf { isFeeTransfer }?.toTokenAmount()
        }

    private fun GetAddressResponse.Transaction.coinCalls() = ethereumSpecific?.internalTransfers.orEmpty()
        .filter { it.type == INTERNAL_CALL_TYPE }
        .mapNotNull { transfer ->
            transfer.value.toBigDecimalOrNull()?.takeIf { it.signum() > 0 }?.let { value -> transfer to value }
        }

    private fun GetAddressResponse.Transaction.TokenTransfer.toTokenAmount(): Amount? {
        val contract = contract ?: return null
        val symbol = symbol ?: return null
        val decimals = decimals ?: return null
        val value = value?.toBigDecimalOrNull() ?: return null

        return Amount(
            token = Token(name = name ?: symbol, symbol = symbol, contractAddress = contract, decimals = decimals),
            value = value.movePointLeft(decimals),
        )
    }

    /**
     * A contract's CALL that moved coin of [walletAddress], as a plain transfer. The gas of the transaction was paid by
     * whoever sent it, so the item carries no fee.
     */
    private fun convertFromInternalTransfers(
        walletAddress: String,
        transaction: GetAddressResponse.Transaction,
    ): List<TransactionHistoryItem> {
        val status = extractInternalStatus(transaction)
        return transaction.coinCalls()
            .filter { (transfer, _) ->
                transfer.from.equalsIgnoreCase(walletAddress) || transfer.to.equalsIgnoreCase(walletAddress)
            }
            .map { (transfer, value) ->
                TransactionHistoryItem(
                    txHash = transaction.txid,
                    timestamp = TimeUnit.SECONDS.toMillis(transaction.blockTime.toLong()),
                    isOutgoing = transfer.from.equalsIgnoreCase(walletAddress),
                    destinationType = DestinationType.Single(addressType = AddressType.User(transfer.to)),
                    sourceType = SourceType.Single(address = transfer.from),
                    status = status,
                    type = TransactionType.Transfer,
                    amount = Amount(
                        value = value.movePointLeft(blockchain.decimals()),
                        blockchain = blockchain,
                        type = AmountType.Coin,
                    ),
                    fee = Amount(value = BigDecimal.ZERO, blockchain = blockchain),
                )
            }
    }

    private fun convertFromTokenTransaction(
        walletAddress: String,
        filterType: TransactionHistoryRequest.FilterType.Contract,
        transaction: GetAddressResponse.Transaction,
        feeCollectors: Set<String>,
    ): List<TransactionHistoryItem> {
        val token = filterType.tokenInfo
        val fee = transaction.gaslessFeeAmount(
            walletAddress = walletAddress,
            token = token,
            feeCollectors = feeCollectors,
        ) ?: transaction.feeAmount(blockchain)

        return transaction.tokenTransfers
            .filter { transfer ->
                // Double check to exclude token transfers sent to self.
                // Actually, this is a feasible case, but we don't support such transfers at the moment
                transfer.from.equalsIgnoreCase(walletAddress) && !transfer.to.equalsIgnoreCase(walletAddress) ||
                    transfer.to.equalsIgnoreCase(walletAddress) && !transfer.from.equalsIgnoreCase(walletAddress)
            }
            .filter { transfer ->
                // Double check to exclude token transfers for different tokens (just in case)
                val contract = transfer.contract ?: return@filter false
                token.contractAddress.equalsIgnoreCase(contract)
            }
            .groupBy { transfer ->
                val isOutgoing = transfer.from.equalsIgnoreCase(walletAddress)
                val counterparty = if (isOutgoing) transfer.to else transfer.from
                isOutgoing to counterparty.lowercase()
            }
            .mapNotNull { (_, transfers) ->
                val transfer = transfers.first()
                val amount = transfers.extractTotalAmount(token)

                if (shouldExcludeTransaction(amount)) {
                    null
                } else {
                    TransactionHistoryItem(
                        txHash = transaction.txid,
                        timestamp = TimeUnit.SECONDS.toMillis(transaction.blockTime.toLong()),
                        isOutgoing = transfer.from.equalsIgnoreCase(walletAddress),
                        destinationType = DestinationType.Single(AddressType.User(transfer.to)),
                        sourceType = SourceType.Single(transfer.from),
                        status = extractStatus(transaction),
                        type = extractType(transaction = transaction, filterType = filterType),
                        amount = amount,
                        fee = fee,
                    )
                }
            }
    }

    /**
     * What a gaslessly sent transaction cost the wallet, in place of the network fee the relayer paid for it: the
     * transfer the wallet itself made to one of the [feeCollectors] the caller knows.
     *
     * Only a fee paid in some *other* token is resolved here. One paid in [token] is a transfer of the viewed token
     * like any other and already reaches the history as a row of its own, which is what the fee is read from there.
     */
    private fun GetAddressResponse.Transaction.gaslessFeeAmount(
        walletAddress: String,
        token: Token,
        feeCollectors: Set<String>,
    ): Amount? {
        if (feeCollectors.isEmpty()) return null

        return tokenTransfers.firstNotNullOfOrNull { transfer ->
            val contract = transfer.contract ?: return@firstNotNullOfOrNull null
            val isFeeTransfer = transfer.from.equalsIgnoreCase(walletAddress) &&
                transfer.to.lowercase() in feeCollectors &&
                !token.contractAddress.equalsIgnoreCase(contract)
            transfer.takeIf { isFeeTransfer }?.toTokenAmount()
        }
    }

    private fun extractStatus(transaction: GetAddressResponse.Transaction): TransactionStatus {
        val status = transaction.ethereumSpecific?.status.guard {
            return if (transaction.confirmations > 0) TransactionStatus.Confirmed else TransactionStatus.Unconfirmed
        }

        return when (status) {
            GetAddressResponse.Transaction.StatusType.PENDING -> TransactionStatus.Unconfirmed
            GetAddressResponse.Transaction.StatusType.FAILURE -> TransactionStatus.Failed
            GetAddressResponse.Transaction.StatusType.OK -> TransactionStatus.Confirmed
        }
    }

    /**
     * An internal transfer has no status of its own. `error` is set when any call of the trace failed, a caught one
     * included, so it is a heuristic: a failed CALL with value is still listed in `internalTransfers`.
     */
    private fun extractInternalStatus(transaction: GetAddressResponse.Transaction): TransactionStatus {
        val hasError = !transaction.ethereumSpecific?.error.isNullOrEmpty()
        return if (hasError) TransactionStatus.Failed else extractStatus(transaction)
    }

    private fun extractType(
        transaction: GetAddressResponse.Transaction,
        filterType: TransactionHistoryRequest.FilterType,
    ): TransactionType {
        val ethereumSpecific = transaction.ethereumSpecific

        // Retrieve the methodId from a specific field in the response or parse it from ethereumSpecific. If unable to
        // extract the methodId from either, return the default transaction type.
        val methodId = ethereumSpecific?.parsedData?.methodId
            ?: methodIdFromRawData(ethereumSpecific?.data)
            ?: return TransactionType.Transfer

        // MethodId is empty for the coin transfers
        if (methodId.isEmpty() || methodId == HEX_PREFIX) return TransactionType.Transfer

        // In the token's own history a transfer IS the transfer. Only the coin history keeps it a contract call:
        // there it moves no coin, and that is what carries it past `shouldExcludeFromHistory`.
        if (methodId.isTokenTransfer() && filterType is TransactionHistoryRequest.FilterType.Contract) {
            return TransactionType.Transfer
        }

        return TransactionType.ContractMethod(id = methodId, callData = ethereumSpecific?.data)
    }

    /** The response reports the selector bare or `0x`-prefixed, depending on where it was read from. */
    private fun String.isTokenTransfer(): Boolean =
        removePrefix(HEX_PREFIX).equals(TOKEN_TRANSFER_METHOD_ID, ignoreCase = true)

    private fun List<GetAddressResponse.Transaction.TokenTransfer>.extractTotalAmount(token: Token): Amount {
        val totalValue = fold(BigDecimal.ZERO) { total, transfer ->
            total + (transfer.value?.toBigDecimalOrNull() ?: BigDecimal.ZERO)
        }
        return Amount(token = token, value = totalValue.movePointLeft(token.decimals))
    }

    private fun String.equalsIgnoreCase(other: String): Boolean {
        return this.equals(other, ignoreCase = true)
    }

    private fun shouldExcludeTransaction(amount: Amount): Boolean {
        return amount.value == null || amount.value.signum() == 0
    }
}