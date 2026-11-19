package com.tangem.blockchain.common

import com.tangem.blockchain.extensions.Result
import com.tangem.common.CompletionResult
import kotlinx.coroutines.CancellationException

internal class PreparedSigning<T>(val payload: T, val hashes: List<ByteArray>)

internal class SignedPayload<T>(val payload: T, val signatures: List<ByteArray>)

/** A [prepare] failure is returned as is: the signer only sees an aborted provider and would report its own error. */
internal suspend fun <T> TransactionSigner.signPreparing(
    publicKey: Wallet.PublicKey,
    prepare: suspend () -> Result<PreparedSigning<T>>,
): Result<SignedPayload<T>> {
    var prepared: PreparedSigning<T>? = null
    var preparationError: BlockchainError? = null

    val signResult = try {
        sign(publicKey) {
            when (val result = prepare()) {
                is Result.Success -> result.data.also { prepared = it }.hashes
                is Result.Failure -> {
                    preparationError = result.error
                    throw PreparationFailedException()
                }
            }
        }
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        // A signer may wrap the aborted provider in an error of its own and rethrow it
        if (preparationError == null) throw e
        null
    }

    preparationError?.let { return Result.Failure(it) }

    return when (signResult) {
        is CompletionResult.Success -> {
            val payload = prepared?.payload
                ?: return Result.Failure(BlockchainSdkError.CustomError("Signer skipped the hashes provider"))
            Result.Success(SignedPayload(payload, signResult.data))
        }
        is CompletionResult.Failure -> Result.fromTangemSdkError(signResult.error)
        null -> Result.Failure(BlockchainSdkError.CustomError("Signing was not prepared"))
    }
}

private class PreparationFailedException : Exception()