package com.tangem.blockchain.blockchains.xdc

import com.tangem.blockchain.blockchains.ethereum.EthereumWalletManager
import com.tangem.blockchain.blockchains.ethereum.network.EthereumNetworkProvider
import com.tangem.blockchain.blockchains.ethereum.txbuilder.EthereumCompiledTxInfo
import com.tangem.blockchain.blockchains.ethereum.txbuilder.EthereumTransactionBuilder
import com.tangem.blockchain.common.AmountType
import com.tangem.blockchain.common.TransactionData
import com.tangem.blockchain.common.TransactionSigner
import com.tangem.blockchain.common.Wallet
import com.tangem.blockchain.common.transaction.TransactionSendResult
import com.tangem.blockchain.extensions.Result
import com.tangem.blockchain.transactionhistory.TransactionHistoryProvider

internal class XDCWalletManager(
    wallet: Wallet,
    transactionBuilder: EthereumTransactionBuilder,
    networkProvider: EthereumNetworkProvider,
    transactionHistoryProvider: TransactionHistoryProvider,
) : EthereumWalletManager(
    wallet = wallet,
    transactionBuilder = transactionBuilder,
    networkProvider = networkProvider,
    transactionHistoryProvider = transactionHistoryProvider,
    supportsENS = false,
) {

    override val isBatchSigningSupported: Boolean = false

    override suspend fun send(
        transactionData: TransactionData,
        signer: TransactionSigner,
        onSigned: () -> Unit,
    ): Result<TransactionSendResult> {
        val uncompiledTransaction = transactionData.requireUncompiled()
        return super.send(convertTransactionDataAddress(uncompiledTransaction), signer, onSigned)
    }

    override suspend fun sign(
        transactionData: TransactionData,
        signer: TransactionSigner,
        onSigned: () -> Unit,
    ): Result<Pair<ByteArray, EthereumCompiledTxInfo>> {
        val uncompiledTransaction = transactionData.requireUncompiled()
        return super.sign(convertTransactionDataAddress(uncompiledTransaction), signer, onSigned)
    }

    private fun convertTransactionDataAddress(transactionData: TransactionData.Uncompiled): TransactionData {
        val amountType = transactionData.amount.type
        val amount = if (amountType is AmountType.Token) {
            transactionData.amount.copy(
                type = amountType.copy(
                    token = amountType.token.copy(
                        contractAddress = XDCAddressService.formatWith0xPrefix(amountType.token.contractAddress),
                    ),
                ),
            )
        } else {
            transactionData.amount
        }
        return transactionData.copy(
            sourceAddress = XDCAddressService.formatWith0xPrefix(transactionData.sourceAddress),
            destinationAddress = XDCAddressService.formatWith0xPrefix(transactionData.destinationAddress),
            contractAddress = transactionData.contractAddress?.let {
                XDCAddressService.formatWith0xPrefix(it)
            },
            amount = amount,
        )
    }
}