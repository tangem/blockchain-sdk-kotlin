package com.tangem.blockchain.blockchains.solana.gasless

import com.tangem.blockchain.blockchains.solana.SolanaTransactionHelper
import com.tangem.blockchain.blockchains.solana.solanaj.model.SolanaBlockhashInfo
import com.tangem.blockchain.common.BlockchainSdkError
import com.tangem.blockchain.common.TransactionSigner
import com.tangem.blockchain.common.Wallet
import com.tangem.blockchain.extensions.Result
import com.tangem.blockchain.extensions.decodeBase58
import com.tangem.blockchain.extensions.successOr

internal class SolanaGaslessSigning(private val walletPublicKey: Wallet.PublicKey) {

    suspend fun sign(
        transaction: ByteArray,
        feePayer: String,
        blockhashInfo: SolanaBlockhashInfo,
        signer: TransactionSigner,
    ): Result<SolanaGaslessSignedTransaction> {
        val feePayerKey = feePayer.decodeBase58()
            ?: return Result.Failure(BlockchainSdkError.CustomError("Fee payer is not base58"))
        val blockhash = blockhashInfo.blockhash.decodeBase58()
            ?: return Result.Failure(BlockchainSdkError.CustomError("Blockhash is not base58"))

        val rewritten = SolanaTransactionHelper.prependFeePayer(transaction, feePayerKey, blockhash)
            .successOr { return it }
        // Fail before the card tap: the backend fills only the fee payer slot, so any other co-signer (an ephemeral
        // key, say) would leave the tx unsigned, and putSignature would reject a wallet with no slot only after signing
        if (SolanaTransactionHelper.requiredSignerCount(rewritten) != GASLESS_REQUIRED_SIGNERS) {
            return Result.Failure(BlockchainSdkError.Solana.GaslessUnexpectedSigners)
        }
        if (!SolanaTransactionHelper.isRequiredSigner(rewritten, walletPublicKey.blockchainKey)) {
            return Result.Failure(BlockchainSdkError.Solana.SignerPublicKeyNotFound)
        }
        val signature = signer.sign(SolanaTransactionHelper.extractMessage(rewritten), walletPublicKey)
            .successOr { return Result.fromTangemSdkError(it.error) }
        val signed = SolanaTransactionHelper.putSignature(rewritten, walletPublicKey.blockchainKey, signature)
            .successOr { return it }

        return Result.Success(SolanaGaslessSignedTransaction(signed, blockhashInfo.lastValidBlockHeight))
    }

    private companion object {
        const val GASLESS_REQUIRED_SIGNERS = 2 // fee payer + wallet
    }
}