package com.tangem.blockchain.collectibles

import com.tangem.blockchain.blockchains.solana.gasless.SolanaGaslessInstructionRule
import com.tangem.blockchain.blockchains.solana.gasless.SolanaGaslessSignedTransaction
import com.tangem.blockchain.collectibles.models.CollectiblesVault
import com.tangem.blockchain.collectibles.models.CollectiblesVaultUsdc
import com.tangem.blockchain.common.BlockchainSdkError
import com.tangem.blockchain.common.TransactionData
import com.tangem.blockchain.common.transaction.TransactionSendResult
import com.tangem.blockchain.extensions.Result
import java.math.BigDecimal

/** No-op provider for every blockchain the gacha program is not deployed on. */
internal object DefaultCollectiblesVaultProvider : CollectiblesVaultProvider {

    override fun isCollectiblesVaultSupported(): Boolean = false

    override fun getCollectiblesVaultAddress(): Result<String> = unsupported()

    override suspend fun isCollectiblesVaultInitialized(): Result<Boolean> = unsupported()

    override suspend fun getCollectiblesVault(): Result<CollectiblesVault?> = unsupported()

    override suspend fun getCollectiblesVaultUsdc(): Result<CollectiblesVaultUsdc> = unsupported()

    override suspend fun getCollectiblesVaultTokenBalance(mint: String): Result<BigDecimal> = unsupported()

    override suspend fun buildInitCollectiblesVault(
        sessionKey: String,
        perSpinCap: Long,
        dailyCap: Long,
    ): Result<TransactionData.Compiled> = unsupported()

    override suspend fun buildUpdateCollectiblesVault(
        sessionKey: String?,
        perSpinCap: Long?,
        dailyCap: Long?,
    ): Result<TransactionData.Compiled> = unsupported()

    override suspend fun buildWithdrawCollectiblesVault(
        mint: String,
        recipient: String,
        amount: Long,
    ): Result<TransactionData.Compiled> = unsupported()

    override suspend fun sendPurchasePack(
        sessionKey: String,
        amount: Long,
        feeAmount: Long,
        memo: String,
        signer: suspend (message: ByteArray) -> Result<ByteArray>,
    ): Result<TransactionSendResult> = unsupported()

    override suspend fun signGaslessPurchasePack(
        sessionKey: String,
        amount: Long,
        feeAmount: Long,
        memo: String,
        feePayer: String,
        signer: suspend (message: ByteArray) -> Result<ByteArray>,
    ): Result<SolanaGaslessSignedTransaction> = unsupported()

    override fun getGaslessInstructionRules(): List<SolanaGaslessInstructionRule> = emptyList()

    private fun unsupported(): Result.Failure = Result.Failure(
        BlockchainSdkError.UnsupportedOperation("Gacha vault is not supported for this blockchain"),
    )
}