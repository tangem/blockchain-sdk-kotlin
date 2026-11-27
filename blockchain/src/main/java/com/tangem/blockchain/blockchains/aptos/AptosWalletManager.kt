package com.tangem.blockchain.blockchains.aptos

import com.tangem.blockchain.blockchains.aptos.models.AptosAccountInfo
import com.tangem.blockchain.blockchains.aptos.models.AptosTransactionInfo
import com.tangem.blockchain.blockchains.aptos.network.AptosNetworkService
import com.tangem.blockchain.blockchains.aptos.network.response.AptosResource
import com.tangem.blockchain.common.*
import com.tangem.blockchain.common.logging.Logger
import com.tangem.blockchain.common.transaction.Fee
import com.tangem.blockchain.common.transaction.TransactionFee
import com.tangem.blockchain.common.transaction.TransactionSendResult
import com.tangem.blockchain.extensions.Result
import com.tangem.blockchain.extensions.successOr
import com.tangem.common.CompletionResult
import com.tangem.common.extensions.toHexString
import java.math.BigDecimal
import org.joda.time.DateTime

internal class AptosWalletManager(
    wallet: Wallet,
    private val networkService: AptosNetworkService,
) : WalletManager(wallet) {

    override val currentHost: String get() = networkService.baseUrl

    private val txBuilder = AptosTransactionBuilder(wallet)
    private var sequenceNumber: Long = 0

    override suspend fun updateInternal() {
        when (val result = networkService.getAccountInfo(wallet.address)) {
            is Result.Success -> updateWallet(result.data)
            is Result.Failure -> updateError(result.error)
        }
    }

    override suspend fun getFee(amount: Amount, destination: String): Result<TransactionFee> {
        val gasUnitPrice = networkService.getGasUnitPrice()
            .successOr { return it }

        val transaction = createTransactionInfo(destination, amount, gasUnitPrice)

        val usedGasPriceUnit = when (val result = networkService.calculateUsedGasPriceUnit(transaction)) {
            is Result.Success -> result.data
            is Result.Failure -> {
                if (!isBalanceBelowFee(gasUnitPrice, TRANSFER_TO_EXISTING_ACCOUNT_GAS_UNITS)) return result
                TRANSFER_TO_EXISTING_ACCOUNT_GAS_UNITS
            }
        }

        val gasLimit = usedGasPriceUnit * SUCCESS_TRANSACTION_SAFE_FACTOR
        return Result.Success(
            data = TransactionFee.Single(
                Fee.Aptos(
                    amount = amount.copy(value = calculateFeeValue(gasUnitPrice, gasLimit)),
                    gasUnitPrice = gasUnitPrice,
                    gasLimit = gasLimit.toLong(),
                ),
            ),
        )
    }

    override suspend fun send(
        transactionData: TransactionData,
        signer: TransactionSigner,
        onSigned: () -> Unit,
    ): Result<TransactionSendResult> {
        val expirationTimestamp = createExpirationTimestamp()

        val rawTx = txBuilder.buildForSign(
            sequenceNumber = sequenceNumber,
            transactionData = transactionData,
            expirationTimestamp = expirationTimestamp,
        )

        return when (val signingResult = signer.sign(rawTx, wallet.publicKey)) {
            is CompletionResult.Failure -> Result.fromTangemSdkError(signingResult.error)
            is CompletionResult.Success -> {
                onSigned()

                val hash = txBuilder.buildForSend(
                    sequenceNumber = sequenceNumber,
                    transactionData = transactionData,
                    expirationTimestamp = expirationTimestamp,
                    signature = signingResult.data,
                )

                when (val result = networkService.submitTransaction(hash)) {
                    is Result.Failure -> Result.Failure(result.error)
                    is Result.Success -> {
                        val txHash = result.data
                        wallet.addOutgoingTransaction(transactionData = transactionData, txHash = txHash)
                        Result.Success(TransactionSendResult(txHash))
                    }
                }
            }
        }
    }

    private fun updateWallet(info: AptosAccountInfo) {
        if (info.sequenceNumber != sequenceNumber) {
            wallet.recentTransactions.forEach { it.status = TransactionStatus.Confirmed }
        }

        wallet.setCoinValue(value = info.balance.movePointLeft(wallet.blockchain.decimals()))
        wallet.updateAptosTokens(info.tokens)

        sequenceNumber = info.sequenceNumber
    }

    private fun updateError(error: BlockchainError) {
        Logger.e(this::class.java.simpleName, error.customMessage)
        if (error is BlockchainSdkError) throw error
    }

    private fun Wallet.updateAptosTokens(tokens: List<AptosResource.TokenResource>) {
        cardTokens
            .mapNotNull { cardToken ->
                val token = tokens.firstOrNull { it.contractAddress == cardToken.contractAddress }
                if (token != null) {
                    token.balance.movePointLeft(cardToken.decimals) to cardToken
                } else {
                    null
                }
            }
            .forEach { addTokenValue(value = it.first, token = it.second) }
    }

    /**
     * Nodes refuse to simulate a transfer from a balance that cannot cover the gas. A fee is still returned then, so
     * the send is blocked by the balance validation instead of failing on the fee load. Below that balance the
     * fallback fee can never be signed, while above it a refused simulation is a real error: some nodes check the
     * balance against the max gas of the simulation and refuse wallets that can pay the actual fee.
     */
    private fun isBalanceBelowFee(gasUnitPrice: Long, usedGasUnits: Long): Boolean {
        val balance = wallet.amounts[AmountType.Coin]?.value ?: return false
        return balance < calculateFeeValue(gasUnitPrice, usedGasUnits * SUCCESS_TRANSACTION_SAFE_FACTOR)
    }

    private fun calculateFeeValue(gasUnitPrice: Long, gasLimit: Double): BigDecimal {
        return BigDecimal(gasUnitPrice * gasLimit).movePointLeft(wallet.blockchain.decimals())
    }

    private fun createTransactionInfo(destination: String, amount: Amount, gasUnitPrice: Long): AptosTransactionInfo {
        return AptosTransactionInfo(
            sequenceNumber = sequenceNumber,
            publicKey = wallet.publicKey.blockchainKey.toHexString(),
            sourceAddress = wallet.address,
            destinationAddress = destination,
            amount = amount.longValue ?: 0L,
            gasUnitPrice = gasUnitPrice,
            expirationTimestamp = createExpirationTimestamp(),
        )
    }

    private fun createExpirationTimestamp(): Long {
        return DateTime.now()
            .plusMinutes(TRANSACTION_LIFETIME_IN_MIN)
            .millis
            .div(other = 1000)
    }

    private companion object {
        const val TRANSACTION_LIFETIME_IN_MIN = 5
        const val SUCCESS_TRANSACTION_SAFE_FACTOR = 1.5

        /** Gas of a transfer to an existing account, measured on mainnet */
        const val TRANSFER_TO_EXISTING_ACCOUNT_GAS_UNITS = 62L
    }
}