package com.tangem.blockchain.blockchains.solana

import com.tangem.blockchain.common.TransactionSigner
import com.tangem.blockchain.common.Wallet
import com.tangem.common.CompletionResult
import com.tangem.operations.sign.SignData
import kotlinx.coroutines.CancellationException

internal class RecordingTransactionSigner(
    private val events: MutableList<String>,
    private val signature: ByteArray,
    private val wrapsProviderErrors: Boolean = false,
) : TransactionSigner {

    val signedHashes = mutableListOf<ByteArray>()

    override suspend fun sign(
        publicKey: Wallet.PublicKey,
        hashesProvider: suspend () -> List<ByteArray>,
    ): CompletionResult<List<ByteArray>> {
        events += AUTHORIZED
        val hashes = try {
            hashesProvider()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            throw if (wrapsProviderErrors) IllegalStateException("Signer failed", e) else e
        }
        events += SIGNED
        return sign(hashes, publicKey)
    }

    override suspend fun sign(
        hashes: List<ByteArray>,
        publicKey: Wallet.PublicKey,
    ): CompletionResult<List<ByteArray>> {
        signedHashes += hashes
        return CompletionResult.Success(hashes.map { signature })
    }

    override suspend fun sign(hash: ByteArray, publicKey: Wallet.PublicKey): CompletionResult<ByteArray> {
        signedHashes += hash
        return CompletionResult.Success(signature)
    }

    override suspend fun multiSign(
        dataToSign: List<SignData>,
        publicKey: Wallet.PublicKey,
    ): CompletionResult<Map<ByteArray, ByteArray>> = error("Not used by Solana")

    companion object {
        const val AUTHORIZED = "authorized"
        const val SIGNED = "signed"
    }
}