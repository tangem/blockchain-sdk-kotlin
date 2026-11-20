package com.tangem.blockchain.blockchains.optimism

import com.google.common.truth.Truth.assertThat
import com.tangem.blockchain.blockchains.ethereum.network.ContractCallData
import com.tangem.blockchain.blockchains.ethereum.network.EthereumFeeHistory
import com.tangem.blockchain.blockchains.ethereum.network.EthereumNetworkProvider
import com.tangem.blockchain.blockchains.ethereum.txbuilder.EthereumTransactionBuilder
import com.tangem.blockchain.common.Amount
import com.tangem.blockchain.common.Blockchain
import com.tangem.blockchain.common.BlockchainSdkError
import com.tangem.blockchain.common.Wallet
import com.tangem.blockchain.common.address.Address
import com.tangem.blockchain.common.transaction.Fee
import com.tangem.blockchain.common.transaction.TransactionFee
import com.tangem.blockchain.extensions.Result
import com.tangem.common.extensions.hexToBytes
import fr.acinq.secp256k1.Secp256k1
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.runBlocking
import org.junit.Test
import java.math.BigDecimal
import java.math.BigInteger

internal class EthereumOptimisticRollupWalletManagerTest {

    private val networkProvider: EthereumNetworkProvider = mockk()
    private val transactionBuilder: EthereumTransactionBuilder = mockk {
        every { buildDummyTransactionForL1(any(), any(), any(), any()) } returns byteArrayOf(1)
    }

    private val wallet = Wallet(
        blockchain = Blockchain.Katana,
        addresses = setOf(Address(SOURCE)),
        publicKey = Wallet.PublicKey(seedKey = Secp256k1.pubkeyCreate(PRIVATE_KEY.hexToBytes()), derivationType = null),
        tokens = emptySet(),
    )

    private val manager = EthereumOptimisticRollupWalletManager(
        wallet = wallet,
        transactionBuilder = transactionBuilder,
        networkProvider = networkProvider,
        l1GasOracleConfig = L1GasOracleConfig(address = GAS_PRICE_ORACLE, feeMultiplier = 1.0),
    )

    @Test
    fun `GIVEN chain charges operator fee WHEN getFee THEN every fee level includes L1 and operator fee`() =
        runBlocking {
            // Arrange
            stubLayer2Fee()
            stubOracle(selector = GET_L1_FEE_SELECTOR, result = Result.Success(L1_FEE_WEI))
            stubOracle(selector = GET_OPERATOR_FEE_SELECTOR + GAS_LIMIT_WORD, result = Result.Success(OPERATOR_FEE_WEI))

            // Act
            val actual = manager.getFee(amount = ONE_ETH, destination = DESTINATION, callData = null)

            // Assert
            val fees = (actual as Result.Success).data
            assertThat(fees.levels().map { it.amount.value?.stripTrailingZeros() }).containsExactlyElementsIn(
                fees.levels().map { (it.layer2Amount() + L1_FEE + OPERATOR_FEE).stripTrailingZeros() },
            ).inOrder()
        }

    @Test
    fun `GIVEN oracle without getOperatorFee WHEN getFee THEN only L1 fee is added`() = runBlocking {
        // Arrange
        stubLayer2Fee()
        stubOracle(selector = GET_L1_FEE_SELECTOR, result = Result.Success(L1_FEE_WEI))
        stubOracle(
            selector = GET_OPERATOR_FEE_SELECTOR + GAS_LIMIT_WORD,
            result = Result.Failure(BlockchainSdkError.CustomError("execution reverted")),
        )

        // Act
        val actual = manager.getFee(amount = ONE_ETH, destination = DESTINATION, callData = null)

        // Assert
        val fees = (actual as Result.Success).data
        assertThat(fees.levels().map { it.amount.value?.stripTrailingZeros() }).containsExactlyElementsIn(
            fees.levels().map { (it.layer2Amount() + L1_FEE).stripTrailingZeros() },
        ).inOrder()
    }

    private fun stubLayer2Fee() {
        coEvery { networkProvider.getGasLimit(to = DESTINATION, from = SOURCE, value = any(), data = any()) } returns
            Result.Success(GAS_LIMIT)
        coEvery { networkProvider.getFeeHistory() } returns Result.Success(
            EthereumFeeHistory.Common(
                baseFee = BigDecimal(BASE_FEE),
                lowPriorityFee = BigDecimal.ZERO,
                marketPriorityFee = BigDecimal.ZERO,
                fastPriorityFee = BigDecimal.ZERO,
            ),
        )
    }

    private fun stubOracle(selector: String, result: Result<BigInteger>) {
        coEvery {
            networkProvider.callContractForFee(
                match<ContractCallData> {
                    it.to.equals(GAS_PRICE_ORACLE, ignoreCase = true) &&
                        it.data.removePrefix("0x").startsWith(selector, ignoreCase = true)
                },
            )
        } returns result
    }

    private fun TransactionFee.Choosable.levels() = listOf(minimum, normal, priority).map { it as Fee.Ethereum.EIP1559 }

    private fun Fee.Ethereum.EIP1559.layer2Amount(): BigDecimal =
        (gasLimit * maxFeePerGas).toBigDecimal().movePointLeft(Blockchain.Katana.decimals())

    private companion object {
        const val PRIVATE_KEY = "ac0974bec39a17e36ba4a6b4d238ff944bacb478cbed5efcae784d7bf4f2ff80"
        const val SOURCE = "0xf39fd6e51aad88f6f4ce6ab8827279cfffb92266"
        const val DESTINATION = "0x306cf24f98fa425b41c3aec2ee369e51cd177018"
        const val GAS_PRICE_ORACLE = "0x420000000000000000000000000000000000000F"

        const val GET_L1_FEE_SELECTOR = "49948e0e"
        const val GET_OPERATOR_FEE_SELECTOR = "275aedd2"

        val ONE_ETH = Amount(value = BigDecimal.ONE, blockchain = Blockchain.Katana)
        val GAS_LIMIT: BigInteger = BigInteger.valueOf(21_000)
        val GAS_LIMIT_WORD = GAS_LIMIT.toString(16).padStart(64, '0')
        val BASE_FEE: BigInteger = BigInteger.valueOf(1_000_000_000)

        val L1_FEE_WEI: BigInteger = BigInteger.valueOf(5_000_000_000)
        val L1_FEE: BigDecimal = L1_FEE_WEI.toBigDecimal().movePointLeft(18)

        // Katana on mainnet: getOperatorFee(21000) with operatorFeeScalar 600000
        val OPERATOR_FEE_WEI: BigInteger = BigInteger.valueOf(1_260_000_000_000)
        val OPERATOR_FEE: BigDecimal = OPERATOR_FEE_WEI.toBigDecimal().movePointLeft(18)
    }
}