package com.tangem.blockchain.blockchains.zeniq

import com.google.common.truth.Truth
import com.tangem.blockchain.blockchains.ethereum.EthereumTransactionExtras
import com.tangem.blockchain.blockchains.ethereum.txbuilder.EthereumTWTransactionBuilder
import com.tangem.blockchain.blockchains.ethereum.txbuilder.EthereumTransactionBuilder
import com.tangem.blockchain.common.Amount
import com.tangem.blockchain.common.AmountType
import com.tangem.blockchain.common.Blockchain
import com.tangem.blockchain.common.TransactionData
import com.tangem.blockchain.common.Wallet
import com.tangem.blockchain.common.address.Address
import com.tangem.blockchain.common.transaction.Fee
import org.junit.Test
import wallet.core.jni.proto.Ethereum
import java.math.BigDecimal
import java.math.BigInteger

/** Wallet Core derives EIP-155 `v` from the signing input chain id, a big-endian uint256 — it must not be truncated. */
internal class ZeniqTWSigningInputTest {

    private val blockchain = Blockchain.Zeniq

    private val wallet = Wallet(
        blockchain = blockchain,
        addresses = setOf(Address(SOURCE_ADDRESS)),
        publicKey = Wallet.PublicKey(seedKey = ByteArray(size = 65) { 1 }, derivationType = null),
        tokens = emptySet(),
    )

    @Test
    fun `GIVEN Zeniq wallet WHEN creating transaction builder THEN Wallet Core builder is used`() {
        val builder = EthereumTransactionBuilder.create(wallet)

        Truth.assertThat(builder).isInstanceOf(EthereumTWTransactionBuilder::class.java)
    }

    @Test
    fun `GIVEN Zeniq legacy fee WHEN building signing input THEN full chain id and legacy mode are set`() {
        // Act
        val input = SigningInputBuilder(wallet).build(createTransactionData())

        // Assert
        Truth.assertThat(BigInteger(1, input.chainId.toByteArray())).isEqualTo(BigInteger("383414847825"))
        Truth.assertThat(input.txMode).isEqualTo(Ethereum.TransactionMode.Legacy)
        Truth.assertThat(BigInteger(1, input.gasPrice.toByteArray())).isEqualTo(GAS_PRICE)
    }

    private fun createTransactionData() = TransactionData.Uncompiled(
        amount = Amount(value = BigDecimal.ONE, blockchain = blockchain, type = AmountType.Coin),
        fee = Fee.Ethereum.Legacy(
            amount = Amount(
                value = BigDecimal(GAS_LIMIT * GAS_PRICE).movePointLeft(blockchain.decimals()),
                blockchain = blockchain,
                type = AmountType.Coin,
            ),
            gasLimit = GAS_LIMIT,
            gasPrice = GAS_PRICE,
        ),
        sourceAddress = SOURCE_ADDRESS,
        destinationAddress = DESTINATION_ADDRESS,
        extras = EthereumTransactionExtras(nonce = BigInteger.valueOf(9)),
    )

    private class SigningInputBuilder(wallet: Wallet) : EthereumTWTransactionBuilder(wallet) {
        fun build(transaction: TransactionData): Ethereum.SigningInput = buildSigningInput(transaction)
    }

    private companion object {
        const val SOURCE_ADDRESS = "0x9d8A62f656a8d1615C1294fd71e9CFb3E4855A4F"
        const val DESTINATION_ADDRESS = "0x3535353535353535353535353535353535353535"
        val GAS_LIMIT: BigInteger = BigInteger.valueOf(21_000)
        val GAS_PRICE: BigInteger = BigInteger.valueOf(10_000_000_000)
    }
}