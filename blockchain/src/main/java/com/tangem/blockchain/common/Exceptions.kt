@file:Suppress("MagicNumber")

package com.tangem.blockchain.common

import com.tangem.blockchain.network.ResultChecker
import com.tangem.common.core.TangemError
import java.math.BigDecimal

@Suppress("UnnecessaryAbstractClass")
abstract class BlockchainError(code: Int) : TangemError(code)

sealed class BlockchainSdkError(
    code: Int,
    override var customMessage: String = code.toString(),
    override val messageResId: Int? = null,
    override val cause: Throwable? = null,
) : BlockchainError(code) {

    data class WrappedTangemError(val tangemError: TangemError) : BlockchainSdkError(
        code = tangemError.code,
        customMessage = tangemError.customMessage,
        messageResId = tangemError.messageResId,
    )

    class NPError(forValue: String) : BlockchainSdkError(-1, "$forValue must be not NULL")
    class UnsupportedOperation(message: String = "Unsupported operation") : BlockchainSdkError(0, message)

    data object FailedToSendException : BlockchainSdkError(1, "Failed to send transaction")
    data class AccountNotFound(val amountToCreateAccount: BigDecimal? = null) : BlockchainSdkError(
        2,
        "Account not found",
    )

    class CreateAccountUnderfunded(val blockchain: Blockchain, val minReserve: Amount) : BlockchainSdkError(3)
    data object FailedToLoadFee : BlockchainSdkError(4, "Failed to load fee")
    class CustomError(message: String) : BlockchainSdkError(5, message)

    class WrappedThrowable(throwable: Throwable) : BlockchainSdkError(
        code = 6,
        customMessage = throwable.localizedMessage ?: "Unknown exception",
        messageResId = null,
        cause = throwable,
    )

    data object FailedToBuildTx : BlockchainSdkError(7, "Failed to build transaction")

    data object FailedToCreateAccount : BlockchainSdkError(8, "Failed to create account")

    data class TransactionAmountInsufficient(val minAmount: Amount) : BlockchainSdkError(
        9,
        "Transaction amount is less than a minimum value",
    )

    data object TransactionDustChangeError : BlockchainSdkError(
        10,
        "Transaction change is less than a dust",
    )

    data object DestinationTagRequired : BlockchainSdkError(
        11,
        "Destination memo required",
    )

    data object SignatureCountNotMatched : BlockchainSdkError(100)

    @Suppress("ObjectExtendsThrowable")
    sealed class Solana(
        subCode: Int,
        customMessage: String? = null,
        throwable: Throwable? = null,
    ) : BlockchainSdkError(
        code = ERROR_CODE_SOLANA + subCode,
        customMessage = customMessage ?: (ERROR_CODE_SOLANA + subCode).toString(),
        messageResId = null,
        cause = throwable,
    ) {
        class Api(ex: Exception) : Solana(1, ex.localizedMessage ?: "Unknown api exception", ex)
        data object FailedToCreateAssociatedAccount : Solana(2, "Public key conversion failed")
        data object SameSourceAndDestinationAddress : Solana(3, "Same source and destination address")
        data object UnsupportedTokenDestinationAddress : Solana(4)
        data object OwnerAccountShouldBeNotNull : Solana(5, "Request owner account info before")
        data object UnknownDestinationAddress : Solana(6, "Invalid destination address")
        data object TransactionIsEmpty : Solana(7, "Transaction is empty")
        data class DestinationRentExemption(
            val rentAmount: BigDecimal,
        ) : Solana(8, "Invalid amount to cover rent in destination account")

        class TransactionTooLarge : Solana(9, "Transaction too large after ALT reduction")

        data object SignerPublicKeyNotFound :
            Solana(10, "Wallet public key is not among the transaction's required signers")

        data object ScaledUiAmountMultiplierMismatch :
            Solana(11, "Providers report different scaled UI amount multipliers")

        data object ScaledUiAmountMultiplierNotCorroborated :
            Solana(12, "Scaled UI amount multiplier is reported by a single provider and cannot be corroborated")

        data object ScaledUiAmountMultiplierBalanceMismatch :
            Solana(13, "Scaled UI amount multiplier does not match the reported token balance")

        data object InvalidBlockhashLength : Solana(14, "Solana blockhash must be 32 bytes")
        data object UnsupportedMessageVersion : Solana(15, "Unsupported Solana message version")
        data object DurableNonceTransaction :
            Solana(16, "The blockhash slot of a durable nonce transaction holds the nonce and cannot be replaced")
        data object TransactionAlreadySigned :
            Solana(17, "Transaction already carries a signature, replacing the blockhash would invalidate it")
        data object ProgramIdOutsideStaticKeys :
            Solana(18, "Instruction program id is not among the static account keys")

        data object NFTUnsupportedAsset : Solana(19, "NFT of this kind can not be transferred")

        data object NFTNotOwner : Solana(20, "NFT is not owned by the wallet")

        data object NFTFrozen : Solana(21, "NFT is frozen")

        data object NFTLocked : Solana(22, "NFT is locked or listed")

        data object NFTInvalidDestination : Solana(23, "Invalid NFT recipient")

        data object NFTInvalidCollection : Solana(24, "Invalid NFT collection")

        data object NFTTransferRejected : Solana(25, "The NFT's rules don't allow this transfer")

        data object GaslessTransactionAlreadySigned :
            Solana(26, "Transaction already carries a signature that a fee payer rewrite would invalidate")

        data object GaslessFeePayerAlreadyPresent :
            Solana(27, "Fee payer is already one of the transaction's accounts")

        data object GaslessMessageTooLarge :
            Solana(28, "Transaction message leaves no room for the fee payer key")

        data object GaslessUnexpectedSigners :
            Solana(29, "Gasless transaction must be signed only by the fee payer and the wallet")

        data object GaslessInstructionExcluded :
            Solana(30, "Transaction contains an instruction that must not go through gasless")

        data object GaslessLookupAccountNotFound :
            Solana(31, "Account of a sponsored instruction is missing from its address lookup table")
    }

    sealed class Polkadot(
        subCode: Int,
        customMessage: String? = null,
        throwable: Throwable? = null,
    ) : BlockchainSdkError(
        code = ERROR_CODE_POLKADOT + subCode,
        customMessage = customMessage ?: (ERROR_CODE_POLKADOT + subCode).toString(),
        messageResId = null,
        cause = throwable,
    ) {
        class Api(ex: Exception) : Polkadot(1, ex.localizedMessage ?: "Unknown api exception", ex)
        class ApiWithCode(code: Int, message: String) : Polkadot(code, message)
    }

    sealed class Kaspa(
        subCode: Int,
        customMessage: String? = null,
        throwable: Throwable? = null,
    ) : BlockchainSdkError(
        code = ERROR_CODE_KASPA + subCode,
        customMessage = customMessage ?: (ERROR_CODE_KASPA + subCode).toString(),
        messageResId = null,
        cause = throwable,
    ) {
        class UtxoAmountError(val maxOutputs: Int, val maxAmount: BigDecimal) : Kaspa(
            2,
            "Due to Kaspa limitations only $maxOutputs UTXOs can fit in a single transaction. This means you can only" +
                " send ${maxAmount.toPlainString()}. You need to reduce the amount",
        )

        data object ZeroUtxoError : Kaspa(3)

        data class DustChangeError(
            val minimumAmount: BigDecimal,
        ) : Kaspa(
            4,
            "Transaction change is less than dust. Minimum amount: ${minimumAmount.toPlainString()}",
        )
    }

    sealed class Ton(
        subCode: Int,
        customMessage: String? = null,
        throwable: Throwable? = null,
    ) : BlockchainSdkError(
        code = ERROR_CODE_TON + subCode,
        customMessage = customMessage ?: "${ERROR_CODE_TON + subCode}",
        messageResId = null,
        cause = throwable,
    ) {
        class Api(code: Int, message: String) : Ton(subCode = code, customMessage = message)
    }

    sealed class Tron(
        subCode: Int,
        customMessage: String? = null,
        throwable: Throwable? = null,
    ) : BlockchainSdkError(
        code = ERROR_CODE_TRON + subCode,
        customMessage = customMessage ?: "${ERROR_CODE_TRON + subCode}",
        messageResId = null,
        cause = throwable,
    ) {
        class AccountActivationError(code: Int) : Ton(subCode = code, customMessage = null)
    }

    sealed class Cosmos(
        subCode: Int,
        customMessage: String? = null,
        throwable: Throwable? = null,
    ) : BlockchainSdkError(
        code = ERROR_CODE_COSMOS + subCode,
        customMessage = customMessage ?: "${ERROR_CODE_COSMOS + subCode}",
        messageResId = null,
        cause = throwable,
    ) {
        class Api(code: Int, message: String) : Cosmos(subCode = code, customMessage = message)

        class TransactionNotFound(code: Int, message: String) : Cosmos(subCode = code, customMessage = message)
    }

    sealed class NearException(
        subCode: Int,
        customMessage: String? = null,
        throwable: Throwable? = null,
    ) : BlockchainSdkError(
        code = ERROR_CODE_NEAR + subCode,
        customMessage = customMessage ?: "${ERROR_CODE_NEAR + subCode}",
        messageResId = null,
        cause = throwable,
    ) {
        class Api(val name: String, code: Int, message: String) : NearException(
            subCode = code,
            customMessage = message,
        )
    }

    class WalletCoreException(
        customMessage: String? = null,
        throwable: Throwable? = null,
    ) : BlockchainSdkError(
        code = ERROR_CODE_WALLET_CORE,
        customMessage = "Exception while signing transaction. $customMessage",
        messageResId = null,
        cause = throwable,
    )

    sealed class Chia(
        subCode: Int,
        customMessage: String? = null,
        throwable: Throwable? = null,
    ) : BlockchainSdkError(
        code = ERROR_CODE_CHIA + subCode,
        customMessage = customMessage ?: (ERROR_CODE_CHIA + subCode).toString(),
        messageResId = null,
        cause = throwable,
    ) {
        class UtxoAmountError(val maxOutputs: Int, val maxAmount: BigDecimal) : Chia(
            1,
            "Due to Chia limitations only $maxOutputs UTXOs can fit in a single transaction. This means you can only" +
                " send ${maxAmount.toPlainString()}.",
        )
    }

    sealed class Ethereum(
        subCode: Int,
        customMessage: String? = null,
        throwable: Throwable? = null,
    ) : BlockchainSdkError(
        code = ERROR_CODE_ETHEREUM + subCode,
        customMessage = customMessage ?: "${ERROR_CODE_ETHEREUM + subCode}",
        messageResId = null,
        cause = throwable,
    ) {
        open class Api(code: Int, message: String) : Ethereum(subCode = code, customMessage = message)

        class ExecutionReverted(code: Int, message: String) : Api(code = code, message = message)

        data class EstimateOverrideError(
            val blockchain: String,
            val tokenSymbol: String,
            val rpcProvider: String,
            val underlyingError: String,
        ) : Ethereum(
            subCode = ERROR_CODE_ESTIMATE_OVERRIDE_ERROR,
            customMessage = null,
        )

        data class YieldModuleAddressMismatch(val addresses: List<String>) : Ethereum(
            subCode = ERROR_CODE_YIELD_MODULE_ADDRESS_MISMATCH,
            customMessage = "Yield module address mismatch between providers: ${addresses.joinToString()}",
        )

        class YieldModuleAddressUnavailable : Ethereum(
            subCode = ERROR_CODE_YIELD_MODULE_ADDRESS_UNAVAILABLE,
            customMessage = "No provider returned a yield module address",
        )

        companion object {
            internal const val ERROR_CODE_ESTIMATE_OVERRIDE_ERROR = 4
            internal const val ERROR_CODE_YIELD_MODULE_ADDRESS_MISMATCH = 5
            internal const val ERROR_CODE_YIELD_MODULE_ADDRESS_UNAVAILABLE = 6

            internal fun getApiErrorByCode(code: Int, message: String): Ethereum =
                if (ResultChecker.isContractExecutionError(code, message)) {
                    ExecutionReverted(code = code, message = message)
                } else {
                    Api(code = code, message = message)
                }
        }
    }

    sealed class Algorand(
        subCode: Int,
        customMessage: String? = null,
    ) : BlockchainSdkError(
        code = ERROR_CODE_ALGORAND + subCode,
        customMessage = customMessage ?: "${ERROR_CODE_ALGORAND + subCode}",
    ) {
        class Send(message: String) : Algorand(subCode = 0, customMessage = message)
    }

    sealed class ElectrumBlockchain(
        subCode: Int,
        customMessage: String? = null,
        throwable: Throwable? = null,
    ) : BlockchainSdkError(
        code = ERROR_CODE_ELECTRUM,
        customMessage = customMessage?.let { "$ERROR_CODE_ELECTRUM: $subCode: $customMessage" }
            ?: "$ERROR_CODE_ELECTRUM: $subCode",
        messageResId = null,
        cause = throwable,
    ) {
        class Api(code: Int, message: String) : ElectrumBlockchain(subCode = code, customMessage = message)
    }

    sealed class Koinos(
        subCode: Int,
        customMessage: String? = null,
        throwable: Throwable? = null,
    ) : BlockchainSdkError(
        code = ERROR_CODE_KOINOS,
        customMessage = customMessage?.let { "$ERROR_CODE_KOINOS: $subCode: $customMessage" }
            ?: "$ERROR_CODE_KOINOS: $subCode",
        messageResId = null,
        cause = throwable,
    ) {
        class Api(code: Int, message: String) : Koinos(subCode = code, customMessage = message)

        data class InsufficientMana(
            val manaBalance: BigDecimal? = null,
            val maxMana: BigDecimal? = null,
        ) : Koinos(subCode = -32603, customMessage = "Insufficient Mana")

        data class ManaFeeExceedsBalance(
            val availableKoinForTransfer: BigDecimal,
        ) : Koinos(
            subCode = 1,
            customMessage = "You can transfer only $availableKoinForTransfer KOIN" +
                " due to the Mana limit imposed by the Koinos network.",
        )

        data object InsufficientBalance : Koinos(
            subCode = 2,
            customMessage = "Insufficient Balance. Your balance should be higher than the fee value to make a transfer",
        )

        class ProtobufDecodeError(protoType: String) : Koinos(
            subCode = 999999,
            customMessage = "Failed to decode $protoType",
        )
    }

    sealed class Cardano(
        subCode: Int,
        customMessage: String? = null,
        throwable: Throwable? = null,
    ) : BlockchainSdkError(
        code = ERROR_CODE_CARDANO,
        customMessage = customMessage?.let { "$ERROR_CODE_CARDANO: $subCode: $customMessage" }
            ?: "$ERROR_CODE_CARDANO: $subCode",
        messageResId = null,
        cause = throwable,
    ) {

        data object InsufficientRemainingBalance : Cardano(
            subCode = 0,
            customMessage = "Insufficient ADA balance. Make sure the balance after this transaction is at least 1 ADA.",
        )

        data object InsufficientRemainingBalanceToWithdrawTokens : Cardano(
            subCode = 1,
            customMessage = "Insufficient ADA balance. Make sure that the balance after this transaction is " +
                "sufficient to cover the withdrawal of all tokens.",
        )

        data object InsufficientSendingAdaAmount : Cardano(
            subCode = 2,
            customMessage = "Insufficient sending ADA amount. Make sure the sending amount is at least 1 ADA.",
        )

        data object InsufficientMinAdaBalanceToSendToken : Cardano(
            subCode = 3,
            customMessage = "Insufficient min-ada-value amount. In addition to network fees, the Cardano network " +
                "charges min-ada-value. Make sure the balance is sufficient to withdraw the token.",
        )

        data object InvalidDerivationType : Cardano(subCode = 4)
    }

    sealed class Aptos(
        subCode: Int,
        customMessage: String? = null,
        throwable: Throwable? = null,
    ) : BlockchainSdkError(
        code = ERROR_CODE_APTOS,
        customMessage = customMessage?.let { "$ERROR_CODE_APTOS: $subCode: $customMessage" }
            ?: "$ERROR_CODE_APTOS: $subCode",
        messageResId = null,
        cause = throwable,
    ) {
        class Api(message: String) : Aptos(subCode = 0, customMessage = message)
    }

    sealed class Sui(
        subCode: Int,
        customMessage: String? = null,
        throwable: Throwable? = null,
    ) : BlockchainSdkError(
        code = ERROR_CODE_SUI,
        customMessage = customMessage?.let { "$ERROR_CODE_SUI: $subCode: $customMessage" }
            ?: "$ERROR_CODE_SUI: $subCode",
        messageResId = null,
        cause = throwable,
    ) {

        class Api(code: Int, message: String) : Sui(subCode = code, customMessage = message)

        @Suppress("UnusedPrivateMember")
        data object GasCoinNotFound : Sui(
            subCode = 0,
            customMessage = "Gas coin not found",
        ) {
            private fun readResolve(): Any = GasCoinNotFound
        }

        @Suppress("UnusedPrivateMember")
        data object TokenNotFound : Sui(
            subCode = 1,
            customMessage = "Token not found",
        ) {
            private fun readResolve(): Any = TokenNotFound
        }

        @Suppress("UnusedPrivateMember")
        data object OneSuiRequired : Sui(
            subCode = 3,
            customMessage = "Insufficient funds. An incoming transaction of " +
                "at least 1 Sui is required to proceed",
        ) {
            private fun readResolve(): Any = OneSuiRequired
        }
    }

    sealed class Alephium(
        subCode: Int,
        customMessage: String? = null,
        throwable: Throwable? = null,
    ) : BlockchainSdkError(
        code = ERROR_CODE_ALEPHIUM,
        customMessage = customMessage?.let { "$ERROR_CODE_ALEPHIUM: $subCode: $customMessage" }
            ?: "$ERROR_CODE_ALEPHIUM: $subCode",
        messageResId = null,
        cause = throwable,
    ) {

        data class NotEnoughBalance(
            val gotSum: BigDecimal,
            val expectedAmount: BigDecimal,
            override var customMessage: String,
        ) : Alephium(
            subCode = 0,
            customMessage = customMessage,
        )

        class UtxoAmountError(val maxOutputs: Int, val maxAmount: BigDecimal) : Alephium(
            1,
            "Due to Alephium limitations only $maxOutputs UTXOs can fit in a single transaction. " +
                "This means you can only send ${maxAmount.toPlainString()}. You need to reduce the amount",
        )
    }

    sealed class Stellar(
        subCode: Int,
        customMessage: String? = null,
        throwable: Throwable? = null,
    ) : BlockchainSdkError(
        code = ERROR_CODE_STELLAR,
        customMessage = customMessage?.let { "$ERROR_CODE_STELLAR: $subCode: $customMessage" }
            ?: "$ERROR_CODE_STELLAR: $subCode",
        messageResId = null,
        cause = throwable,
    ) {

        data class MinReserveRequired(
            val amount: BigDecimal,
            val symbol: String,
        ) : Stellar(
            subCode = 0,
            customMessage = "${amount.toPlainString()} XLM needed for reserve and fee",
        )
    }

    sealed class Xrp(
        subCode: Int,
        customMessage: String? = null,
        throwable: Throwable? = null,
    ) : BlockchainSdkError(
        code = ERROR_CODE_XRP,
        customMessage = customMessage?.let { "$ERROR_CODE_XRP: $subCode: $customMessage" }
            ?: "$ERROR_CODE_XRP: $subCode",
        messageResId = null,
        cause = throwable,
    ) {

        data class MinReserveRequired(
            val amount: BigDecimal,
            val symbol: String,
        ) : Xrp(
            subCode = 0,
            customMessage = "${amount.toPlainString()} XRP needed for reserve and fee",
        )

        /** Error reported by the ledger inside a successful HTTP response */
        data class Api(val errorCode: Int?, val errorName: String?, val errorMessage: String?) : Xrp(
            subCode = 1,
            customMessage = "rippled error ${errorName ?: errorCode}: ${errorMessage ?: "unknown"}",
        )
    }

    sealed class Hedera(
        subCode: Int,
        customMessage: String? = null,
        throwable: Throwable? = null,
    ) : BlockchainSdkError(
        code = ERROR_CODE_HEDERA,
        customMessage = customMessage?.let { "$ERROR_CODE_HEDERA: $subCode: $customMessage" }
            ?: "$ERROR_CODE_HEDERA: $subCode",
        messageResId = null,
        cause = throwable,
    ) {

        @Suppress("UnusedPrivateMember")
        data object EvmAddressMismatchBetweenNodes : Hedera(
            subCode = 0,
            customMessage = "Mirror nodes returned different EVM addresses for the recipient",
        ) {
            private fun readResolve(): Any = EvmAddressMismatchBetweenNodes
        }

        @Suppress("UnusedPrivateMember")
        data object EvmAddressNotConfirmed : Hedera(
            subCode = 1,
            customMessage = "Recipient EVM address is not confirmed by a second source",
        ) {
            private fun readResolve(): Any = EvmAddressNotConfirmed
        }

        @Suppress("UnusedPrivateMember")
        data object EvmAddressUnavailable : Hedera(
            subCode = 2,
            customMessage = "Failed to resolve recipient EVM address",
        ) {
            private fun readResolve(): Any = EvmAddressUnavailable
        }
    }

    companion object {
        const val ERROR_CODE_SOLANA = 1000
        const val ERROR_CODE_POLKADOT = 2000
        const val ERROR_CODE_KASPA = 3000
        const val ERROR_CODE_TON = 4000
        const val ERROR_CODE_COSMOS = 5000
        const val ERROR_CODE_WALLET_CORE = 6000
        const val ERROR_CODE_CHIA = 7000
        const val ERROR_CODE_NEAR = 8000
        const val ERROR_CODE_ETHEREUM = 9000
        const val ERROR_CODE_ALGORAND = 10000
        const val ERROR_CODE_ELECTRUM = 11000
        const val ERROR_CODE_KOINOS = 12000
        const val ERROR_CODE_CARDANO = 13000
        const val ERROR_CODE_APTOS = 14000
        const val ERROR_CODE_TRON = 15000
        const val ERROR_CODE_SUI = 16000
        const val ERROR_CODE_ALEPHIUM = 17000
        const val ERROR_CODE_STELLAR = 18000
        const val ERROR_CODE_XRP = 19000
        const val ERROR_CODE_HEDERA = 20000
    }
}

fun Exception.toBlockchainSdkError(): BlockchainSdkError = if (this is BlockchainSdkError.WrappedThrowable) {
    this
} else {
    BlockchainSdkError.WrappedThrowable(this)
}