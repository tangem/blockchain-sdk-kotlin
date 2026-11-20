package com.tangem.blockchain.blockchains.zeniq

import com.google.common.truth.Truth
import com.tangem.blockchain.blockchains.ethereum.EthereumTransactionExtras
import com.tangem.blockchain.blockchains.ethereum.EthereumUtils
import com.tangem.blockchain.common.Amount
import com.tangem.blockchain.common.AmountType
import com.tangem.blockchain.common.Blockchain
import com.tangem.blockchain.common.TransactionData
import com.tangem.blockchain.common.transaction.Fee
import com.tangem.common.extensions.hexToBytes
import com.tangem.common.extensions.toHexString
import fr.acinq.secp256k1.Secp256k1
import org.junit.Test
import org.kethereum.rlp.RLPElement
import org.kethereum.rlp.RLPList
import org.kethereum.rlp.decodeRLP
import java.math.BigDecimal
import java.math.BigInteger

/**
 * Zeniq chain id 383414847825 does not fit in Int, so EIP-155 `v` (chainId * 2 + 35 + recId) needs 5 bytes.
 *
 * Covers the kethereum-based [EthereumUtils] signing; Zeniq transactions are signed by Wallet Core, whose input is
 * covered by [ZeniqTWSigningInputTest] (the native library is not loadable in unit tests).
 *
 * Expected values are the EIP-155 spec example transaction re-targeted to the Zeniq chain id,
 * signed independently with Python eth-account 0.14 (`Account.sign_transaction`).
 */
internal class ZeniqEthereumUtilsSigningTest {

    private val blockchain = Blockchain.Zeniq

    @Test
    fun `Zeniq legacy transaction hash includes full chain id`() {
        val compiled = EthereumUtils.buildTransactionToSign(createTransactionData(), blockchain)

        Truth.assertThat(compiled.hash.toHexString().lowercase()).isEqualTo(EXPECTED_HASH_TO_SIGN)
    }

    @Test
    fun `Zeniq signed legacy transaction matches reference encoding`() {
        val compiled = EthereumUtils.buildTransactionToSign(createTransactionData(), blockchain)
        val signature = Secp256k1.sign(compiled.hash, PRIVATE_KEY.hexToBytes())

        val signed = EthereumUtils.prepareTransactionToSend(
            signature = signature,
            transactionToSign = compiled,
            walletPublicKey = Secp256k1.pubkeyCreate(PRIVATE_KEY.hexToBytes()),
            blockchain = blockchain,
        )

        Truth.assertThat(signed.toHexString().lowercase()).isEqualTo(EXPECTED_SIGNED_TRANSACTION)
    }

    @Test
    fun `Zeniq signed legacy transaction has EIP-155 v without overflow`() {
        val compiled = EthereumUtils.buildTransactionToSign(createTransactionData(), blockchain)
        val signature = Secp256k1.sign(compiled.hash, PRIVATE_KEY.hexToBytes())

        val signed = EthereumUtils.prepareTransactionToSend(
            signature = signature,
            transactionToSign = compiled,
            walletPublicKey = Secp256k1.pubkeyCreate(PRIVATE_KEY.hexToBytes()),
            blockchain = blockchain,
        )

        val v = BigInteger(1, ((signed.decodeRLP() as RLPList).element[V_INDEX] as RLPElement).bytes)
        val chainIdTimesTwoPlus35 = BigInteger("383414847825").multiply(BigInteger.valueOf(2)).add(BigInteger("35"))
        Truth.assertThat(v).isEqualTo(BigInteger("766829695685"))
        Truth.assertThat(v).isAnyOf(chainIdTimesTwoPlus35, chainIdTimesTwoPlus35.add(BigInteger.ONE))
        Truth.assertThat(v).isGreaterThan(BigInteger.valueOf(Int.MAX_VALUE.toLong()))
    }

    private fun createTransactionData(): TransactionData.Uncompiled {
        val gasLimit = BigInteger.valueOf(21_000)
        val gasPrice = BigInteger.valueOf(20_000_000_000)
        return TransactionData.Uncompiled(
            amount = Amount(value = BigDecimal.ONE, blockchain = blockchain, type = AmountType.Coin),
            fee = Fee.Ethereum.Legacy(
                amount = Amount(
                    value = BigDecimal(gasLimit * gasPrice).movePointLeft(blockchain.decimals()),
                    blockchain = blockchain,
                    type = AmountType.Coin,
                ),
                gasLimit = gasLimit,
                gasPrice = gasPrice,
            ),
            sourceAddress = SOURCE_ADDRESS,
            destinationAddress = DESTINATION_ADDRESS,
            extras = EthereumTransactionExtras(nonce = BigInteger.valueOf(9), gasLimit = gasLimit),
        )
    }

    private companion object {
        const val V_INDEX = 6
        const val PRIVATE_KEY = "4646464646464646464646464646464646464646464646464646464646464646"
        const val SOURCE_ADDRESS = "0x9d8A62f656a8d1615C1294fd71e9CFb3E4855A4F"
        const val DESTINATION_ADDRESS = "0x3535353535353535353535353535353535353535"
        const val EXPECTED_HASH_TO_SIGN = "f3c14e77db5c9b27bea5125dff5cab1feb91976d6ac92b1203ad90861b14ea4f"
        const val EXPECTED_SIGNED_TRANSACTION = "f871098504a817c800825208943535353535353535353535353535353535353535" +
            "880de0b6b3a76400008085b28a9c92c5a099545954e791d250ed63a9dc9c89252816afad91dd739631cecccf76d6fcefaba006ab" +
            "62c366bd6bf885bce1ebf4e33de66db04c08c96b8ce27d2f3681adee7a56"
    }
}