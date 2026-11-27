package com.tangem.blockchain.collectibles.providers.solana

import com.tangem.blockchain.blockchains.solana.SolanaTransactionBuilder
import com.tangem.blockchain.blockchains.solana.SolanaNetworkService
import com.tangem.blockchain.blockchains.solana.SolanaTransactionHelper
import com.tangem.blockchain.blockchains.solana.gasless.SolanaGaslessInstructionRule
import com.tangem.blockchain.blockchains.solana.gasless.SolanaGaslessSignedTransaction
import com.tangem.blockchain.blockchains.solana.solanaj.core.SolanaTransaction
import com.tangem.blockchain.blockchains.solana.solanaj.program.SolanaAssociatedTokenProgram
import com.tangem.blockchain.blockchains.solana.solanaj.program.SolanaMemoProgram
import com.tangem.blockchain.blockchains.solana.solanaj.program.SolanaTokenProgram
import com.tangem.blockchain.collectibles.CollectiblesVaultProvider
import com.tangem.blockchain.collectibles.models.CollectiblesVault
import com.tangem.blockchain.collectibles.models.CollectiblesVaultUsdc
import com.tangem.blockchain.collectibles.providers.solana.instruction.GachaInitVaultInstruction
import com.tangem.blockchain.collectibles.providers.solana.instruction.GachaPurchasePackInstruction
import com.tangem.blockchain.collectibles.providers.solana.instruction.GachaUpdateVaultInstruction
import com.tangem.blockchain.collectibles.providers.solana.instruction.GachaWithdrawTokenInstruction
import com.tangem.blockchain.collectibles.providers.solana.model.GachaConfig
import com.tangem.blockchain.collectibles.providers.solana.model.GachaConfigParser
import com.tangem.blockchain.collectibles.providers.solana.model.GachaVaultParser
import com.tangem.blockchain.common.BlockchainSdkError
import com.tangem.blockchain.common.TransactionData
import com.tangem.blockchain.common.transaction.TransactionSendResult
import com.tangem.blockchain.extensions.Result
import com.tangem.blockchain.extensions.decodeBase58
import com.tangem.blockchain.extensions.map
import com.tangem.blockchain.extensions.successOr
import com.tangem.blockchain.network.MultiNetworkProvider
import io.ktor.util.decodeBase64Bytes
import org.p2p.solanaj.core.PublicKey
import org.p2p.solanaj.core.TransactionInstruction
import java.math.BigDecimal

@Suppress("LargeClass")
internal class SolanaCollectiblesVaultProvider(
    private val owner: PublicKey,
    private val program: GachaVaultProgram,
    private val multiNetworkProvider: MultiNetworkProvider<SolanaNetworkService>,
) : CollectiblesVaultProvider {

    private val transactionBuilder = SolanaTransactionBuilder(
        account = owner,
        multiNetworkProvider = multiNetworkProvider,
    )

    override fun isCollectiblesVaultSupported(): Boolean = true

    override fun getCollectiblesVaultAddress(): Result<String> = when (val result = vaultAddress()) {
        is Result.Success -> Result.Success(result.data.toBase58())
        is Result.Failure -> result
    }

    override suspend fun isCollectiblesVaultInitialized(): Result<Boolean> {
        return when (val result = getCollectiblesVault()) {
            is Result.Success -> Result.Success(result.data != null)
            is Result.Failure -> result
        }
    }

    override suspend fun getCollectiblesVault(): Result<CollectiblesVault?> {
        val vault = vaultAddress().successOr { return it }
        val result = multiNetworkProvider.performRequest { getAccountInfoIfExist(vault) }

        val accountInfo = when (result) {
            is Result.Success -> result.data
            is Result.Failure -> if (result.error is BlockchainSdkError.AccountNotFound) {
                return Result.Success(null)
            } else {
                return result
            }
        }

        if (accountInfo.owner != program.programId.toBase58()) {
            return Result.Failure(BlockchainSdkError.CustomError("Vault account is not owned by the gacha program"))
        }

        val rawData = accountInfo.data.firstOrNull()
            ?: return Result.Failure(BlockchainSdkError.CustomError("Vault account has no data"))

        val parsed =
            runCatching { GachaVaultParser.parse(vault, rawData.decodeBase64Bytes()) }.getOrNull()
                ?: return Result.Failure(BlockchainSdkError.CustomError("Failed to parse vault account"))

        // The address was derived from this wallet's key, so a different owner means the account is not what
        // it claims to be. Reported rather than silently accepted.
        if (parsed.owner != owner.toBase58()) {
            return Result.Failure(BlockchainSdkError.CustomError("Vault belongs to a different owner"))
        }

        return Result.Success(parsed)
    }

    override suspend fun getCollectiblesVaultUsdc(): Result<CollectiblesVaultUsdc> {
        val vault = vaultAddress().successOr { return it }
        val mint = usdcMint().successOr { return it }
        val vaultUsdc = vaultUsdcAddress(vault = vault, mint = mint).successOr { return it }

        return Result.Success(
            CollectiblesVaultUsdc(
                address = vaultUsdc.toBase58(),
                mint = mint.toBase58(),
            ),
        )
    }

    override suspend fun getCollectiblesVaultTokenBalance(mint: String): Result<BigDecimal> {
        val vault = vaultAddress().successOr { return it }
        val mintKey = publicKey(mint).successOr { return it }
        val address = vaultUsdcAddress(vault = vault, mint = mintKey).successOr { return it }

        val account = multiNetworkProvider.performRequest { getTokenAccountInfoIfExist(address) }
            .successOr { failure ->
                return if (failure.error is BlockchainSdkError.AccountNotFound) {
                    Result.Success(BigDecimal.ZERO)
                } else {
                    failure
                }
            }

        val info = account.value.data?.parsed?.info
        val tokenAmount = info?.tokenAmount
            ?: return Result.Failure(BlockchainSdkError.CustomError("Vault ATA has no parsed token data"))

        if (info.mint != mint) {
            return Result.Failure(BlockchainSdkError.CustomError("Vault ATA holds a different mint"))
        }

        if (info.owner != vault.toBase58()) {
            return Result.Failure(BlockchainSdkError.CustomError("Vault ATA belongs to a different owner"))
        }

        return runCatching { tokenAmount.amount.toBigDecimal().movePointLeft(tokenAmount.decimals) }.fold(
            onSuccess = { Result.Success(it) },
            onFailure = { Result.Failure(BlockchainSdkError.CustomError("Failed to parse the vault token amount")) },
        )
    }

    override suspend fun buildInitCollectiblesVault(
        sessionKey: String,
        perSpinCap: Long,
        dailyCap: Long,
    ): Result<TransactionData.Compiled> {
        validateCaps(perSpinCap = perSpinCap, dailyCap = dailyCap)?.let { return it }

        val vault = vaultAddress().successOr { return it }
        val sessionPublicKey = publicKey(sessionKey).successOr { return it }

        val initVault = GachaInitVaultInstruction.create(
            programId = program.programId,
            vault = vault,
            owner = owner,
            payer = owner,
            sessionKey = sessionPublicKey,
            perSpinCap = perSpinCap,
            dailyCap = dailyCap,
        )

        val createVaultUsdc = createVaultUsdc(vault).successOr { return it }

        // Both instructions allocate an account, hence the create-an-account budget rather than the default one.
        // They are bundled rather than sent one after another so that the vault and the account it receives USDC on
        // either both exist or neither does — and because the card signs the pair exactly once.
        val transaction = transactionBuilder.buildUnsignedTransaction(
            instructions = listOf(initVault, createVaultUsdc),
            computeUnitLimit = SolanaTransactionBuilder.CREATE_NEW_ACCOUNT_CU_LIMIT,
            computeUnitPrice = SolanaTransactionBuilder.CREATE_NEW_ACCOUNT_CU_PRICE,
        ).successOr { return it }

        return Result.Success(transaction.toCompiled())
    }

    override suspend fun buildUpdateCollectiblesVault(
        sessionKey: String?,
        perSpinCap: Long?,
        dailyCap: Long?,
    ): Result<TransactionData.Compiled> {
        if (sessionKey == null && perSpinCap == null && dailyCap == null) {
            return Result.Failure(BlockchainSdkError.CustomError("Nothing to update"))
        }

        validateCapsOnUpdate(perSpinCap = perSpinCap, dailyCap = dailyCap)?.let { return it }

        val sessionPublicKey = sessionKey?.let { publicKey(it).successOr { failure -> return failure } }
        val vault = vaultAddress().successOr { return it }

        val updateVault = GachaUpdateVaultInstruction.create(
            programId = program.programId,
            vault = vault,
            owner = owner,
            sessionKey = sessionPublicKey,
            perSpinCap = perSpinCap,
            dailyCap = dailyCap,
        )

        val transaction = transactionBuilder.buildUnsignedTransaction(
            instructions = listOf(updateVault),
            computeUnitLimit = SolanaTransactionBuilder.DEFAULT_CU_LIMIT,
            computeUnitPrice = SolanaTransactionBuilder.DEFAULT_CU_PRICE,
        ).successOr { return it }

        return Result.Success(transaction.toCompiled())
    }

    override suspend fun buildWithdrawCollectiblesVault(
        mint: String,
        recipient: String,
        amount: Long,
    ): Result<TransactionData.Compiled> {
        if (amount <= 0) return Result.Failure(BlockchainSdkError.CustomError("Amount must be greater than 0"))

        val vault = vaultAddress().successOr { return it }
        val mintKey = publicKey(mint).successOr { return it }
        val vaultTokenAccount = vaultUsdcAddress(vault = vault, mint = mintKey).successOr { return it }
        val (destination, createRecipientAta) = withdrawDestination(recipient, mintKey).successOr { return it }

        if (destination == vaultTokenAccount) {
            return Result.Failure(BlockchainSdkError.CustomError("Cannot withdraw to the vault's own token account"))
        }

        val withdraw = GachaWithdrawTokenInstruction.create(
            programId = program.programId,
            vault = vault,
            owner = owner,
            source = vaultTokenAccount,
            mint = mintKey,
            destination = destination,
            amount = amount,
        )

        val isCreatingAccount = createRecipientAta != null
        val transaction = transactionBuilder.buildUnsignedTransaction(
            instructions = listOfNotNull(createRecipientAta, withdraw),
            computeUnitLimit = if (isCreatingAccount) {
                SolanaTransactionBuilder.CREATE_NEW_ACCOUNT_CU_LIMIT
            } else {
                SolanaTransactionBuilder.DEFAULT_CU_LIMIT
            },
            computeUnitPrice = if (isCreatingAccount) {
                SolanaTransactionBuilder.CREATE_NEW_ACCOUNT_CU_PRICE
            } else {
                SolanaTransactionBuilder.DEFAULT_CU_PRICE
            },
        ).successOr { return it }

        return Result.Success(transaction.toCompiled())
    }

    override suspend fun sendPurchasePack(
        sessionKey: String,
        amount: Long,
        feeAmount: Long,
        memo: String,
        signer: suspend (message: ByteArray) -> Result<ByteArray>,
    ): Result<TransactionSendResult> {
        val sessionPublicKey = publicKey(sessionKey).successOr { return it }
        val transaction = buildPurchasePack(
            sessionKey = sessionPublicKey,
            amount = amount,
            feeAmount = feeAmount,
            memo = memo,
        ).successOr { return it }

        val signature = signer(transaction.getSerializedMessage()).successOr { return it }
        val signedTransaction = SolanaTransactionHelper.putSignature(
            transaction = transaction.getUnsignedWireBytes(),
            signerPublicKey = sessionPublicKey.toByteArray(),
            signature = signature,
        ).successOr { return it }

        return multiNetworkProvider
            .performRequest { sendTransaction(signedTransaction) }
            .map(::TransactionSendResult)
    }

    override suspend fun signGaslessPurchasePack(
        sessionKey: String,
        amount: Long,
        feeAmount: Long,
        memo: String,
        feePayer: String,
        signer: suspend (message: ByteArray) -> Result<ByteArray>,
    ): Result<SolanaGaslessSignedTransaction> {
        val sessionPublicKey = publicKey(sessionKey).successOr { return it }
        val feePayerKey = publicKey(feePayer).successOr { return it }
        val transaction = buildPurchasePack(
            sessionKey = sessionPublicKey,
            amount = amount,
            feeAmount = feeAmount,
            memo = memo,
        ).successOr { return it }
        val blockhashInfo = multiNetworkProvider.performRequest { getLatestBlockhashInfo() }.successOr { return it }
        val blockhash = blockhashInfo.blockhash.decodeBase58()
            ?: return Result.Failure(BlockchainSdkError.CustomError("Blockhash is not base58"))

        val sponsored = SolanaTransactionHelper.prependFeePayer(
            transaction = transaction.getUnsignedWireBytes(),
            feePayer = feePayerKey.toByteArray(),
            recentBlockhash = blockhash,
        ).successOr { return it }
        val signature = signer(SolanaTransactionHelper.extractMessage(sponsored)).successOr { return it }
        val signed = SolanaTransactionHelper.putSignature(
            transaction = sponsored,
            signerPublicKey = sessionPublicKey.toByteArray(),
            signature = signature,
        ).successOr { return it }

        return Result.Success(SolanaGaslessSignedTransaction(signed, blockhashInfo.lastValidBlockHeight))
    }

    override fun getGaslessInstructionRules(): List<SolanaGaslessInstructionRule> = program.gaslessInstructionRules

    /** The memo is top level and precedes `purchase_pack`: the gacha counts a spin by it, not by the argument. */
    private suspend fun buildPurchasePack(
        sessionKey: PublicKey,
        amount: Long,
        feeAmount: Long,
        memo: String,
    ): Result<SolanaTransaction> {
        val chainMemo = memo + OPEN_PACK_MEMO_SUFFIX

        // An empty memo still passes on chain as ":open": the vault pays, the gacha credits no spin
        if (memo.isEmpty() || chainMemo.toByteArray(Charsets.UTF_8).size > MAX_MEMO_BYTES) {
            return Result.Failure(BlockchainSdkError.CustomError("Invalid memo"))
        }

        val config = config().successOr { return it }
        val purchasePack = purchasePackInstruction(
            config = config,
            sessionKey = sessionKey,
            amount = amount,
            feeAmount = feeAmount,
            memo = chainMemo,
        ).successOr { return it }

        return SolanaTransactionBuilder(
            account = sessionKey,
            multiNetworkProvider = multiNetworkProvider,
        ).buildUnsignedTransaction(
            instructions = listOf(
                SolanaMemoProgram.createMemoInstruction(chainMemo),
                purchasePack,
            ),
            computeUnitLimit = SolanaTransactionBuilder.DEFAULT_CU_LIMIT,
            computeUnitPrice = SolanaTransactionBuilder.DEFAULT_CU_PRICE,
        )
    }

    private fun purchasePackInstruction(
        config: GachaConfig,
        sessionKey: PublicKey,
        amount: Long,
        feeAmount: Long,
        memo: String,
    ): Result<TransactionInstruction> {
        val vault = vaultAddress().successOr { return it }
        val usdcMint = publicKey(config.usdcMint).successOr { return it }
        val gachaUsdc = publicKey(config.gachaUsdcAccount).successOr { return it }
        val feeUsdc = publicKey(config.feeUsdcAccount).successOr { return it }
        val vaultUsdc = vaultUsdcAddress(vault = vault, mint = usdcMint).successOr { return it }
        val configAddress = configAddress().successOr { return it }

        return Result.Success(
            GachaPurchasePackInstruction.create(
                programId = program.programId,
                config = configAddress,
                vault = vault,
                sessionKey = sessionKey,
                usdcMint = usdcMint,
                vaultUsdc = vaultUsdc,
                gachaUsdc = gachaUsdc,
                feeUsdc = feeUsdc,
                amount = amount,
                feeAmount = feeAmount,
                memo = memo,
            ),
        )
    }

    /**
     * Builds the idempotent creation of the vault's USDC token account.
     *
     * The card pays, and being the payer is the only signature the ATA program asks for — the vault owns the account
     * but does not authorise its creation.
     */
    private suspend fun createVaultUsdc(vault: PublicKey): Result<TransactionInstruction> {
        val mint = usdcMint().successOr { return it }
        val vaultUsdc = vaultUsdcAddress(vault = vault, mint = mint).successOr { return it }

        return Result.Success(
            SolanaAssociatedTokenProgram.createIdempotentInstruction(
                payer = owner,
                associatedAccount = vaultUsdc,
                owner = vault,
                mint = mint,
                tokenProgramId = SolanaTokenProgram.ID.TOKEN,
            ),
        )
    }

    /**
     * The `withdraw_token` destination, resolved like a regular token transfer: a ready token account of [mint] is

     * fails.
     */
    private suspend fun withdrawDestination(
        recipient: String,
        mint: PublicKey,
    ): Result<Pair<PublicKey, TransactionInstruction?>> {
        val recipientKey = publicKey(recipient).successOr { return it }
        val destination = transactionBuilder.getDestinationAssociatedSolanaTokenAddressIfNeeded(
            destinationAccount = recipientKey,
            mint = mint,
            tokenProgramId = SolanaTokenProgram.ID.TOKEN,
        ).getOrElse { error ->
            return Result.Failure(
                error as? BlockchainSdkError ?: BlockchainSdkError.CustomError(error.message.orEmpty()),
            )
        }

        // The recipient is already a token account of the mint: pay it as is, nothing to create
        if (destination == recipientKey) return Result.Success(destination to null)

        // The gasless service books the full rent for every sponsored create, an idempotent one of an existing ATA too
        when (val account = multiNetworkProvider.performRequest { getTokenAccountInfoIfExist(destination) }) {
            is Result.Success -> return Result.Success(destination to null)
            is Result.Failure -> if (account.error !is BlockchainSdkError.AccountNotFound) return account
        }

        val createAta = SolanaAssociatedTokenProgram.createIdempotentInstruction(
            payer = owner,
            associatedAccount = destination,
            owner = recipientKey,
            mint = mint,
            tokenProgramId = SolanaTokenProgram.ID.TOKEN,
        )

        return Result.Success(destination to createAta)
    }

    /** The mint comes from [config] rather than a constant, so it is whatever the program actually uses today. */
    private suspend fun usdcMint(): Result<PublicKey> {
        val usdcMint = config().successOr { return it }.usdcMint

        return runCatching { PublicKey(usdcMint) }.fold(
            onSuccess = { Result.Success(it) },
            onFailure = { Result.Failure(BlockchainSdkError.CustomError("Config holds an invalid USDC mint")) },
        )
    }

    /**
     * Neither cap updated: nothing to check, the stored pair already satisfies the invariant.
     * Both caps updated: checked against each other.
     * One cap updated: the stored pair is read, since the program checks the merged state.
     */
    private suspend fun validateCapsOnUpdate(perSpinCap: Long?, dailyCap: Long?): Result.Failure? {
        if (perSpinCap == null && dailyCap == null) return null
        if (perSpinCap != null && dailyCap != null) {
            return validateCaps(
                perSpinCap = perSpinCap,
                dailyCap = dailyCap,
            )
        }

        val stored = getCollectiblesVault().successOr { return it }
            ?: return Result.Failure(BlockchainSdkError.CustomError("Vault does not exist"))

        return validateCaps(
            perSpinCap = perSpinCap ?: stored.perSpinCap,
            dailyCap = dailyCap ?: stored.dailyCap,
        )
    }

    /**
     * Mirrors the program's own invariant, checked here so it fails before the card is asked for a signature; on-chain
     * the same violation surfaces as `6004 InvalidCaps`.
     */
    private fun validateCaps(perSpinCap: Long, dailyCap: Long): Result.Failure? {
        if (perSpinCap in 1..dailyCap) return null

        return Result.Failure(
            BlockchainSdkError.CustomError("perSpinCap must be greater than 0 and not exceed dailyCap"),
        )
    }

    private fun vaultUsdcAddress(vault: PublicKey, mint: PublicKey): Result<PublicKey> =
        GachaVaultProgram.vaultUsdcAddress(vault = vault, usdcMint = mint).fold(
            onSuccess = { Result.Success(it) },
            onFailure = { Result.Failure(BlockchainSdkError.CustomError("Failed to derive the vault USDC address")) },
        )

    /**
     * Reads the program's `Config` account, the only source of the USDC mint, the treasuries and the fee.
     *
     * Deliberately not cached. The admin changes those values with `update_config` and no redeploy, and a stale copy
     * surfaces on chain as `2012` — an error about a constraint on an account we passed, not about being out of date.
     *
     * Unlike a missing `Vault`, which legitimately means "this wallet was never onboarded" and is reported as null, a
     * missing or foreign `Config` is an ops incident: the program is not where the SDK thinks it is.
     */
    private suspend fun config(): Result<GachaConfig> {
        val address = configAddress().successOr { return it }

        val accountInfo = multiNetworkProvider.performRequest { getAccountInfoIfExist(address) }
            .successOr { failure ->
                return if (failure.error is BlockchainSdkError.AccountNotFound) {
                    Result.Failure(BlockchainSdkError.CustomError("Gacha config account does not exist"))
                } else {
                    failure
                }
            }

        if (accountInfo.owner != program.programId.toBase58()) {
            return Result.Failure(BlockchainSdkError.CustomError("Config account is not owned by the gacha program"))
        }

        val rawData = accountInfo.data.firstOrNull()
            ?: return Result.Failure(BlockchainSdkError.CustomError("Config account has no data"))

        val parsed = runCatching { GachaConfigParser.parse(rawData.decodeBase64Bytes()) }
            .getOrNull()
            ?: return Result.Failure(BlockchainSdkError.CustomError("Failed to parse config account"))

        return Result.Success(parsed)
    }

    /** Wire bytes for `send(TransactionData, signer)`, which splices the card signature into the empty slot. */
    private fun SolanaTransaction.toCompiled(): TransactionData.Compiled =
        TransactionData.Compiled(value = TransactionData.Compiled.Data.Bytes(getUnsignedWireBytes()))

    private fun configAddress(): Result<PublicKey> = program.configAddress().fold(
        onSuccess = { Result.Success(it) },
        onFailure = { Result.Failure(BlockchainSdkError.CustomError("Failed to derive config address")) },
    )

    private fun publicKey(address: String): Result<PublicKey> = runCatching { PublicKey(address) }.fold(
        onSuccess = { Result.Success(it) },
        onFailure = { Result.Failure(BlockchainSdkError.CustomError("Invalid public key")) },
    )

    private fun vaultAddress(): Result<PublicKey> = program.vaultAddress(owner).fold(
        onSuccess = { Result.Success(it) },
        onFailure = { Result.Failure(BlockchainSdkError.CustomError("Failed to derive vault address")) },
    )

    private companion object {
        const val OPEN_PACK_MEMO_SUFFIX = ":open"
        const val MAX_MEMO_BYTES = 256
    }
}