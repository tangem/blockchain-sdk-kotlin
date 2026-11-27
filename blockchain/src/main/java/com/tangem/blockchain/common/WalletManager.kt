package com.tangem.blockchain.common

import com.tangem.blockchain.blockchains.ethereum.network.EthereumTransactionReceipt
import com.tangem.blockchain.common.address.AddressProvider
import com.tangem.blockchain.common.address.DefaultAddressProvider
import com.tangem.blockchain.common.memo.MemoState
import com.tangem.blockchain.common.messagesigning.DefaultMessageSigner
import com.tangem.blockchain.common.messagesigning.MessageSigner
import com.tangem.blockchain.common.psbt.DefaultPsbtProvider
import com.tangem.blockchain.common.psbt.PsbtProvider
import com.tangem.blockchain.common.smartcontract.SmartContractCallData
import com.tangem.blockchain.common.transaction.Fee
import com.tangem.blockchain.common.transaction.TransactionFee
import com.tangem.blockchain.common.transaction.TransactionSendResult
import com.tangem.blockchain.common.transaction.TransactionsSendResult
import com.tangem.blockchain.extensions.*
import com.tangem.blockchain.collectibles.CollectiblesVaultProvider
import com.tangem.blockchain.collectibles.DefaultCollectiblesVaultProvider
import com.tangem.blockchain.nft.DefaultNFTProvider
import com.tangem.blockchain.nft.NFTProvider
import com.tangem.blockchain.tokenbalance.DefaultTokenBalanceProvider
import com.tangem.blockchain.tokenbalance.TokenBalanceProvider
import com.tangem.blockchain.transactionhistory.DefaultTransactionHistoryProvider
import com.tangem.blockchain.transactionhistory.TransactionHistoryProvider
import com.tangem.blockchain.transactionhistory.TransactionHistoryState
import com.tangem.blockchain.transactionhistory.models.TransactionHistoryRequest
import com.tangem.blockchain.yieldsupply.DefaultYieldSupplyProvider
import com.tangem.blockchain.yieldsupply.YieldSupplyProvider
import com.tangem.common.CompletionResult
import com.tangem.common.extensions.isZero
import com.tangem.operations.sign.SignData
import java.math.BigDecimal
import java.util.Calendar
import java.util.EnumSet

abstract class WalletManager(
    var wallet: Wallet,
    val cardTokens: MutableSet<Token> = mutableSetOf(),
    transactionHistoryProvider: TransactionHistoryProvider = DefaultTransactionHistoryProvider,
    nftProvider: NFTProvider = DefaultNFTProvider,
    tokenBalanceProvider: TokenBalanceProvider = DefaultTokenBalanceProvider,
    yieldSupplyProvider: YieldSupplyProvider = DefaultYieldSupplyProvider,
    collectiblesVaultProvider: CollectiblesVaultProvider = DefaultCollectiblesVaultProvider,
    messageSigner: MessageSigner = DefaultMessageSigner,
    psbtProvider: PsbtProvider = DefaultPsbtProvider,
    addressProvider: AddressProvider = DefaultAddressProvider(wallet),
) : TransactionSender,
    TransactionHistoryProvider by transactionHistoryProvider,
    NFTProvider by nftProvider,
    TokenBalanceProvider by tokenBalanceProvider,
    YieldSupplyProvider by yieldSupplyProvider,
    CollectiblesVaultProvider by collectiblesVaultProvider,
    MessageSigner by messageSigner,
    PsbtProvider by psbtProvider,
    AddressProvider by addressProvider {

    open val allowsFeeSelection: FeeSelectionState = FeeSelectionState.Unspecified

    var outputsCount: Int? = null
        internal set

    abstract val currentHost: String

    open val dustValue: BigDecimal? = null

    /**
     * Use get() because it seems WalletManager is not UtxoBlockchainManager while initialization is going on
     */
    open val isSelfSendAvailable get() = (this as? UtxoBlockchainManager)?.allowConsolidation == true

    private val updateDebounced = DebouncedInvoke()

    private val historyProvider = transactionHistoryProvider

    /**
     * Update wallet state. [forceUpdate] to skip debounce
     */
    suspend fun update(forceUpdate: Boolean = false) {
        updateDebounced.invokeOnExpire(forceUpdate) {
            updateInternal()
        }
    }

    override suspend fun estimateFee(
        amount: Amount,
        destination: String,
        callData: SmartContractCallData?,
    ): Result<TransactionFee> {
        return getFee(amount, destination, callData)
    }

    /**
     * Without the flag the call goes through the two-argument overload, which managers customize (e.g. the xpub history
     * of [com.tangem.blockchain.blockchains.bitcoin.BitcoinWalletManager]); a delegated call would bypass it
     */
    override suspend fun getTransactionHistoryState(
        address: String,
        filterType: TransactionHistoryRequest.FilterType,
        shouldIncludeInternalTransfers: Boolean,
    ): TransactionHistoryState = if (shouldIncludeInternalTransfers) {
        historyProvider.getTransactionHistoryState(address, filterType, shouldIncludeInternalTransfers = true)
    } else {
        getTransactionHistoryState(address, filterType)
    }

    internal abstract suspend fun updateInternal()

    protected open fun updateRecentTransactionsBasic(transactions: List<BasicTransactionData>) {
        val (confirmedTransactions, unconfirmedTransactions) = transactions.partition { it.isConfirmed }

        wallet.recentTransactions.forEach { recent ->
            val confirmedTx = confirmedTransactions.find { confirmed -> confirmed.hash.equals(recent.hash, true) }
            if (confirmedTx != null) {
                recent.status = TransactionStatus.Confirmed
            }
        }

        unconfirmedTransactions.forEach { unconfirmed ->
            val recentTx = wallet.recentTransactions.find { recent -> recent.hash.equals(unconfirmed.hash, true) }
            if (recentTx == null) {
                wallet.recentTransactions.add(unconfirmed.toTransactionData())
            }
        }
    }

    protected fun updateRecentTransactions(transactions: List<TransactionData.Uncompiled>) {
        val (confirmedTransactions, unconfirmedTransactions) =
            transactions.partition { it.status == TransactionStatus.Confirmed }

        wallet.recentTransactions.forEach { recent ->
            val confirmedTx = confirmedTransactions.find { confirmed -> confirmed.hash.equals(recent.hash, true) }
            if (confirmedTx != null) {
                recent.status = TransactionStatus.Confirmed
            }
        }
        unconfirmedTransactions.forEach { unconfirmed ->
            val recentTx = wallet.recentTransactions.find { recent -> recent.hash.equals(unconfirmed.hash, true) }
            if (recentTx == null) {
                wallet.recentTransactions.add(unconfirmed)
            }
        }
    }

    open fun createTransaction(amount: Amount, fee: Fee, destination: String): TransactionData.Uncompiled {
        return TransactionData.Uncompiled(
            amount = amount,
            fee = fee,
            sourceAddress = wallet.address,
            destinationAddress = destination,
            status = TransactionStatus.Unconfirmed,
            date = Calendar.getInstance(),
            hash = null,
        )
    }

    // TODO: add decimals and currency checks?
    @Deprecated("Will be removed in the future. Use TransactionValidator instead")
    open fun validateTransaction(amount: Amount, fee: Amount?): EnumSet<TransactionError> {
        val errors = EnumSet.noneOf(TransactionError::class.java)

        if (!validateAmountValue(amount)) errors.add(TransactionError.InvalidAmountValue)
        if (!validateAmountAvalible(amount)) errors.add(TransactionError.AmountExceedsBalance)
        if (fee == null) return errors

        if (!validateAmountAvalible(fee)) errors.add(TransactionError.FeeExceedsBalance)

        val total: BigDecimal
        if (amount.type == AmountType.Coin && amount.currencySymbol == fee.currencySymbol) {
            total = (amount.value ?: BigDecimal.ZERO) + (fee.value ?: BigDecimal.ZERO)
            if (!validateAmountAvalible(Amount(amount, total))) errors.add(TransactionError.TotalExceedsBalance)
        } else {
            total = amount.value ?: BigDecimal.ZERO
        }

        if (dustValue != null) {
            if (!validateNotDust(amount)) errors.add(TransactionError.DustAmount)
            val change = wallet.amounts[AmountType.Coin]!!.value!! - total
            if (!validateNotDust(Amount(amount, change))) errors.add(TransactionError.DustChange)
        }
        return errors
    }

    open fun removeToken(token: Token) {
        cardTokens.remove(token)
        wallet.removeToken(token)
    }

    open fun addToken(token: Token) {
        if (!cardTokens.contains(token)) {
            cardTokens.add(token)
        }
    }

    open fun addTokens(tokens: List<Token>) {
        tokens.forEach { addToken(it) }
    }

    private fun validateAmountValue(amount: Amount) = amount.isAboveZero()

    private fun validateAmountAvalible(amount: Amount): Boolean {
        return wallet.fundsAvailable(amount.type) >= amount.value
    }

    private fun validateNotDust(amount: Amount): Boolean {
        if (dustValue == null) return true
        return dustValue!! <= amount.value || amount.value!!.isZero()
    }

    private fun BasicTransactionData.toTransactionData(): TransactionData.Uncompiled {
        return TransactionData.Uncompiled(
            amount = Amount(wallet.amounts[AmountType.Coin]!!, this.balanceDif.abs()),
            fee = null,
            sourceAddress = source,
            destinationAddress = destination,
            hash = this.hash,
            date = this.date,
            status = if (this.isConfirmed) {
                TransactionStatus.Confirmed
            } else {
                TransactionStatus.Unconfirmed
            },
        )
    }

    override suspend fun sendMultiple(
        transactionDataList: List<TransactionData>,
        signer: TransactionSigner,
        sendMode: TransactionSender.MultipleTransactionSendMode,
    ): Result<TransactionsSendResult> {
        return sendSingleTransaction(transactionDataList, signer)
    }

    protected suspend fun sendSingleTransaction(
        transactionDataList: List<TransactionData>,
        signer: TransactionSigner,
    ): Result<TransactionsSendResult> {
        return send(transactionDataList[0], signer).fold(
            success = { Result.Success(TransactionsSendResult(hashes = listOf(it.hash))) },
            failure = { Result.Failure(it) },
        )
    }

    companion object
}

interface TransactionSender {

    enum class MultipleTransactionSendMode {
        DEFAULT,
        WAIT_AFTER_FIRST,
    }

    suspend fun sendMultiple(
        transactionDataList: List<TransactionData>,
        signer: TransactionSigner,
        sendMode: MultipleTransactionSendMode = MultipleTransactionSendMode.DEFAULT,
    ): Result<TransactionsSendResult>

    suspend fun send(
        transactionData: TransactionData,
        signer: TransactionSigner,
        onSigned: () -> Unit = {},
    ): Result<TransactionSendResult>

    /**
     * Broadcasts a signed transaction to the blockchain network.
     *
     * @param signedTransaction The signed transaction data in hexadecimal format.
     * @return A [Result] containing the [TransactionSendResult] if successful
     */
    suspend fun broadcastTransaction(signedTransaction: String): Result<TransactionSendResult> {
        return Result.Failure(
            BlockchainSdkError.WrappedThrowable(
                NotImplementedError(
                    "broadcastTransaction is not implemented for this blockchain.",
                ),
            ),
        )
    }

    // Think about migration to different interface
    suspend fun getFee(amount: Amount, destination: String): Result<TransactionFee>

    suspend fun getFee(
        amount: Amount,
        destination: String,
        callData: SmartContractCallData? = null,
    ): Result<TransactionFee> = getFee(
        amount = amount,
        destination = destination,
    )

    suspend fun getFee(transactionData: TransactionData): Result<TransactionFee> {
        val uncompiledTransaction = transactionData.requireUncompiled()
        return getFee(
            amount = uncompiledTransaction.amount,
            destination = uncompiledTransaction.destinationAddress,
        )
    }

    /**
     * Estimates fee (approximate value)
     *
     * [Think about migration to interface]
     */
    suspend fun estimateFee(
        amount: Amount,
        destination: String,
        callData: SmartContractCallData? = null,
    ): Result<TransactionFee> = getFee(
        amount = amount,
        destination = destination,
        callData = callData,
    )
}

/**
 * Interface for getting information about pending transactions.
 * Similar to [TransactionSender], this interface provides methods to query pending transaction status.
 */
interface PendingTransactionHandler {

    /**
     * Gets current list of pending transaction IDs for the optional contract address.
     *
     * @param contractAddress Optional contract address to filter transactions (for token contracts, etc.)
     * @return List of pending transaction IDs (hashes)
     */
    suspend fun getPendingTransactions(contractAddress: String? = null): List<String>

    /**
     * Adds a new pending gasless transaction ID to the tracking list.
     * Transaction sent via backend and should be tracked until confirmed.
     *
     * @param txHash The transaction ID (hash) to add.
     */
    suspend fun addPendingGaslessTransaction(transactionData: TransactionData, txHash: String)
}

/**
 * Interface for reading the settled outcome of a broadcast transaction.
 *
 * Distinct from [PendingTransactionHandler], which only answers whether a transaction is still pending. A
 * transaction that reverted is no longer pending, yet it did not do what it was sent to do — only a receipt
 * tells the two apart.
 */
interface TransactionReceiptProvider {

    /**
     * Fetch the receipt of a previously broadcast transaction.
     *
     * @return the receipt once the transaction is mined, or null while it is still pending.
     */
    suspend fun getTransactionReceipt(transactionHash: String): Result<EthereumTransactionReceipt?>
}

interface TransactionSigner {
    suspend fun sign(hashes: List<ByteArray>, publicKey: Wallet.PublicKey): CompletionResult<List<ByteArray>>

    suspend fun sign(hash: ByteArray, publicKey: Wallet.PublicKey): CompletionResult<ByteArray>

    suspend fun multiSign(
        dataToSign: List<SignData>,
        publicKey: Wallet.PublicKey,
    ): CompletionResult<Map<ByteArray, ByteArray>>

    /**
     * Implementations call [hashesProvider] after the user has authorized signing and right before signing, so
     * short-lived data (a Solana blockhash) is fetched as late as possible. A retried authorization (a wrong access
     * code) calls it again; the hashes of the last call are signed.
     */
    suspend fun sign(
        publicKey: Wallet.PublicKey,
        hashesProvider: suspend () -> List<ByteArray>,
    ): CompletionResult<List<ByteArray>> = sign(hashesProvider(), publicKey)
}

interface TransactionValidator {

    suspend fun validate(transactionData: TransactionData): kotlin.Result<Unit>

    @Deprecated("ReplaceWith(\"MemoValidator.validateMemo(memo)\")")
    suspend fun validateMemo(memo: String): Result<MemoState> {
        return Result.Success(MemoState.NotSupported)
    }
}

interface TransactionPreparer {
    suspend fun prepareForSend(transactionData: TransactionData, signer: TransactionSigner): Result<ByteArray>

    suspend fun prepareAndSign(transactionData: TransactionData, signer: TransactionSigner): Result<ByteArray>

    suspend fun prepareForSendMultiple(
        transactionDataList: List<TransactionData>,
        signer: TransactionSigner,
    ): Result<List<ByteArray>> {
        return prepareForSend(transactionDataList.first(), signer).fold(
            success = { Result.Success(listOf(it)) },
            failure = { Result.Failure(it) },
        )
    }

    suspend fun prepareAndSignMultiple(
        transactionDataList: List<TransactionData>,
        signer: TransactionSigner,
    ): Result<List<ByteArray>> {
        return prepareAndSign(transactionDataList.first(), signer).fold(
            success = { Result.Success(listOf(it)) },
            failure = { Result.Failure(it) },
        )
    }
}

interface SignatureCountValidator {
    suspend fun validateSignatureCount(signedHashes: Int): SimpleResult
}

interface TokenFinder {
    suspend fun findTokens(): Result<List<Token>>
}

interface Approver {
    suspend fun getAllowance(spenderAddress: String, token: Token): kotlin.Result<BigDecimal>

    fun getApproveData(spenderAddress: String, value: Amount? = null): String
}

/**
 * Interface for resolving human readable names to addresses
 */
interface NameResolver {
    /**
     * Resolves a human readable name to an address.
     *
     * @param name The human readable name to resolve.
     * @return A [ResolveAddressResult] containing the resolved address or an error.
     */
    suspend fun resolve(name: String): ResolveAddressResult

    /**
     * Resolves an address to a human readable name.
     *
     * @param address The address to reverse resolve on human readable name.
     * @return A [ResolveAddressResult] containing the resolved address or an error.
     */
    suspend fun reverseResolve(address: String): ReverseResolveAddressResult
}

/**
 * Common interface for UTXO blockchain managers
 */
internal interface UtxoBlockchainManager {
    /** Indicates allowance of self sending */
    val allowConsolidation: Boolean
}