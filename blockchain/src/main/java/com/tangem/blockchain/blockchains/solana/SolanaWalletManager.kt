package com.tangem.blockchain.blockchains.solana

import android.os.SystemClock
import com.tangem.blockchain.blockchains.solana.alt.AddressLookupTableState
import com.tangem.blockchain.blockchains.solana.alt.SolanaTransactionParser
import com.tangem.blockchain.blockchains.solana.alt.SolanaTransactionSizeReducer
import com.tangem.blockchain.blockchains.solana.alt.borsh.BorshDecoder
import com.tangem.blockchain.blockchains.solana.nft.MultiNetworkSolanaNFTNetworkService
import com.tangem.blockchain.blockchains.solana.nft.SolanaNFTErrorMapper
import com.tangem.blockchain.blockchains.solana.nft.SolanaNFTTransferBuilder
import com.tangem.blockchain.blockchains.solana.nft.SolanaNFTTransferExtras
import com.tangem.blockchain.blockchains.solana.nft.SolanaNFTTransferRoute
import com.tangem.blockchain.blockchains.solana.gasless.SolanaGaslessInstructionRule
import com.tangem.blockchain.blockchains.solana.gasless.SolanaGaslessSignedTransaction
import com.tangem.blockchain.blockchains.solana.gasless.SolanaGaslessSimulation
import com.tangem.blockchain.blockchains.solana.gasless.SolanaGaslessSigning
import com.tangem.blockchain.blockchains.solana.gasless.SolanaSponsoredLookupAccountsPromoter
import com.tangem.blockchain.blockchains.solana.gasless.SolanaGaslessTransactionSigner
import com.tangem.blockchain.collectibles.CollectiblesVaultProvider
import com.tangem.blockchain.collectibles.DefaultCollectiblesVaultProvider
import com.tangem.blockchain.blockchains.solana.solanaj.core.SolanaTransaction
import com.tangem.blockchain.blockchains.solana.solanaj.model.SolanaMainAccountInfo
import com.tangem.blockchain.blockchains.solana.solanaj.model.SolanaSplAccountInfo
import com.tangem.blockchain.blockchains.solana.solanaj.model.TransactionInfo
import com.tangem.blockchain.blockchains.solana.solanaj.program.SolanaTokenProgram
import com.tangem.blockchain.blockchains.solana.solanaj.rpc.SolanaRpcClient
import com.tangem.blockchain.common.*
import com.tangem.blockchain.common.BlockchainSdkError.UnsupportedOperation
import com.tangem.blockchain.common.logging.Logger
import com.tangem.blockchain.common.transaction.Fee
import com.tangem.blockchain.common.transaction.TransactionFee
import com.tangem.blockchain.common.transaction.TransactionSendResult
import com.tangem.blockchain.common.transaction.TransactionsSendResult
import com.tangem.blockchain.extensions.*
import com.tangem.blockchain.network.MultiNetworkProvider
import com.tangem.blockchain.nft.DefaultNFTProvider
import com.tangem.blockchain.nft.NFTProvider
import com.tangem.blockchain.tokenbalance.DefaultTokenBalanceProvider
import com.tangem.blockchain.tokenbalance.TokenBalanceProvider
import com.tangem.blockchain.transactionhistory.DefaultTransactionHistoryProvider
import com.tangem.blockchain.transactionhistory.TransactionHistoryProvider
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.p2p.solanaj.core.PublicKey
import org.p2p.solanaj.programs.Program
import org.p2p.solanaj.rpc.Cluster
import org.p2p.solanaj.rpc.types.config.Commitment
import java.math.BigDecimal
import java.util.Base64
import java.util.concurrent.ConcurrentHashMap

/**
[REDACTED_AUTHOR]
 */
// FIXME: Refactor with wallet-core: [REDACTED_JIRA]
@Suppress("LargeClass")
class SolanaWalletManager internal constructor(
    wallet: Wallet,
    providers: List<SolanaRpcClient>,
    transactionHistoryProvider: TransactionHistoryProvider = DefaultTransactionHistoryProvider,
    nftProvider: NFTProvider = DefaultNFTProvider,
    tokenBalanceProvider: TokenBalanceProvider = DefaultTokenBalanceProvider,
    collectiblesVaultProvider: CollectiblesVaultProvider = DefaultCollectiblesVaultProvider,
) : WalletManager(
    wallet,
    transactionHistoryProvider = transactionHistoryProvider,
    nftProvider = nftProvider,
    tokenBalanceProvider = tokenBalanceProvider,
    collectiblesVaultProvider = collectiblesVaultProvider,
),
    RentProvider,
    ScaledUiAmountProvider,
    TransactionPreparer,
    TransactionValidator,
    SolanaGaslessTransactionSigner {

    private val account = PublicKey(wallet.address)
    private val networkServices = providers.map { SolanaNetworkService(it) }
    private val gaslessSigning = SolanaGaslessSigning(wallet.publicKey)

    private val multiNetworkProvider: MultiNetworkProvider<SolanaNetworkService> =
        MultiNetworkProvider(networkServices, wallet.blockchain)
    private val tokenAccountInfoFinder = SolanaTokenAccountInfoFinder(multiNetworkProvider)
    private val transactionBuilder = SolanaTransactionBuilder(account, multiNetworkProvider)
    private val nftNetworkService = MultiNetworkSolanaNFTNetworkService(multiNetworkProvider)
    private val nftTransferBuilder = SolanaNFTTransferBuilder(account = account, networkService = nftNetworkService)
    private val solanaTransactionSizeReducer = SolanaTransactionSizeReducer(
        walletPubkey = wallet.publicKey,
        rawTransactionParser = SolanaTransactionParser(),
        multiNetworkProvider = multiNetworkProvider,
    )

    private var accountSize: Long = MIN_ACCOUNT_DATA_SIZE

    private val scaledUiAmountMultiplierMutexes = ConcurrentHashMap<String, Mutex>()
    private val scaledUiAmountMultipliers = ConcurrentHashMap<String, CachedScaledUiAmountMultiplier>()

    override val currentHost: String
        get() = multiNetworkProvider.currentProvider.baseUrl

    override suspend fun updateInternal() {
        val accountInfo = multiNetworkProvider.performRequest {
            getMainAccountInfo(account, cardTokens)
        }.successOr {
            return updateWithError(it.error)
        }

        updateInternal(accountInfo)
    }

    private suspend fun updateInternal(accountInfo: SolanaMainAccountInfo) {
        accountSize = accountInfo.value?.space ?: MIN_ACCOUNT_DATA_SIZE
        wallet.setCoinValue(SolanaValueConverter.toSol(accountInfo.balance))

        updateRecentTransactions()
        addToRecentTransactions(accountInfo.txsInProgress)

        cardTokens.forEach { cardToken ->
            val tokenBalance =
                accountInfo.tokensByMint[cardToken.contractAddress]?.solAmount ?: BigDecimal.ZERO
            wallet.addTokenValue(tokenBalance, cardToken)
        }
    }

    private fun updateWithError(error: BlockchainError) {
        Logger.e(this::class.java.simpleName, error.customMessage)

        wallet.removeAllTokens()
        throw error
    }

    private suspend fun updateRecentTransactions() {
        val txSignatures = wallet.recentTransactions.mapNotNull { it.hash }
        val signatureStatuses = multiNetworkProvider.performRequest {
            getSignatureStatuses(txSignatures)
        }.successOr {
            Logger.e(this.javaClass.simpleName, it.error.customMessage)
            return
        }

        val confirmedTxData = mutableListOf<TransactionData.Uncompiled>()
        val signaturesStatuses = txSignatures.zip(signatureStatuses.value)
        signaturesStatuses.forEach { pair ->
            if (pair.second?.confirmationStatus == Commitment.FINALIZED.value) {
                val foundRecentTxData =
                    wallet.recentTransactions.firstOrNull { it.hash == pair.first }
                foundRecentTxData?.let {
                    confirmedTxData.add(
                        it.updateStatus(status = TransactionStatus.Confirmed) as TransactionData.Uncompiled,
                    )
                }
            }
        }
        updateRecentTransactions(confirmedTxData)
    }

    override suspend fun validate(transactionData: TransactionData): kotlin.Result<Unit> {
        val uncompiledTransaction = transactionData.requireUncompiled()
        if (uncompiledTransaction.isNFTTransfer()) {
            when (val route = routeNFT(uncompiledTransaction)) {
                is Result.Failure -> return kotlin.Result.failure(route.error)
                is Result.Success -> if (route.data is SolanaNFTTransferRoute.Program) {
                    return kotlin.Result.success(Unit)
                }
            }
        }

        val amount = uncompiledTransaction.amount
        val destination = uncompiledTransaction.destinationAddress

        val ownerAccountInfoResult = getOwnerAccountInfo(uncompiledTransaction.amount)
        val ownerAccountInfo = ownerAccountInfoResult?.successOr { return kotlin.Result.failure(it.error) }
        val rentAmount = getAccountCreationRent(amount, destination, ownerAccountInfo).successOr {
            return kotlin.Result.failure(it.error)
        }

        return if (amount.value.orZero() < rentAmount) {
            kotlin.Result.failure(BlockchainSdkError.Solana.DestinationRentExemption(rentAmount))
        } else {
            kotlin.Result.success(Unit)
        }
    }

    private fun addToRecentTransactions(txsInProgress: List<TransactionInfo>) {
        if (txsInProgress.isEmpty()) return

        val newTxsInProgress =
            txsInProgress.filterWith(wallet.recentTransactions) { a, b -> a.signature != b.hash }
        val newUnconfirmedTxData = newTxsInProgress.mapNotNull {
            if (it.instructions.isNotEmpty() && it.instructions[0].programId == Program.Id.system.toBase58()) {
                val info = it.instructions[0].parsed.info
                val amount = Amount(SolanaValueConverter.toSol(info.lamports), wallet.blockchain)
                val feeAmount = Amount(SolanaValueConverter.toSol(it.fee), wallet.blockchain)
                TransactionData.Uncompiled(
                    amount,
                    Fee.Common(feeAmount),
                    info.source,
                    info.destination,
                    TransactionStatus.Unconfirmed,
                    hash = it.signature,
                )
            } else {
                null
            }
        }
        wallet.recentTransactions.addAll(newUnconfirmedTxData)
    }

    override fun createTransaction(amount: Amount, fee: Fee, destination: String): TransactionData.Uncompiled {
        return when (amount.type) {
            is AmountType.Token,
            AmountType.Coin,
            -> super.createTransaction(amount, fee, destination)
            else -> throw UnsupportedOperation()
        }
    }

    override suspend fun send(
        transactionData: TransactionData,
        signer: TransactionSigner,
        onSigned: () -> Unit,
    ): Result<TransactionSendResult> {
        return when (transactionData) {
            is TransactionData.Compiled -> {
                val compiledTransactions = listOf(transactionData)
                val signed = signer.signPreparing(wallet.publicKey) { prepareCompiledForSigning(compiledTransactions) }
                    .successOr { return it }
                onSigned()

                val transactionToSend = signed.payload.single()
                val signedTransaction = placeSignature(transactionToSend, signed.signatures.single())
                    .successOr { return it }
                sendTransaction(signedTransaction, transactionToSend)
            }
            is TransactionData.Uncompiled -> {
                if (transactionData.isNFTTransfer()) {
                    val route = routeNFT(transactionData).successOr { return it }
                    if (route is SolanaNFTTransferRoute.Program) {
                        return sendNFT(
                            transactionData = transactionData,
                            route = route,
                            signer = signer,
                            onSigned = onSigned,
                        )
                    }
                }
                val ownerAccountInfo = getOwnerAccountInfo(transactionData.amount)?.successOr {
                    return it
                }
                val transaction = transactionBuilder.buildTransactionWithoutBlockhash(
                    destinationAddress = transactionData.destinationAddress,
                    amount = transactionData.amount,
                    ownerAccountInfo = ownerAccountInfo,
                ).successOr { return it }

                signAndSend(
                    transaction = transaction,
                    transactionData = transactionData,
                    signer = signer,
                    onSigned = onSigned,
                )
            }
        }
    }

    override suspend fun sendMultiple(
        transactionDataList: List<TransactionData>,
        signer: TransactionSigner,
        sendMode: TransactionSender.MultipleTransactionSendMode,
    ): Result<TransactionsSendResult> {
        if (transactionDataList.size == 1) {
            return sendSingleTransaction(transactionDataList, signer)
        }

        if (transactionDataList.isEmpty()) {
            return Result.Failure(BlockchainSdkError.CustomError("Transaction list is empty"))
        }

        val signed = signer.signPreparing(wallet.publicKey) { prepareCompiledForSigning(transactionDataList) }
            .successOr { return it }
        val transactionsToSend = signed.payload
        val signedTransactions = transactionsToSend.zip(signed.signatures).map { (transaction, signature) ->
            placeSignature(transaction, signature).successOr { return it }
        }

        val sendResults = mutableListOf<Result<TransactionSendResult>>()

        if (sendMode == TransactionSender.MultipleTransactionSendMode.WAIT_AFTER_FIRST) {
            val signedTx = signedTransactions.first()
            val originalTx = transactionsToSend.first()

            when (val result = sendTransaction(signedTx, originalTx)) {
                is Result.Success -> {
                    val txHash = result.data.hash
                    wallet.addOutgoingTransaction(
                        transactionData = originalTx,
                        txHash = txHash,
                    )
                    sendResults.add(result)

                    delay(DELAY_AFTER_SPLIT_TRANSACTION)
                }
                is Result.Failure -> return result
            }
        }

        val shouldDropFirst = sendMode == TransactionSender.MultipleTransactionSendMode.WAIT_AFTER_FIRST

        val remainingSignedTransactions = signedTransactions.dropFirstIfNeeded(shouldDropFirst)
        val remainingTransactionData = transactionsToSend.dropFirstIfNeeded(shouldDropFirst)

        val otherSendResults = remainingTransactionData
            .zip(remainingSignedTransactions)
            .mapIndexed { index, (originalTx, signedTx) ->
                when (val result = sendTransaction(signedTx, originalTx)) {
                    is Result.Success -> {
                        val txHash = result.data.hash
                        wallet.addOutgoingTransaction(transactionData = originalTx, txHash = txHash)
                        Result.Success(TransactionSendResult(txHash))
                    }
                    is Result.Failure -> result
                }
            }

        sendResults.addAll(otherSendResults)

        val failedResult = sendResults.firstOrNull { it is Result.Failure }
        return if (failedResult != null) {
            Result.Failure((failedResult as Result.Failure).error)
        } else {
            Result.Success(TransactionsSendResult(sendResults.mapNotNull { (it as? Result.Success)?.data?.hash }))
        }
    }

    private suspend fun signAndSend(
        transaction: SolanaTransaction,
        transactionData: TransactionData,
        signer: TransactionSigner,
        onSigned: () -> Unit,
    ): Result<TransactionSendResult> {
        val signed = signer.signPreparing(wallet.publicKey) {
            transactionBuilder.setLatestBlockhash(transaction)
                .map { PreparedSigning(payload = it, hashes = listOf(it.getSerializedMessage())) }
        }.successOr { return it }
        onSigned()

        transaction.addSignedDataSignature(signed.signatures.single())
        return sendTransaction(transaction.serialize(), transactionData)
    }

    private suspend fun prepareCompiledForSigning(
        transactionDataList: List<TransactionData>,
    ): Result<PreparedSigning<List<TransactionData.Compiled>>> {
        val transactions = withFreshBlockhash(transactionDataList).successOr { return it }.map { it.requireCompiled() }
        val messages = transactions.map { transaction -> prepareForSign(transaction).successOr { return it } }
        return Result.Success(PreparedSigning(payload = transactions, hashes = messages))
    }

    /**
     * A transaction built ahead of time (StakeKit, DEX providers, dApps) would otherwise reach the network with a
     * blockhash already most of its ~60-90s lifetime old. Transactions with other signers keep theirs: those
     * signatures cover the old blockhash.
     */
    private suspend fun withFreshBlockhash(transactionDataList: List<TransactionData>): Result<List<TransactionData>> {
        if (transactionDataList.none { it.isBlockhashRefreshable() }) {
            return Result.Success(transactionDataList)
        }

        val blockhashInfo = multiNetworkProvider.performRequest { getLatestBlockhashInfo() }
            .successOr { return it }
        val blockhash = blockhashInfo.blockhash.decodeBase58()
            ?: return Result.Failure(BlockchainSdkError.CustomError("Failed to decode Solana blockhash"))

        val refreshed = transactionDataList.map { transactionData ->
            if (transactionData.isBlockhashRefreshable()) {
                replaceRecentBlockhash(transactionData.requireCompiled(), blockhash).successOr { return it }
            } else {
                transactionData
            }
        }
        return Result.Success(refreshed)
    }

    private fun TransactionData.isBlockhashRefreshable(): Boolean {
        val transaction = ((this as? TransactionData.Compiled)?.value as? TransactionData.Compiled.Data.Bytes)?.data
            ?: return false
        return SolanaTransactionHelper.requiredSignerCount(transaction) == 1 &&
            SolanaTransactionHelper.isRequiredSigner(transaction, wallet.publicKey.blockchainKey) &&
            !SolanaTransactionHelper.usesDurableNonce(transaction)
    }

    private fun replaceRecentBlockhash(
        transactionData: TransactionData.Compiled,
        blockhash: ByteArray,
    ): Result<TransactionData.Compiled> {
        val original = (transactionData.value as? TransactionData.Compiled.Data.Bytes)?.data
            ?: return Result.Failure(UnsupportedOperation("Compiled transaction must be in bytes"))
        // The wallet is the only signer, so a pre-filled slot is its own and gets overwritten on signing anyway
        val unsigned = SolanaTransactionHelper.clearSignatures(original).successOr { return it }

        return SolanaTransactionHelper.replaceRecentBlockhash(unsigned, blockhash)
            .map { transactionData.copy(value = TransactionData.Compiled.Data.Bytes(it)) }
    }

    override suspend fun prepareForSend(
        transactionData: TransactionData,
        signer: TransactionSigner,
    ): Result<ByteArray> {
        val compiledTransaction = transactionData.requireCompiled()
        val transactionToSign = prepareForSign(compiledTransaction).successOr { return it }
        val signResult = signer.sign(transactionToSign, wallet.publicKey)
            .successOr { return Result.fromTangemSdkError(it.error) }

        val signedTransaction = placeSignature(
            transactionData = compiledTransaction,
            signature = signResult,
        ).successOr { return it }
        return Result.Success(signedTransaction)
    }

    override suspend fun prepareAndSign(
        transactionData: TransactionData,
        signer: TransactionSigner,
    ): Result<ByteArray> {
        val compiledTransaction = transactionData.requireCompiled()
        val transactionToSign = prepareForSign(compiledTransaction).successOr { return it }
        val signResult = signer.sign(transactionToSign, wallet.publicKey)
            .successOr { return Result.fromTangemSdkError(it.error) }

        return Result.Success(signResult)
    }

    override suspend fun prepareForSendMultiple(
        transactionDataList: List<TransactionData>,
        signer: TransactionSigner,
    ): Result<List<ByteArray>> {
        val compiledTransactions = transactionDataList.map { it.requireCompiled() }
        val transactionToSign = compiledTransactions.map { compiledTransaction ->
            prepareForSign(compiledTransaction).successOr { return it }
        }
        val signedTransactions = signer.sign(transactionToSign, wallet.publicKey)
            .successOr { return Result.fromTangemSdkError(it.error) }
            .mapIndexed { index, signResult ->
                placeSignature(
                    transactionData = compiledTransactions[index],
                    signature = signResult,
                ).successOr { return it }
            }
        return Result.Success(signedTransactions)
    }

    override suspend fun prepareAndSignMultiple(
        transactionDataList: List<TransactionData>,
        signer: TransactionSigner,
    ): Result<List<ByteArray>> {
        val transactionToSign = transactionDataList.map { transactionData ->
            val compiledTransaction = transactionData.requireCompiled()
            prepareForSign(compiledTransaction).successOr { return it }
        }
        val signedTransactions = signer.sign(transactionToSign, wallet.publicKey)
            .successOr { return Result.fromTangemSdkError(it.error) }
        return Result.Success(signedTransactions)
    }

    override suspend fun signGaslessTransaction(
        transactionData: TransactionData,
        feePayer: String,
        signer: TransactionSigner,
        instructionRules: List<SolanaGaslessInstructionRule>,
    ): Result<SolanaGaslessSignedTransaction> {
        val transaction = transactionData.gaslessBytes()
            .successOr { return it }
            .let { promoteSponsoredLookupAccounts(it, instructionRules) }
            .successOr { return it }
        val blockhashInfo = multiNetworkProvider.performRequest { getLatestBlockhashInfo() }.successOr { return it }
        return gaslessSigning.sign(
            transaction = transaction,
            feePayer = feePayer,
            blockhashInfo = blockhashInfo,
            signer = signer,
            instructionRules = instructionRules,
        )
    }

    override suspend fun simulateGaslessTransaction(
        transactionData: TransactionData,
        feePayer: String,
        instructionRules: List<SolanaGaslessInstructionRule>,
    ): Result<SolanaGaslessSimulation> {
        val transaction = transactionData.gaslessBytes().successOr { return it }
        val feePayerKey = feePayer.decodeBase58()
            ?: return Result.Failure(BlockchainSdkError.CustomError("Fee payer is not base58"))
        // The node substitutes its latest blockhash, so the rewrite needs none of its own
        val rewritten = when (val result = sponsorForSimulation(transaction, feePayerKey, instructionRules)) {
            is Result.Success -> result.data
            // Signing would refuse the same bytes, so this is the transaction's verdict, not a failure to simulate
            is Result.Failure -> return Result.Success(
                SolanaGaslessSimulation.Failed(error = result.error.customMessage, logs = emptyList()),
            )
        }
        val simulation = multiNetworkProvider.performRequest { simulateTransaction(rewritten) }.successOr { return it }
        val error = simulation.err ?: return Result.Success(SolanaGaslessSimulation.Succeeded)
        return Result.Success(
            SolanaGaslessSimulation.Failed(error = error.toString(), logs = simulation.logs.orEmpty()),
        )
    }

    private suspend fun sponsorForSimulation(
        transaction: ByteArray,
        feePayer: ByteArray,
        instructionRules: List<SolanaGaslessInstructionRule>,
    ): Result<ByteArray> = gaslessSigning.sponsor(
        transaction = promoteSponsoredLookupAccounts(transaction, instructionRules).successOr { return it },
        feePayer = feePayer,
        blockhash = ByteArray(BLOCKHASH_LENGTH),
        instructionRules = instructionRules,
    )

    private suspend fun promoteSponsoredLookupAccounts(
        transaction: ByteArray,
        instructionRules: List<SolanaGaslessInstructionRule>,
    ): Result<ByteArray> {
        if (instructionRules.isEmpty()) return Result.Success(transaction)
        val promoter = SolanaSponsoredLookupAccountsPromoter(instructionRules, wallet.publicKey.blockchainKey)
        return try {
            val lookupTables = promoter.referencedLookupTables(transaction).map { tableKey ->
                val info = multiNetworkProvider.performRequest { getTableLookupInfo(PublicKey(tableKey)) }
                    .successOr { return it }
                    ?: return Result.Failure(BlockchainSdkError.Solana.GaslessLookupAccountNotFound)
                val state = AddressLookupTableState.fromReader(BorshDecoder(Base64.getDecoder().decode(info.data[0])))
                SolanaSponsoredLookupAccountsPromoter.LookupTable(key = tableKey, addresses = state.addresses)
            }
            Result.Success(promoter.promote(transaction, lookupTables))
        } catch (e: CancellationException) {
            throw e
        } catch (e: BlockchainSdkError) {
            Result.Failure(e)
        } catch (e: Exception) {
            Result.Failure(BlockchainSdkError.CustomError("Failed to promote Solana lookup accounts: ${e.message}"))
        }
    }

    private suspend fun TransactionData.gaslessBytes(): Result<ByteArray> = when (this) {
        is TransactionData.Compiled -> (value as? TransactionData.Compiled.Data.Bytes)?.data
            ?.let { Result.Success(it) }
            ?: Result.Failure(UnsupportedOperation("Compiled transaction must be in bytes"))
        is TransactionData.Uncompiled -> gaslessTokenTransferBytes(this)
    }

    /**

     * SOL for that rent fails the simulation instead of being sponsored.
     */
    private suspend fun gaslessTokenTransferBytes(transactionData: TransactionData.Uncompiled): Result<ByteArray> {
        if (transactionData.amount.type !is AmountType.Token || transactionData.isNFTTransfer()) {
            return Result.Failure(UnsupportedOperation("Gasless transfer supports only SPL tokens"))
        }
        val ownerAccountInfo = getOwnerAccountInfo(transactionData.amount)?.successOr { return it }
        val transaction = transactionBuilder.buildUnsignedTransaction(
            destinationAddress = transactionData.destinationAddress,
            amount = transactionData.amount,
            ownerAccountInfo = ownerAccountInfo,
        ).successOr { return it }
        return Result.Success(transaction.getUnsignedWireBytes())
    }

    private fun prepareForSign(transactionData: TransactionData.Compiled): Result<ByteArray> {
        val compiledTransaction = (transactionData.value as? TransactionData.Compiled.Data.Bytes)?.data
        compiledTransaction ?: return Result.Failure(UnsupportedOperation("Compiled transaction must be in bytes"))

        val withoutPlaceholders = SolanaTransactionHelper.extractMessage(compiledTransaction)
        return Result.Success(withoutPlaceholders)
    }

    /**
     * Places the wallet's [signature] into its slot in the compiled transaction, preserving the signature count
     * and every other signer's slot. Used by the send paths that return a full serialized transaction
     * (`solana_signAndSendTransaction`, `solana_signAllTransactions`, swaps), unlike [prepareAndSign] which
     * returns the bare signature for the dApp to assemble.
     */
    private fun placeSignature(transactionData: TransactionData.Compiled, signature: ByteArray): Result<ByteArray> {
        val compiledTransaction =
            (transactionData.value as? TransactionData.Compiled.Data.Bytes)?.data
                ?: return Result.Failure(UnsupportedOperation("Compiled transaction must be in bytes"))

        return SolanaTransactionHelper.putSignature(
            transaction = compiledTransaction,
            signerPublicKey = wallet.publicKey.blockchainKey,
            signature = signature,
        )
    }

    private suspend fun sendTransaction(
        signedTransaction: ByteArray,
        transactionData: TransactionData,
    ): Result<TransactionSendResult> {
        val sendResults = coroutineScope {
            multiNetworkProvider.providers
                .map { provider ->
                    async {
                        provider.sendTransaction(signedTransaction)
                    }
                }
                .awaitAll()
        }
        val firstSuccessResult = sendResults
            .filterIsInstance<Result.Success<String>>()
            .firstOrNull()

        if (firstSuccessResult != null) {
            val txHash = firstSuccessResult.data
            wallet.addOutgoingTransaction(
                transactionData = transactionData,
                txHash = txHash,
                hashToLowercase = false,
            )

            return Result.Success(TransactionSendResult(txHash))
        }

        val error = sendResults
            .filterIsInstance<Result.Failure>()
            .firstOrNull()
            ?.error
            ?: BlockchainSdkError.FailedToSendException
        return Result.Failure(error)
    }

    override suspend fun getFee(amount: Amount, destination: String): Result<TransactionFee> {
        val ownerAccountInfo = getOwnerAccountInfo(amount)?.successOr { return it }
        val networkFee = getNetworkFee(amount, destination, ownerAccountInfo).successOr { return it }

        return Result.Success(
            data = TransactionFee.Single(
                Fee.Common(Amount(networkFee, wallet.blockchain)),
            ),
        )
    }

    override suspend fun getFee(transactionData: TransactionData): Result<TransactionFee> {
        if (transactionData is TransactionData.Uncompiled && transactionData.isNFTTransfer()) {
            val route = routeNFT(transactionData).successOr { return it }
            if (route is SolanaNFTTransferRoute.Program) return getNFTFee(route)
        }

        val transactionWithSignaturePlaceholder =
            ((transactionData as? TransactionData.Compiled)?.value as? TransactionData.Compiled.Data.Bytes)?.data

        val messageBytes = transactionWithSignaturePlaceholder?.let {
            SolanaTransactionHelper.extractMessage(it)
        }

        if (messageBytes != null) {
            val networkFee = getNetworkFee(messageBytes).successOr { return it }
            return Result.Success(
                data = TransactionFee.Single(
                    Fee.Common(Amount(networkFee, wallet.blockchain)),
                ),
            )
        } else {
            return super.getFee(transactionData)
        }
    }

    suspend fun handleLargeLegacyTransaction(signer: TransactionSigner, legacyTransaction: ByteArray): Result<Unit> =
        withContext(Dispatchers.IO) {
            solanaTransactionSizeReducer.process(
                signer = signer,
                rawTransaction = legacyTransaction,
            )
        }

    private suspend fun getOwnerAccountInfo(
        amount: Amount,
    ): Result<Pair<SolanaSplAccountInfo, SolanaTokenProgram.ID>>? {
        return if (amount.type is AmountType.Token) {
            val mint = PublicKey(amount.type.token.contractAddress)
            tokenAccountInfoFinder.getTokenAccountInfoAndTokenProgramId(
                account = account,
                mint = mint,
            )
        } else {
            null
        }
    }

    private suspend fun getNetworkFee(
        amount: Amount,
        destination: String,
        ownerAccountInfo: Pair<SolanaSplAccountInfo, SolanaTokenProgram.ID>?,
    ): Result<BigDecimal> {
        val transaction = transactionBuilder.buildUnsignedTransaction(
            destinationAddress = destination,
            amount = amount,
            ownerAccountInfo = ownerAccountInfo,
        ).successOr { return it }
        val result = multiNetworkProvider.performRequest {
            getFeeForMessage(transaction)
        }.successOr { return it }

        return Result.Success(result.value.let(SolanaValueConverter::toSol))
    }

    private suspend fun getNetworkFee(transaction: ByteArray): Result<BigDecimal> {
        val result = multiNetworkProvider.performRequest {
            getFeeForMessage(transaction)
        }.successOr { return it }

        return Result.Success(result.value.let(SolanaValueConverter::toSol))
    }

    private suspend fun getAccountCreationRent(
        amount: Amount,
        destination: String,
        ownerAccountInfo: Pair<SolanaSplAccountInfo, SolanaTokenProgram.ID>?,
    ): Result<BigDecimal> {
        val destinationAccount = PublicKey(destination)

        return when (amount.type) {
            is AmountType.Coin -> {
                getCoinAccountCreationRent(amount, destinationAccount)
            }
            is AmountType.Token -> {
                val mint = PublicKey(amount.type.token.contractAddress)
                requireNotNull(ownerAccountInfo) { "request getTokenAccountInfoAndTokenProgramId for owner before" }
                getTokenAccountCreationRent(mint, destinationAccount, ownerAccountInfo)
            }
            else -> Result.Failure(UnsupportedOperation())
        }
    }

    private suspend fun getCoinAccountCreationRent(amount: Amount, destinationAccount: PublicKey): Result<BigDecimal> {
        val amountValue = amount.value
            ?: return Result.Failure(BlockchainSdkError.NPError("amountValue"))

        multiNetworkProvider.performRequest {
            getAccountInfoIfExist(destinationAccount)
        }.successOr { failure ->
            return if (failure.error is BlockchainSdkError.AccountNotFound) {
                getCoinAccountCreationRent(amountValue)
            } else {
                failure
            }
        }

        return Result.Success(BigDecimal.ZERO)
    }

    private suspend fun getCoinAccountCreationRent(balance: BigDecimal): Result<BigDecimal> {
        val balanceForRentExemption = getMinimalBalanceForRentExemptionInSol(MIN_ACCOUNT_DATA_SIZE)
            .successOr { return it }

        val rent = if (balance >= balanceForRentExemption) {
            BigDecimal.ZERO
        } else {
            balanceForRentExemption
        }

        return Result.Success(rent)
    }

    private suspend fun getTokenAccountCreationRent(
        mint: PublicKey,
        destinationAccount: PublicKey,
        ownerAccountInfo: Pair<SolanaSplAccountInfo, SolanaTokenProgram.ID>,
    ): Result<BigDecimal> {
        // own user account
        val (sourceTokenAccountInfo, programId) = ownerAccountInfo.first to ownerAccountInfo.second
        tokenAccountInfoFinder.getTokenAccountInfoIfExist(
            account = destinationAccount,
            mint = mint,
            programId = programId,
        ).successOr { failure ->
            return if (failure.error is BlockchainSdkError.AccountNotFound) {
                getTokenAccountCreationRent(sourceTokenAccountInfo)
            } else {
                failure
            }
        }

        return Result.Success(BigDecimal.ZERO)
    }

    private suspend fun getTokenAccountCreationRent(sourceTokenAccountInfo: SolanaSplAccountInfo): Result<BigDecimal> {
        val sourceTokenAccountSize = requireNotNull(sourceTokenAccountInfo.value.data?.space) {
            "Source token account data must not be null"
        }
        val rent = getMinimalBalanceForRentExemptionInSol(sourceTokenAccountSize.toLong())
            .successOr { return it }

        return Result.Success(rent)
    }

    /**
     * A swap screen quotes every provider in parallel and re-quotes on each keystroke, and every resolution polls
     * several providers, so the answer is shared between concurrent callers. It is kept only long enough to answer
     * that burst: the mint can switch to a scheduled multiplier at any moment.
     */
    override suspend fun getScaledUiAmountMultiplier(token: Token): Result<BigDecimal?> =
        scaledUiAmountMultiplierMutexes.getOrPut(token.contractAddress) { Mutex() }.withLock {
            val now = SystemClock.elapsedRealtime()
            scaledUiAmountMultipliers[token.contractAddress]
                ?.takeIf { now < it.expiresAt }
                ?.let { return@withLock it.result }

            val result = resolveVerifiedScaledUiAmountMultiplier(token)
            scaledUiAmountMultipliers[token.contractAddress] =
                CachedScaledUiAmountMultiplier(result, now + SCALED_UI_AMOUNT_MULTIPLIER_TTL_MS)
            result
        }

    /**
     * The mint alone tells whether the token is scaled, so a plain token never needs the owner's token account -
     * which may not exist yet. A scaled one is checked against the balance, as a transfer does.
     */
    private suspend fun resolveVerifiedScaledUiAmountMultiplier(token: Token): Result<BigDecimal?> {
        val multiplier = transactionBuilder.resolveScaledUiAmountMultiplier(token)
            .successOr { return it }
            ?: return Result.Success(null)

        // Nothing can be spent from an empty balance, and the owner may have no token account to check against yet.
        if (wallet.getTokenAmount(token)?.value?.signum() == 0) return Result.Success(multiplier)

        val (sourceAccountInfo, _) = tokenAccountInfoFinder.getTokenAccountInfoAndTokenProgramId(
            account = account,
            mint = PublicKey(token.contractAddress),
        ).successOr { return it }

        if (!transactionBuilder.isMultiplierConsistentWithBalance(multiplier, sourceAccountInfo)) {
            return Result.Failure(BlockchainSdkError.Solana.ScaledUiAmountMultiplierBalanceMismatch)
        }

        return Result.Success(multiplier)
    }

    override suspend fun minimalBalanceForRentExemption(): Result<BigDecimal> {
        return getMinimalBalanceForRentExemptionInSol(accountSize)
    }

    // FIXME: The rent calculation is based on hardcoded values that may be changed in the future
    override suspend fun rentAmount(): BigDecimal {
        val accountSizeWithMetadata = (accountSize + ACCOUNT_METADATA_SIZE).toBigDecimal()
        val rentPerEpoch = determineRentPerEpoch(multiNetworkProvider.currentProvider).toBigDecimal()

        return accountSizeWithMetadata
            .multiply(rentPerEpoch)
            .let(SolanaValueConverter::toSol)
    }

    private suspend fun getMinimalBalanceForRentExemptionInSol(accountSize: Long): Result<BigDecimal> {
        return multiNetworkProvider.performRequest {
            minimalBalanceForRentExemption(accountSize)
        }
            .map(SolanaValueConverter::toSol)
    }

    private fun determineRentPerEpoch(provider: SolanaNetworkService): Double = when (provider.endpoint) {
        Cluster.TESTNET.endpoint -> RENT_PER_EPOCH_IN_LAMPORTS
        Cluster.DEVNET.endpoint -> RENT_PER_EPOCH_IN_LAMPORTS_DEV_NET
        else -> RENT_PER_EPOCH_IN_LAMPORTS
    }

    private fun TransactionData.isNFTTransfer(): Boolean = this is TransactionData.Uncompiled &&
        extras is SolanaNFTTransferExtras

    private suspend fun routeNFT(transactionData: TransactionData.Uncompiled): Result<SolanaNFTTransferRoute> {
        val assetAddress = (transactionData.amount.type as? AmountType.Token)?.token?.contractAddress
            ?: return Result.Failure(BlockchainSdkError.Solana.NFTUnsupportedAsset)
        return nftTransferBuilder.route(assetAddress, transactionData.destinationAddress)
    }

    private suspend fun buildNFTTransaction(route: SolanaNFTTransferRoute.Program): Result<SolanaTransaction> =
        transactionBuilder.buildUnsignedTransaction(
            instructions = route.instructions,
            computeUnitLimit = route.computeUnitLimit,
            computeUnitPrice = SolanaTransactionBuilder.DEFAULT_CU_PRICE,
        )

    private suspend fun sendNFT(
        transactionData: TransactionData.Uncompiled,
        route: SolanaNFTTransferRoute.Program,
        signer: TransactionSigner,
        onSigned: () -> Unit,
    ): Result<TransactionSendResult> {
        val transaction = transactionBuilder.buildTransactionWithoutBlockhash(
            instructions = route.instructions,
            computeUnitLimit = route.computeUnitLimit,
            computeUnitPrice = SolanaTransactionBuilder.DEFAULT_CU_PRICE,
        )

        val result = signAndSend(
            transaction = transaction,
            transactionData = transactionData,
            signer = signer,
            onSigned = onSigned,
        )
        return when (result) {
            is Result.Success -> result
            is Result.Failure -> if (route.isCore) {
                Result.Failure(SolanaNFTErrorMapper.mapCoreError(result.error))
            } else {
                result
            }
        }
    }

    private suspend fun getNFTFee(route: SolanaNFTTransferRoute.Program): Result<TransactionFee> {
        val transaction = buildNFTTransaction(route).successOr { return it }
        val networkFeeLamports = multiNetworkProvider.performRequest { getFeeForMessage(transaction) }
            .successOr { return it }
            .value
        val rentLamports = route.createdAccountSpaces.sumOf { space ->
            nftNetworkService.rentExemption(space).successOr { return it }
        }
        val fee = SolanaValueConverter.toSol(networkFeeLamports + rentLamports)
        return Result.Success(TransactionFee.Single(Fee.Common(Amount(fee, wallet.blockchain))))
    }

    private fun <T> List<T>.dropFirstIfNeeded(condition: Boolean) = if (condition) drop(1) else this

    private class CachedScaledUiAmountMultiplier(val result: Result<BigDecimal?>, val expiresAt: Long)

    private companion object {
        const val MIN_ACCOUNT_DATA_SIZE = 0L
        const val BLOCKHASH_LENGTH = 32

        const val ACCOUNT_METADATA_SIZE = 128L
        const val RENT_PER_EPOCH_IN_LAMPORTS = 19.055441478439427
        const val RENT_PER_EPOCH_IN_LAMPORTS_DEV_NET = 0.359375

        // delay between SPLIT transaction (if any) and other (usually UNSTAKE)
        // SPLIT transaction is not executed immediately, so we should wait for 15 seconds to send UNSTAKE transactions
        const val DELAY_AFTER_SPLIT_TRANSACTION = 15000L

        const val SCALED_UI_AMOUNT_MULTIPLIER_TTL_MS = 5_000L
    }
}