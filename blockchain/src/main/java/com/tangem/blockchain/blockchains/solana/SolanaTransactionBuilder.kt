package com.tangem.blockchain.blockchains.solana

import com.tangem.blockchain.blockchains.solana.solanaj.core.SolanaTransaction
import com.tangem.blockchain.blockchains.solana.solanaj.core.createAssociatedSolanaTokenAddress
import com.tangem.blockchain.blockchains.solana.solanaj.model.SolanaSplAccountInfo
import com.tangem.blockchain.blockchains.solana.solanaj.program.SolanaAssociatedTokenProgram
import com.tangem.blockchain.blockchains.solana.solanaj.program.SolanaComputeBudgetProgram
import com.tangem.blockchain.blockchains.solana.solanaj.program.SolanaTokenProgram
import com.tangem.blockchain.collectibles.providers.solana.GachaVaultProgram
import com.tangem.blockchain.common.Amount
import com.tangem.blockchain.common.AmountType
import com.tangem.blockchain.common.BlockchainSdkError
import com.tangem.blockchain.common.Token
import com.tangem.blockchain.common.di.DepsContainer
import com.tangem.blockchain.extensions.Result
import com.tangem.blockchain.extensions.SimpleResult
import com.tangem.blockchain.extensions.successOr
import com.tangem.blockchain.network.MultiNetworkProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.p2p.solanaj.core.PublicKey
import org.p2p.solanaj.core.TransactionInstruction
import org.p2p.solanaj.programs.Program
import org.p2p.solanaj.programs.SystemProgram
import java.math.BigDecimal

internal class SolanaTransactionBuilder(
    private val account: PublicKey,
    private val multiNetworkProvider: MultiNetworkProvider<SolanaNetworkService>,
) {

    private val multiplierResolver = SolanaScaledUiAmountMultiplierResolver(multiNetworkProvider)

    private val supportedProgramIds = listOf(
        Program.Id.system,
        GachaVaultProgram.MAINNET.programId,
    ).map { it.toBase58() }

    suspend fun buildUnsignedTransaction(
        destinationAddress: String,
        amount: Amount,
        ownerAccountInfo: Pair<SolanaSplAccountInfo, SolanaTokenProgram.ID>?,
    ): Result<SolanaTransaction> {
        val transaction = buildTransactionWithoutBlockhash(destinationAddress, amount, ownerAccountInfo)
            .successOr { return it }
        return setLatestBlockhash(transaction)
    }

    suspend fun buildTransactionWithoutBlockhash(
        destinationAddress: String,
        amount: Amount,
        ownerAccountInfo: Pair<SolanaSplAccountInfo, SolanaTokenProgram.ID>?,
    ): Result<SolanaTransaction> {
        val amountToSend = amount.value ?: return Result.Failure(BlockchainSdkError.FailedToBuildTx)

        return when (amount.type) {
            is AmountType.Coin -> buildUnsignedCoinTransaction(
                destinationAddress = destinationAddress,
                amount = amountToSend,
            )
            is AmountType.Token -> buildUnsignedTokenTransaction(
                destinationAddress = destinationAddress,
                amount = amountToSend,
                token = amount.type.token,
                ownerAccountInfo = ownerAccountInfo,
            )
            else -> Result.Failure(BlockchainSdkError.UnsupportedOperation())
        }
    }

    suspend fun buildUnsignedTransaction(
        instructions: List<TransactionInstruction>,
        computeUnitLimit: Int,
        computeUnitPrice: Long,
    ): Result<SolanaTransaction> {
        return setLatestBlockhash(buildTransactionWithoutBlockhash(instructions, computeUnitLimit, computeUnitPrice))
    }

    fun buildTransactionWithoutBlockhash(
        instructions: List<TransactionInstruction>,
        computeUnitLimit: Int,
        computeUnitPrice: Long,
    ): SolanaTransaction = SolanaTransaction(account).apply {
        addInstruction(SolanaComputeBudgetProgram.setComputeUnitPrice(microLamports = computeUnitPrice))
        addInstruction(SolanaComputeBudgetProgram.setComputeUnitLimit(units = computeUnitLimit))
        instructions.forEach(::addInstruction)
    }

    suspend fun setLatestBlockhash(transaction: SolanaTransaction): Result<SolanaTransaction> {
        val recentBlockHash = multiNetworkProvider.performRequest { getLatestBlockhashInfo() }
            .successOr { return it }
            .blockhash
        transaction.setRecentBlockHash(recentBlockHash)
        return Result.Success(transaction)
    }

    fun buildUnsignedTransaction(builtTransaction: ByteArray): SolanaTransaction {
        return SolanaTransaction(account).apply {
            setSerializedMessage(builtTransaction)
        }
    }

    private fun buildUnsignedCoinTransaction(
        destinationAddress: String,
        amount: BigDecimal,
    ): Result<SolanaTransaction> {
        val destinationAccount = PublicKey(destinationAddress)
        val lamports = SolanaValueConverter.toLamports(amount)

        return Result.Success(
            buildTransactionWithoutBlockhash(
                instructions = listOf(SystemProgram.transfer(account, destinationAccount, lamports)),
                computeUnitLimit = DEFAULT_CU_LIMIT,
                computeUnitPrice = DEFAULT_CU_PRICE,
            ),
        )
    }

    private suspend fun buildUnsignedTokenTransaction(
        destinationAddress: String,
        amount: BigDecimal,
        token: Token,
        ownerAccountInfo: Pair<SolanaSplAccountInfo, SolanaTokenProgram.ID>?,
    ): Result<SolanaTransaction> {
        val destinationAccount = PublicKey(destinationAddress)
        val mint = PublicKey(token.contractAddress)
        if (ownerAccountInfo == null) {
            return Result.Failure(BlockchainSdkError.Solana.OwnerAccountShouldBeNotNull)
        }
        val (tokenInfo, tokenProgramId) = ownerAccountInfo.first to ownerAccountInfo.second

        val destinationAssociatedAccount = getDestinationAssociatedSolanaTokenAddressIfNeeded(
            destinationAccount,
            mint,
            tokenProgramId,
        ).getOrElse {
            return Result.Failure(BlockchainSdkError.Solana.FailedToCreateAssociatedAccount)
        }

        if (tokenInfo.associatedPubK == destinationAssociatedAccount) {
            return Result.Failure(BlockchainSdkError.Solana.SameSourceAndDestinationAddress)
        }

        val adjustedAmount = adjustAmountForScaledUi(
            token = token,
            uiAmount = amount,
            tokenProgramId = tokenProgramId,
            sourceAccountInfo = tokenInfo,
        ).successOr { return it }

        val transaction = SolanaTransaction(account).apply {
            addInstructions(
                tokenProgramId = tokenProgramId,
                mint = mint,
                destinationAssociatedAccount = destinationAssociatedAccount,
                destinationAccount = destinationAccount,
                sourceAssociatedAccount = tokenInfo.associatedPubK,
                token = token,
                amount = adjustedAmount,
            ).successOr { return Result.Failure(it.error) }
        }

        return Result.Success(transaction)
    }

    internal suspend fun getDestinationAssociatedSolanaTokenAddressIfNeeded(
        destinationAccount: PublicKey,
        mint: PublicKey,
        tokenProgramId: SolanaTokenProgram.ID,
    ): kotlin.Result<PublicKey> {
        val accountInfo = multiNetworkProvider.performRequest {
            getTokenAccountInfoIfExist(destinationAccount)
        }.successOr {
            if (it.error is BlockchainSdkError.AccountNotFound) {
                // 1. create token account if it's not exist
                return createAssociatedSolanaTokenAddress(
                    account = destinationAccount,
                    mint = mint,
                    tokenProgramId = tokenProgramId,
                )
            } else {
                return kotlin.Result.failure(it.error)
            }
        }

        val accountData = accountInfo.value.data

        if (SolanaTokenProgram.isTokenProgram(accountInfo.value.owner) &&
            mint.toBase58() == accountData?.parsed?.info?.mint
        ) {
            // 2. detect if destination address is already a SPLToken address
            return kotlin.Result.success(destinationAccount)
        } else if (accountInfo.value.owner in supportedProgramIds) {
            // 3. if not and owner is one of the supported programs -> create spl address
            return createAssociatedSolanaTokenAddress(
                account = destinationAccount,
                mint = mint,
                tokenProgramId = tokenProgramId,
            )
        }

        return kotlin.Result.failure(BlockchainSdkError.Solana.UnknownDestinationAddress)
    }

    @Suppress("LongParameterList")
    private suspend fun SolanaTransaction.addInstructions(
        tokenProgramId: SolanaTokenProgram.ID,
        mint: PublicKey,
        destinationAssociatedAccount: PublicKey,
        destinationAccount: PublicKey,
        sourceAssociatedAccount: PublicKey,
        token: Token,
        amount: BigDecimal,
    ): SimpleResult {
        val isDestinationAccountExists = isTokenAccountExist(destinationAssociatedAccount)
            .successOr { return SimpleResult.Failure(it.error) }

        SolanaComputeBudgetProgram.setComputeUnitPrice(
            microLamports = if (isDestinationAccountExists) {
                DEFAULT_CU_PRICE
            } else {
                CREATE_NEW_ACCOUNT_CU_PRICE
            },
        ).let(::addInstruction)

        SolanaComputeBudgetProgram.setComputeUnitLimit(
            units = if (isDestinationAccountExists) {
                DEFAULT_CU_LIMIT
            } else {
                CREATE_NEW_ACCOUNT_CU_LIMIT
            },
        ).let(::addInstruction)

        if (!isDestinationAccountExists) {
            // Six accounts: the solanaj builder adds the rent sysvar, which the gasless service refuses to sponsor
            SolanaAssociatedTokenProgram.createIdempotentInstruction(
                payer = account,
                associatedAccount = destinationAssociatedAccount,
                owner = destinationAccount,
                mint = mint,
                tokenProgramId = tokenProgramId,
            ).let(::addInstruction)
        }

        SolanaTokenProgram.createTransferCheckedInstruction(
            source = sourceAssociatedAccount,
            destination = destinationAssociatedAccount,
            amount = SolanaValueConverter.toLamports(token, amount),
            owner = account,
            decimals = token.decimals.toByte(),
            tokenMint = mint,
            programId = tokenProgramId,
        ).let(::addInstruction)

        return SimpleResult.Success
    }

    private suspend fun isTokenAccountExist(associatedAccount: PublicKey): Result<Boolean> {
        return withContext(Dispatchers.IO) {
            val infoResult = multiNetworkProvider.performRequest {
                getTokenAccountInfoIfExist(associatedAccount)
            }

            when {
                infoResult is Result.Failure && infoResult.error is BlockchainSdkError.AccountNotFound -> {
                    Result.Success(data = false)
                }
                infoResult is Result.Failure -> {
                    Result.Failure(infoResult.error)
                }
                else -> {
                    Result.Success(data = true)
                }
            }
        }
    }

    private suspend fun adjustAmountForScaledUi(
        token: Token,
        uiAmount: BigDecimal,
        tokenProgramId: SolanaTokenProgram.ID,
        sourceAccountInfo: SolanaSplAccountInfo,
    ): Result<BigDecimal> {
        if (tokenProgramId != SolanaTokenProgram.ID.TOKEN_2022) return Result.Success(uiAmount)

        val multiplier = resolveScaledUiAmountMultiplier(token)
            .successOr { return it }
            ?: return Result.Success(uiAmount)

        // The multiplier scales the amount the card signs, so it is only trusted as far as it agrees with the
        // balance shown to the user. See [SolanaScaledUiAmount].
        if (!isMultiplierConsistentWithBalance(multiplier, sourceAccountInfo)) {
            return Result.Failure(BlockchainSdkError.Solana.ScaledUiAmountMultiplierBalanceMismatch)
        }

        return Result.Success(
            SolanaScaledUiAmount.unscale(uiAmount = uiAmount, multiplier = multiplier, decimals = token.decimals),
        )
    }

    /**
     * Returns the multiplier the mint of [token] declares, or `null` when the shown and on-chain amounts coincide.
     * The value is corroborated by several providers but not yet checked against a balance.
     */
    suspend fun resolveScaledUiAmountMultiplier(token: Token): Result<BigDecimal?> {
        if (!DepsContainer.blockchainFeatureToggles.isSolanaScaledUiAmountEnabled) return Result.Success(null)

        val multiplier = multiplierResolver.resolve(token.contractAddress)
            .successOr { return it }
            ?: return Result.Success(null)

        if (multiplier <= BigDecimal.ZERO) {
            return Result.Failure(BlockchainSdkError.FailedToBuildTx)
        }

        if (multiplier.compareTo(BigDecimal.ONE) == 0) return Result.Success(null)

        return Result.Success(multiplier)
    }

    fun isMultiplierConsistentWithBalance(multiplier: BigDecimal, sourceAccountInfo: SolanaSplAccountInfo): Boolean {
        val tokenAmount = sourceAccountInfo.value.data
            ?.parsed
            ?.info
            ?.tokenAmount
            ?: return false
        val rawBalance = tokenAmount.amount?.toBigDecimalOrNull() ?: return false
        val uiBalance = tokenAmount.uiAmountString?.toBigDecimalOrNull()
            ?: tokenAmount.uiAmount?.toBigDecimal()
            ?: return false

        return SolanaScaledUiAmount.isMultiplierConsistentWithBalance(
            multiplier = multiplier,
            rawBalance = rawBalance,
            uiBalance = uiBalance,
            decimals = tokenAmount.decimals,
        )
    }

    companion object {
        const val DEFAULT_CU_LIMIT = 200_000
        const val CREATE_NEW_ACCOUNT_CU_LIMIT = 400_000

        const val DEFAULT_CU_PRICE = 1_000_000L
        const val CREATE_NEW_ACCOUNT_CU_PRICE = 500_000L
    }
}